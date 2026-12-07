package com.gacfox.meowclaw.repository;

import com.gacfox.meowclaw.entity.ChatEventBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ChatEventBatchRepository extends JpaRepository<ChatEventBatch, Long> {
    List<ChatEventBatch> findByConversationIdOrderByCreatedAtAsc(Long conversationId);

    Optional<ChatEventBatch> findFirstByConversationIdAndTypeAndStatusAndPromptContextJsonIsNotNullOrderByCreatedAtDesc(
            Long conversationId, String type, String status);

    void deleteByConversationId(Long conversationId);

    boolean existsByConversationIdAndStatus(Long conversationId, String status);

    @Query("""
            select count(b) > 0
            from ChatEventBatch b
            where b.status = 'RUNNING'
              and b.conversationId in (
                  select c.id from Conversation c where c.projectId = :projectId
              )
            """)
    boolean existsRunningByProjectId(@Param("projectId") Long projectId);

    @Query("""
            select b
            from ChatEventBatch b
            where b.type in ('USER', 'SUBAGENT_RESULT')
              and exists (
                  select l.id
                  from LlmCallLog l
                  where l.batchId = b.id and l.purpose = 'agent'
              )
              and (:conversationId is null or b.conversationId = :conversationId)
              and (:agentId is null or b.conversationId in (
                  select c.id from Conversation c where c.agentId = :agentId
              ))
              and (:status is null or b.status = :status)
              and (:keyword is null or b.userContent like :keyword)
              and (:startTime is null or b.createdAt >= :startTime)
              and (:endTime is null or b.createdAt <= :endTime)
            order by b.createdAt desc
            """)
    Page<ChatEventBatch> searchTraces(@Param("conversationId") Long conversationId,
                                      @Param("agentId") Long agentId,
                                      @Param("status") String status,
                                      @Param("keyword") String keyword,
                                      @Param("startTime") Long startTime,
                                      @Param("endTime") Long endTime,
                                      Pageable pageable);

    @Query("""
            select b.id
            from ChatEventBatch b
            where b.id in :ids
              and b.type in ('USER', 'SUBAGENT_RESULT')
              and b.status <> 'RUNNING'
              and exists (
                  select l.id
                  from LlmCallLog l
                  where l.batchId = b.id and l.purpose = 'agent'
              )
            """)
    List<Long> findDeletableTraceIds(@Param("ids") Collection<Long> ids);
}
