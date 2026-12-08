package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.repository.A2ATaskRepository;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResult;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.AuthenticatedUser;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.ListTasksParams;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatus;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.sql.init.mode=always"
})
class SpringDataA2ATaskStoreTest {
    @Autowired
    private A2ATaskRepository repository;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    private SpringDataA2ATaskStore store;
    private ServerCallContext callContext;

    @BeforeEach
    void setUp() {
        TaskAuthorizationProvider provider = new A2ATaskAuthorizationProvider();
        store = new SpringDataA2ATaskStore(repository, provider, entityManager);
        callContext = new ServerCallContext(new AuthenticatedUser(A2AConstants.API_KEY_USERNAME),
                Map.of(), Set.of());
    }

    @Test
    void savesLoadsAndPaginatesWithStableOrdering() {
        Instant timestamp = Instant.parse("2026-12-08T12:00:00Z");
        store.save(task("task-b", "ctx", TaskState.TASK_STATE_WORKING, timestamp), false);
        store.save(task("task-a", "ctx", TaskState.TASK_STATE_WORKING, timestamp), false);
        store.save(task("task-c", "ctx", TaskState.TASK_STATE_COMPLETED, timestamp.plusSeconds(1)), false);

        ListTasksResult first = store.list(ListTasksParams.builder().pageSize(2).includeArtifacts(true).build(), callContext);
        assertThat(first.totalSize()).isEqualTo(3);
        assertThat(first.tasks()).extracting(Task::id).containsExactly("task-c", "task-a");
        assertThat(first.nextPageToken()).isNotBlank();
        assertThat(first.tasks().get(0).artifacts()).hasSize(1);

        ListTasksResult second = store.list(ListTasksParams.builder()
                .pageSize(2).pageToken(first.nextPageToken()).build(), callContext);
        assertThat(second.totalSize()).isEqualTo(3);
        assertThat(second.tasks()).extracting(Task::id).containsExactly("task-b");
        assertThat(second.nextPageToken()).isNull();
        assertThat(second.tasks().get(0).history()).isEmpty();
        assertThat(second.tasks().get(0).artifacts()).isEmpty();
    }

    @Test
    void statusTimestampAfterKeepsSubMillisecondPrecision() {
        Instant first = Instant.parse("2026-12-08T12:00:00.123400Z");
        Instant second = Instant.parse("2026-12-08T12:00:00.123900Z");
        store.save(task("task-before", "ctx", TaskState.TASK_STATE_WORKING, first), false);
        store.save(task("task-after", "ctx", TaskState.TASK_STATE_WORKING, second), false);

        ListTasksResult result = store.list(ListTasksParams.builder()
                .statusTimestampAfter(first).build(), callContext);

        assertThat(result.tasks()).extracting(Task::id).containsExactly("task-after");
    }

    @Test
    void paginationDoesNotSkipTasksWithinCursorMillisecond() {
        store.save(task("a-next", "ctx", TaskState.TASK_STATE_WORKING,
                Instant.parse("2026-12-08T12:00:00.123400Z")), false);
        store.save(task("z-last", "ctx", TaskState.TASK_STATE_WORKING,
                Instant.parse("2026-12-08T12:00:00.123900Z")), false);

        ListTasksResult first = store.list(ListTasksParams.builder().pageSize(1).build(), callContext);
        ListTasksResult second = store.list(ListTasksParams.builder()
                .pageSize(1).pageToken(first.nextPageToken()).build(), callContext);

        assertThat(first.tasks()).extracting(Task::id).containsExactly("z-last");
        assertThat(second.tasks()).extracting(Task::id).containsExactly("a-next");
    }

    @Test
    void staleSnapshotsCannotOverwriteTerminalOrWorkingState() {
        Task completed = task("task-final", "ctx", TaskState.TASK_STATE_COMPLETED, Instant.now());
        store.save(completed, false);
        store.save(task("task-final", "ctx", TaskState.TASK_STATE_WORKING, Instant.now()), false);
        assertThat(store.get("task-final").status().state()).isEqualTo(TaskState.TASK_STATE_COMPLETED);

        store.save(task("task-working", "ctx", TaskState.TASK_STATE_WORKING, Instant.now()), false);
        store.save(task("task-working", "ctx", TaskState.TASK_STATE_SUBMITTED, Instant.now()), false);
        assertThat(store.get("task-working").status().state()).isEqualTo(TaskState.TASK_STATE_WORKING);
    }

    @Test
    void recoveryMarksActiveTasksFailedAndPreservesFirstFinalizedAt() {
        Task working = task("task-working", "ctx", TaskState.TASK_STATE_WORKING, Instant.now());
        store.save(working, false);
        store.failInterruptedTasksAfterRestart();
        Task failed = store.get("task-working");
        assertThat(failed.status().state()).isEqualTo(TaskState.TASK_STATE_FAILED);
        Instant finalizedAt = repository.findById("task-working").orElseThrow().getFinalizedAt();
        assertThat(finalizedAt).isNotNull();

        store.save(failed, false);
        assertThat(repository.findById("task-working").orElseThrow().getFinalizedAt()).isEqualTo(finalizedAt);
        assertThat(store.isTaskActive("task-working")).isFalse();
        assertThat(store.isTaskFinalized("task-working")).isTrue();
    }

    private Task task(String id, String contextId, TaskState state, Instant timestamp) {
        Message message = Message.builder()
                .role(Message.Role.ROLE_USER)
                .parts(List.of(new TextPart("hello")))
                .messageId("message-" + id)
                .taskId(id)
                .contextId(contextId)
                .build();
        Artifact artifact = Artifact.builder()
                .artifactId("artifact-" + id)
                .parts(List.of(new TextPart("result")))
                .build();
        return Task.builder()
                .id(id)
                .contextId(contextId)
                .status(new TaskStatus(state, null, OffsetDateTime.ofInstant(timestamp, ZoneOffset.UTC)))
                .history(message)
                .artifacts(List.of(artifact))
                .build();
    }
}
