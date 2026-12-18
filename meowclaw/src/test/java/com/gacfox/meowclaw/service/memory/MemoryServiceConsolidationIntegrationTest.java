package com.gacfox.meowclaw.service.memory;

import com.gacfox.meowclaw.dto.memory.MemoryNodeDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.entity.MemoryEntity;
import com.gacfox.meowclaw.entity.MemoryNode;
import com.gacfox.meowclaw.entity.MemoryNodeEntity;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.repository.MemoryEntityRepository;
import com.gacfox.meowclaw.repository.MemoryNodeEntityRepository;
import com.gacfox.meowclaw.repository.MemoryNodeRepository;
import com.gacfox.meowclaw.service.model.EmbeddingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MemoryServiceConsolidationIntegrationTest {
    @Autowired
    private MemoryNodeRepository nodeRepository;
    @Autowired
    private MemoryEntityRepository entityRepository;
    @Autowired
    private MemoryNodeEntityRepository relationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private MemoryLuceneWriter luceneWriter;
    private MemoryLuceneSearcher luceneSearcher;
    private MemoryService memoryService;
    private Agent agent;

    @BeforeEach
    void setUp() {
        relationRepository.deleteAll();
        nodeRepository.deleteAll();
        entityRepository.deleteAll();
        agentRepository.deleteAll();

        agent = new Agent();
        agent.setName("记忆测试");
        agent.setLlmId(1L);
        agent.setSecondaryLlmId(2L);
        agent.setAggressiveMemoryRecall(false);
        agent.setAllowAsSubagent(false);
        agent.setCreatedAt(1L);
        agent.setUpdatedAt(1L);
        agent = agentRepository.saveAndFlush(agent);

        luceneWriter = mock(MemoryLuceneWriter.class);
        luceneSearcher = mock(MemoryLuceneSearcher.class);
        memoryService = new MemoryService(
                nodeRepository,
                entityRepository,
                relationRepository,
                mock(MemoryExtractionService.class),
                mock(EmbeddingService.class),
                luceneWriter,
                luceneSearcher,
                agentRepository,
                transactionManager);
    }

    @Test
    void mergeMigratesAndDeduplicatesRelationsBeforeDeletingSource() {
        MemoryNode target = nodeRepository.saveAndFlush(node("目标正文", "fact", 100L));
        MemoryNode source = nodeRepository.saveAndFlush(node("来源正文", "fact", 100L));
        MemoryEntity shared = entityRepository.saveAndFlush(entity("共享实体"));
        MemoryEntity sourceOnly = entityRepository.saveAndFlush(entity("来源实体"));
        MemoryEntity historicalOrphan = entityRepository.saveAndFlush(entity("历史孤立实体"));
        relationRepository.saveAndFlush(relation(target, shared, "相同关系"));
        relationRepository.saveAndFlush(relation(source, shared, "相同关系"));
        relationRepository.saveAndFlush(relation(source, sourceOnly, "来源独有关系"));

        MemoryConsolidationMergeResult merged = memoryService.mergeConsolidation(
                agent.getId(), snapshot(target), snapshot(source), "合并后的正文");

        assertThat(merged).isEqualTo(MemoryConsolidationMergeResult.MERGED);
        assertThat(nodeRepository.findById(source.getId())).isEmpty();
        MemoryNode savedTarget = nodeRepository.findById(target.getId()).orElseThrow();
        assertThat(savedTarget.getContent()).isEqualTo("合并后的正文");
        assertThat(relationRepository.findByNodeId(target.getId()))
                .extracting(MemoryNodeEntity::getDescription)
                .containsExactlyInAnyOrder("相同关系", "来源独有关系");
        assertThat(entityRepository.findById(shared.getId())).isPresent();
        assertThat(entityRepository.findById(sourceOnly.getId())).isPresent();
        assertThat(entityRepository.findById(historicalOrphan.getId())).isPresent();

        verify(luceneWriter).addNode(eq(agent.getId()), argThat(node ->
                node.getId().equals(target.getId()) && node.getContent().equals("合并后的正文")), isNull());
        verify(luceneWriter).addRelations(eq(agent.getId()), argThat(relations ->
                relations.size() == 1 && relations.get(0).getRelation().getDescription().equals("来源独有关系")));
        verify(luceneWriter).deleteNode(agent.getId(), source.getId());
        verify(luceneWriter).commit(agent.getId());

        assertThat(memoryService.cleanupOrphanEntities(agent.getId())).isEqualTo(1);
        assertThat(entityRepository.findById(historicalOrphan.getId())).isEmpty();
        assertThat(entityRepository.findById(sourceOnly.getId())).isPresent();
    }

    @Test
    void staleSnapshotDoesNotOverwriteOrDeleteMemory() {
        MemoryNode target = nodeRepository.saveAndFlush(node("目标正文", "fact", 100L));
        MemoryNode source = nodeRepository.saveAndFlush(node("来源正文", "fact", 100L));
        MemoryNodeDTO staleSnapshot = snapshot(target);
        target.setContent("用户刚修改的正文");
        target.setUpdatedAt(200L);
        nodeRepository.saveAndFlush(target);

        MemoryConsolidationMergeResult merged = memoryService.mergeConsolidation(
                agent.getId(), staleSnapshot, snapshot(source), "过期合并结果");

        assertThat(merged).isEqualTo(MemoryConsolidationMergeResult.STALE);
        assertThat(nodeRepository.findById(target.getId()).orElseThrow().getContent()).isEqualTo("用户刚修改的正文");
        assertThat(nodeRepository.findById(source.getId())).isPresent();
        verifyNoInteractions(luceneWriter);
    }

    @Test
    void indexFailureIsReportedAfterDatabaseMergeHasCommitted() {
        MemoryNode target = nodeRepository.saveAndFlush(node("目标正文", "fact", 100L));
        MemoryNode source = nodeRepository.saveAndFlush(node("来源正文", "fact", 100L));
        doThrow(new IllegalStateException("索引不可用")).when(luceneWriter).commit(agent.getId());

        MemoryConsolidationMergeResult result = memoryService.mergeConsolidation(
                agent.getId(), snapshot(target), snapshot(source), "合并后的正文");

        assertThat(result).isEqualTo(MemoryConsolidationMergeResult.INDEX_FAILED);
        assertThat(nodeRepository.findById(target.getId()).orElseThrow().getContent()).isEqualTo("合并后的正文");
        assertThat(nodeRepository.findById(source.getId())).isEmpty();
    }

    @Test
    void differentTypesCannotMerge() {
        MemoryNode target = nodeRepository.saveAndFlush(node("目标正文", "rule", 100L));
        MemoryNode source = nodeRepository.saveAndFlush(node("来源正文", "fact", 100L));

        MemoryConsolidationMergeResult merged = memoryService.mergeConsolidation(
                agent.getId(), snapshot(target), snapshot(source), "合并后的正文");

        assertThat(merged).isEqualTo(MemoryConsolidationMergeResult.STALE);
        assertThat(nodeRepository.count()).isEqualTo(2);
    }

    @Test
    void samplesAtMostTwentyUniqueMemoriesWithoutUpdatingAccessTime() {
        List<MemoryNode> nodes = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            nodes.add(node("记忆" + i, "fact", 100L + i));
        }
        nodeRepository.saveAllAndFlush(nodes);

        List<MemoryNodeDTO> sampled = memoryService.sampleForConsolidation(agent.getId(), 20);

        assertThat(sampled).hasSize(20);
        assertThat(sampled).extracting(MemoryNodeDTO::getId).doesNotHaveDuplicates();
        assertThat(sampled).allMatch(memory -> memory.getLastAccessedAt() == null);
    }

    @Test
    void candidateRecallExcludesAnchorAndStillReturnsTwenty() {
        MemoryNode anchor = nodeRepository.saveAndFlush(node("锚点", "fact", 100L));
        List<Long> recalledIds = new ArrayList<>();
        recalledIds.add(anchor.getId());
        for (int i = 0; i < 20; i++) {
            MemoryNode candidate = nodeRepository.saveAndFlush(node("候选" + i, "fact", 200L + i));
            recalledIds.add(candidate.getId());
        }
        when(luceneSearcher.searchNodes(eq(agent.getId()), eq("锚点"), isNull(), eq(42)))
                .thenReturn(recalledIds);
        when(luceneSearcher.searchRelationNodeIds(eq(agent.getId()), eq("锚点"), isNull(), eq(200), eq(100)))
                .thenReturn(List.of());

        List<MemoryNodeDTO> candidates = memoryService.findConsolidationCandidates(
                agent.getId(), snapshot(anchor), 20, java.util.Set.of());

        assertThat(candidates).hasSize(20);
        assertThat(candidates).extracting(MemoryNodeDTO::getId).doesNotContain(anchor.getId());
        assertThat(candidates).allMatch(memory -> memory.getLastAccessedAt() == null);
    }

    private MemoryNode node(String content, String type, long updatedAt) {
        MemoryNode node = new MemoryNode();
        node.setAgentId(agent.getId());
        node.setType(type);
        node.setContent(content);
        node.setCreatedAt(1L);
        node.setUpdatedAt(updatedAt);
        return node;
    }

    private MemoryEntity entity(String name) {
        MemoryEntity entity = new MemoryEntity();
        entity.setAgentId(agent.getId());
        entity.setName(name);
        entity.setCreatedAt(1L);
        entity.setUpdatedAt(1L);
        return entity;
    }

    private MemoryNodeEntity relation(MemoryNode node, MemoryEntity entity, String description) {
        MemoryNodeEntity relation = new MemoryNodeEntity();
        relation.setAgentId(agent.getId());
        relation.setNodeId(node.getId());
        relation.setEntityId(entity.getId());
        relation.setDescription(description);
        relation.setCreatedAt(1L);
        relation.setUpdatedAt(1L);
        return relation;
    }

    private MemoryNodeDTO snapshot(MemoryNode node) {
        return new MemoryNodeDTO(node.getId(), node.getType(), node.getContent(), node.getLastAccessedAt(),
                node.getCreatedAt(), node.getUpdatedAt(), List.of(), List.of());
    }
}
