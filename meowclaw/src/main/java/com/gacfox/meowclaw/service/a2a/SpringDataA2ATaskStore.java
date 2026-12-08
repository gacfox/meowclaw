package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.entity.A2ATask;
import com.gacfox.meowclaw.repository.A2ATaskRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResult;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.auth.TaskOperation;
import org.a2aproject.sdk.server.tasks.TaskPersistenceException;
import org.a2aproject.sdk.server.tasks.TaskSerializationException;
import org.a2aproject.sdk.server.tasks.TaskStateProvider;
import org.a2aproject.sdk.server.tasks.TaskStore;
import org.a2aproject.sdk.server.tasks.TaskStoreException;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.ListTasksParams;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatus;
import org.a2aproject.sdk.spec.TextPart;
import org.a2aproject.sdk.spec.util.PageToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SpringDataA2ATaskStore implements TaskStore, TaskStateProvider {
    private static final Logger log = LoggerFactory.getLogger(SpringDataA2ATaskStore.class);

    private final A2ATaskRepository taskRepository;
    private final TaskAuthorizationProvider authorizationProvider;
    private final EntityManager entityManager;
    private final Map<String, Object> saveLocks = new ConcurrentHashMap<>();

    @Autowired
    public SpringDataA2ATaskStore(A2ATaskRepository taskRepository,
                                  TaskAuthorizationProvider authorizationProvider,
                                  EntityManager entityManager) {
        this.taskRepository = taskRepository;
        this.authorizationProvider = authorizationProvider;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public void save(Task task, boolean isReplicated) {
        try {
            synchronized (saveLocks.computeIfAbsent(task.id(), ignored -> new Object())) {
                A2ATask entity = taskRepository.findById(task.id()).orElseGet(A2ATask::new);
                if (entity.getTaskId() != null) {
                    entityManager.refresh(entity);
                }
                if (isStaleSnapshot(entity, task)) {
                    log.debug("忽略过期的 A2A Task 快照: taskId={}, persistedState={}, incomingState={}",
                            task.id(), entity.getState(), task.status().state());
                    return;
                }
                entity.setTaskId(task.id());
                entity.setContextId(task.contextId());
                entity.setState(task.status().state().name());
                entity.setStatusTimestamp(task.status().timestamp().toInstant());
                entity.setTaskData(JsonUtil.toJson(task));
                if (task.status().state().isFinal() && entity.getFinalizedAt() == null) {
                    entity.setFinalizedAt(Instant.now());
                }
                taskRepository.saveAndFlush(entity);
            }
        } catch (JsonProcessingException e) {
            throw new TaskSerializationException(task.id(), "无法序列化 A2A Task", e);
        } catch (DataAccessException e) {
            throw new TaskPersistenceException(task.id(), "无法保存 A2A Task", e);
        } finally {
            if (task.status().state().isFinal()) {
                saveLocks.remove(task.id());
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Task get(String taskId) {
        try {
            return taskRepository.findById(taskId).map(entity -> {
                entityManager.refresh(entity);
                return deserialize(entity);
            }).orElse(null);
        } catch (DataAccessException e) {
            throw new TaskPersistenceException(taskId, "无法读取 A2A Task", e);
        }
    }

    @Override
    @Transactional
    public void delete(String taskId) {
        try {
            taskRepository.deleteById(taskId);
        } catch (DataAccessException e) {
            throw new TaskPersistenceException(taskId, "无法删除 A2A Task", e);
        }
    }

    @Transactional
    public void deleteByContextId(String contextId) {
        taskRepository.deleteByContextId(contextId);
    }

    @Override
    @Transactional(readOnly = true)
    public ListTasksResult list(ListTasksParams params, ServerCallContext context) {
        return listWithAuthorization(params, context, authorizationProvider);
    }

    @Override
    @Transactional(readOnly = true)
    public ListTasksResult listAuthorized(ListTasksParams params, ServerCallContext context,
                                          TaskAuthorizationProvider provider) {
        return listWithAuthorization(params, context, provider);
    }

    private ListTasksResult listWithAuthorization(ListTasksParams params, ServerCallContext context,
                                                   TaskAuthorizationProvider provider) {
        if (provider != null && !provider.checkRead(context, "", TaskOperation.LIST_TASKS)) {
            return new ListTasksResult(List.of(), 0, 0, null);
        }
        try {
            Specification<A2ATask> filters = filters(params, null);
            long total = taskRepository.count(filters);
            if (total > Integer.MAX_VALUE) {
                throw new TaskStoreException("A2A Task 数量超出列表返回上限");
            }
            int requestedPageSize = params.getEffectivePageSize();
            PageToken cursor = PageToken.fromString(params.pageToken());
            Specification<A2ATask> pageFilters = filters(params, cursor);
            Sort sort = Sort.by(Sort.Order.desc("statusTimestamp"), Sort.Order.asc("taskId"));
            List<A2ATask> rows = taskRepository.findAll(pageFilters,
                    PageRequest.of(0, requestedPageSize + 1, sort)).getContent();
            boolean hasMore = rows.size() > requestedPageSize;
            List<A2ATask> pageRows = hasMore ? rows.subList(0, requestedPageSize) : rows;
            String nextPageToken = null;
            if (hasMore && !pageRows.isEmpty()) {
                A2ATask last = pageRows.get(pageRows.size() - 1);
                nextPageToken = new PageToken(last.getStatusTimestamp(), last.getTaskId()).toString();
            }
            List<Task> tasks = pageRows.stream()
                    .map(this::deserialize)
                    .map(task -> transformTask(task, params.getEffectiveHistoryLength(), params.shouldIncludeArtifacts()))
                    .toList();
            return new ListTasksResult(tasks, (int) total, tasks.size(), nextPageToken);
        } catch (DataAccessException e) {
            throw new TaskPersistenceException("无法查询 A2A Task 列表", e);
        }
    }

    private Specification<A2ATask> filters(ListTasksParams params, PageToken cursor) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (params.contextId() != null) {
                predicates.add(cb.equal(root.get("contextId"), params.contextId()));
            }
            if (params.status() != null) {
                predicates.add(cb.equal(root.get("state"), params.status().name()));
            }
            if (params.statusTimestampAfter() != null) {
                predicates.add(cb.greaterThan(root.get("statusTimestamp"), params.statusTimestampAfter()));
            }
            if (cursor != null) {
                Instant cursorTimestamp = taskRepository.findById(cursor.id())
                        .map(A2ATask::getStatusTimestamp)
                        .orElse(cursor.timestamp());
                predicates.add(cb.or(
                        cb.lessThan(root.get("statusTimestamp"), cursorTimestamp),
                        cb.and(
                                cb.equal(root.get("statusTimestamp"), cursorTimestamp),
                                cb.greaterThan(root.get("taskId"), cursor.id()))));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private boolean isStaleSnapshot(A2ATask entity, Task incoming) {
        if (entity.getTaskId() == null || entity.getState() == null) {
            return false;
        }
        TaskState persistedState = TaskState.valueOf(entity.getState());
        TaskState incomingState = incoming.status().state();
        if (persistedState.isFinal()) {
            return persistedState != incomingState;
        }
        return incomingState == TaskState.TASK_STATE_SUBMITTED
                && persistedState != TaskState.TASK_STATE_SUBMITTED;
    }

    private Task transformTask(Task task, int historyLength, boolean includeArtifacts) {
        List<Message> history = task.history();
        if (historyLength == 0) {
            history = List.of();
        } else if (history != null && history.size() > historyLength) {
            history = history.subList(history.size() - historyLength, history.size());
        }
        List<Artifact> artifacts = includeArtifacts ? task.artifacts() : List.of();
        return Task.builder(task).history(history).artifacts(artifacts).build();
    }

    private Task deserialize(A2ATask entity) {
        try {
            return JsonUtil.fromJson(entity.getTaskData(), Task.class);
        } catch (JsonProcessingException e) {
            throw new TaskSerializationException(entity.getTaskId(), "无法反序列化 A2A Task", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isTaskActive(String taskId) {
        return taskRepository.findById(taskId)
                .map(entity -> {
                    entityManager.refresh(entity);
                    return !TaskState.valueOf(entity.getState()).isFinal();
                })
                .orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isTaskFinalized(String taskId) {
        return taskRepository.findById(taskId)
                .map(entity -> {
                    entityManager.refresh(entity);
                    return TaskState.valueOf(entity.getState()).isFinal();
                })
                .orElse(false);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void failInterruptedTasksAfterRestart() {
        List<String> nonFinalStates = List.of(
                TaskState.TASK_STATE_SUBMITTED.name(),
                TaskState.TASK_STATE_WORKING.name(),
                TaskState.TASK_STATE_INPUT_REQUIRED.name(),
                TaskState.TASK_STATE_AUTH_REQUIRED.name(),
                TaskState.TASK_STATE_UNSPECIFIED.name());
        for (A2ATask entity : taskRepository.findByStateIn(nonFinalStates)) {
            Task task = deserialize(entity);
            Message message = Message.builder()
                    .role(Message.Role.ROLE_AGENT)
                    .parts(List.of(new TextPart("Meowclaw 服务重启，任务执行已中断")))
                    .build();
            save(Task.builder(task)
                    .status(new TaskStatus(TaskState.TASK_STATE_FAILED, message, null))
                    .build(), false);
        }
    }
}
