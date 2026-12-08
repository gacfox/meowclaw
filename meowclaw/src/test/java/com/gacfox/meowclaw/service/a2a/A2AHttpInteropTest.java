package com.gacfox.meowclaw.service.a2a;

import com.gacfox.meowclaw.dto.a2a.UpdateA2AConfigRequest;
import com.gacfox.meowclaw.dto.chat.ChatEventDTO;
import com.gacfox.meowclaw.entity.Agent;
import com.gacfox.meowclaw.repository.AgentRepository;
import com.gacfox.meowclaw.service.chat.ChatService;
import org.a2aproject.sdk.client.http.A2ACardResolver;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.spi.interceptors.ClientCallContext;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResult;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.CancelTaskParams;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.ListTasksParams;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.StreamingEventKind;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskIdParams;
import org.a2aproject.sdk.spec.TaskQueryParams;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "spring.jpa.show-sql=false"
})
class A2AHttpInteropTest {
    @TempDir
    static Path dataDir;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("meowclaw.data-dir", () -> dataDir.toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private A2AConfigService configService;

    @Autowired
    private com.gacfox.meowclaw.repository.A2AContextRepository contextRepository;

    @Autowired
    private com.gacfox.meowclaw.service.guardrail.GuardrailPolicyService guardrailPolicyService;

    @Autowired
    private com.gacfox.meowclaw.repository.ConversationRepository conversationRepository;


    @MockitoBean
    private ChatService chatService;

    private Long agentId;
    private String apiKey;
    private String baseUrl;
    private ClientCallContext callContext;

    @BeforeEach
    void setUp() {
        baseUrl = "http://127.0.0.1:" + port;
        if (agentId == null) {
            Agent agent = new Agent();
            agent.setName("A2A 测试智能体");
            agent.setSubagentDescription("用于协议互操作测试");
            agent.setPersona("不应出现在卡片中的私密人设");
            agent.setLlmId(1L);
            agent.setSecondaryLlmId(1L);
            agent.setAggressiveMemoryRecall(false);
            agent.setAllowAsSubagent(false);
            long now = System.currentTimeMillis();
            agent.setCreatedAt(now);
            agent.setUpdatedAt(now);
            agentId = agentRepository.save(agent).getId();
        }
        apiKey = configService.generateApiKey().getApiKey();
        UpdateA2AConfigRequest request = new UpdateA2AConfigRequest();
        request.setEnabled(true);
        request.setPublicBaseUrl(baseUrl);
        configService.updateConfig(request);
        callContext = new ClientCallContext(Map.of(), Map.of(A2AConstants.API_KEY_HEADER, apiKey));
    }

    @Test
    void a2aCreatedConversationUsesUnlimitedGuardrailPolicy() {
        assertThat(guardrailPolicyService.getUnlimitedPolicyId()).isNotNull();
        when(chatService.chatWithRunId(anyLong(), anyString(), anyList())).thenReturn(new ChatService.ChatRun(
                "policy-run", Flux.just(event("completed", "ok"))));
        AgentCard card = card();
        JSONRPCTransport transport = new JSONRPCTransport(card);
        transport.sendMessage(params("policy-context", "测试"), callContext);

        var context = contextRepository.findById("policy-context").orElseThrow();
        var conversation = conversationRepository.findById(context.getConversationId()).orElseThrow();
        assertThat(conversation.getGuardrailPolicyId()).isEqualTo(guardrailPolicyService.getUnlimitedPolicyId());
    }

    @Test
    void officialClientDiscoversCardSendsMessageAndListsTask() throws Exception {
        when(chatService.chatWithRunId(anyLong(), anyString(), anyList())).thenReturn(new ChatService.ChatRun(
                "sync-run", Flux.just(
                event("content_delta", "你"),
                event("content_delta", "好"),
                event("completed", "你好"))));
        AgentCard card = card();
        assertThat(card.name()).isEqualTo("A2A 测试智能体");
        assertThat(card.description()).doesNotContain("私密人设");
        assertThat(card.supportedInterfaces().get(0).url())
                .isEqualTo(baseUrl + "/a2a/agents/" + agentId);

        {
            JSONRPCTransport transport = new JSONRPCTransport(card);
            EventKind result = transport.sendMessage(params("sync-context", "你好"), callContext);
            assertThat(result).isInstanceOf(Task.class);
            Task task = (Task) result;
            assertThat(task.status().state()).isEqualTo(TaskState.TASK_STATE_COMPLETED);
            assertThat(task.artifacts()).hasSize(1);
            assertThat(task.artifacts().get(0).parts()).hasSize(2);

            Task loaded = transport.getTask(new TaskQueryParams(task.id()), callContext);
            assertThat(loaded.contextId()).isEqualTo("sync-context");
            ListTasksResult list = transport.listTasks(ListTasksParams.builder()
                    .contextId("sync-context").includeArtifacts(true).build(), callContext);
            assertThat(list.totalSize()).isEqualTo(1);
            assertThat(list.tasks().get(0).id()).isEqualTo(task.id());
        }

        HttpResponse<String> unauthorized = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/.well-known/" + agentId + "/agent-card.json"))
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(unauthorized.statusCode()).isEqualTo(401);
    }

    @Test
    void officialClientStreamsAndCancelsTask() throws Exception {
        Sinks.Many<ChatEventDTO> sink = Sinks.many().unicast().onBackpressureBuffer();
        CountDownLatch chatCalled = new CountDownLatch(1);
        when(chatService.chatWithRunId(anyLong(), anyString(), anyList())).thenAnswer(invocation -> {
            chatCalled.countDown();
            return new ChatService.ChatRun("cancel-run", sink.asFlux());
        });
        when(chatService.stop(anyLong(), org.mockito.ArgumentMatchers.eq("cancel-run"))).thenAnswer(invocation -> {
            sink.tryEmitNext(event("stopped", "stopped"));
            sink.tryEmitComplete();
            return true;
        });
        AgentCard card = card();
        List<StreamingEventKind> events = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> streamDone = new CompletableFuture<>();
        CompletableFuture<String> taskIdFuture = new CompletableFuture<>();
        {
            JSONRPCTransport transport = new JSONRPCTransport(card);
            transport.sendMessageStreaming(params("cancel-context", "长任务"),
                    event -> {
                        events.add(event);
                        if (event instanceof Task task) taskIdFuture.complete(task.id());
                        if (event instanceof org.a2aproject.sdk.spec.TaskStatusUpdateEvent statusEvent) {
                            taskIdFuture.complete(statusEvent.taskId());
                        }
                    }, error -> {
                        if (error == null) streamDone.complete(null);
                        else streamDone.completeExceptionally(error);
                    }, callContext);
            assertThat(chatCalled.await(10, TimeUnit.SECONDS)).isTrue();
            String taskId = taskIdFuture.get(10, TimeUnit.SECONDS);

            Task canceled = transport.cancelTask(new CancelTaskParams(taskId), callContext);
            assertThat(canceled.status().state()).isEqualTo(TaskState.TASK_STATE_CANCELED);
            streamDone.get(10, TimeUnit.SECONDS);
            assertThat(events).isNotEmpty();
        }
    }

    @Test
    void sameContextReusesOneConversationAcrossTasks() {
        List<Long> conversationIds = new CopyOnWriteArrayList<>();
        when(chatService.chatWithRunId(anyLong(), anyString(), anyList())).thenAnswer(invocation -> {
            conversationIds.add(invocation.getArgument(0));
            return new ChatService.ChatRun("multi-run", Flux.just(event("completed", "完成")));
        });
        AgentCard card = card();
        JSONRPCTransport transport = new JSONRPCTransport(card);

        Task first = (Task) transport.sendMessage(params("multi-turn-context", "第一轮"), callContext);
        Task second = (Task) transport.sendMessage(params("multi-turn-context", "第二轮"), callContext);

        assertThat(first.id()).isNotEqualTo(second.id());
        assertThat(first.contextId()).isEqualTo(second.contextId());
        assertThat(contextRepository.findById("multi-turn-context")).isPresent();
        assertThat(conversationIds).hasSize(2);
        assertThat(conversationIds.get(0)).isEqualTo(conversationIds.get(1));
        ListTasksResult tasks = transport.listTasks(ListTasksParams.builder()
                .contextId("multi-turn-context").build(), callContext);
        assertThat(tasks.totalSize()).isEqualTo(2);
    }

    @Test
    void taskCanBeResubscribedBeforeCompletion() throws Exception {
        Sinks.Many<ChatEventDTO> sink = Sinks.many().unicast().onBackpressureBuffer();
        CountDownLatch chatCalled = new CountDownLatch(1);
        when(chatService.chatWithRunId(anyLong(), anyString(), anyList())).thenAnswer(invocation -> {
            chatCalled.countDown();
            return new ChatService.ChatRun("resubscribe-run", sink.asFlux());
        });
        AgentCard card = card();
        JSONRPCTransport transport = new JSONRPCTransport(card);
        CompletableFuture<String> taskIdFuture = new CompletableFuture<>();
        CompletableFuture<Void> initialDone = new CompletableFuture<>();
        CompletableFuture<Void> resubscribeDone = new CompletableFuture<>();

        transport.sendMessageStreaming(params("resubscribe-context", "长任务"), event -> {
            if (event instanceof Task task) taskIdFuture.complete(task.id());
            if (event instanceof TaskStatusUpdateEvent statusEvent) taskIdFuture.complete(statusEvent.taskId());
        }, error -> complete(initialDone, error), callContext);
        assertThat(chatCalled.await(10, TimeUnit.SECONDS)).isTrue();
        String taskId = taskIdFuture.get(10, TimeUnit.SECONDS);

        List<StreamingEventKind> replayed = new CopyOnWriteArrayList<>();
        CountDownLatch resubscribed = new CountDownLatch(1);
        transport.subscribeToTask(new TaskIdParams(taskId), event -> {
            replayed.add(event);
            resubscribed.countDown();
        }, error -> complete(resubscribeDone, error), callContext);
        assertThat(resubscribed.await(10, TimeUnit.SECONDS)).isTrue();
        sink.tryEmitNext(event("content_delta", "结果"));
        sink.tryEmitNext(event("completed", "结果"));
        sink.tryEmitComplete();

        initialDone.get(10, TimeUnit.SECONDS);
        resubscribeDone.get(10, TimeUnit.SECONDS);
        assertThat(replayed).isNotEmpty();
        assertThat(transport.getTask(new TaskQueryParams(taskId), callContext).status().state())
                .isEqualTo(TaskState.TASK_STATE_COMPLETED);
    }

    @Test
    void disabledSwitchClosesAgentEndpoints() throws Exception {
        UpdateA2AConfigRequest request = new UpdateA2AConfigRequest();
        request.setEnabled(false);
        request.setPublicBaseUrl(baseUrl);
        configService.updateConfig(request);
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl + "/.well-known/" + agentId + "/agent-card.json"))
                            .header(A2AConstants.API_KEY_HEADER, apiKey).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(404);
        } finally {
            request.setEnabled(true);
            configService.updateConfig(request);
        }
    }

    private void complete(CompletableFuture<Void> future, Throwable error) {
        if (error == null) future.complete(null);
        else future.completeExceptionally(error);
    }

    private AgentCard card() {
        return A2ACardResolver.builder()
                .baseUrl(baseUrl)
                .tenant(agentId.toString())
                .authHeader(A2AConstants.API_KEY_HEADER, apiKey)
                .build()
                .getAgentCard();
    }

    private MessageSendParams params(String contextId, String text) {
        Message message = Message.builder()
                .role(Message.Role.ROLE_USER)
                .parts(List.of(new TextPart(text)))
                .contextId(contextId)
                .build();
        return MessageSendParams.builder().message(message).build();
    }

    private ChatEventDTO event(String type, String content) {
        return ChatEventDTO.builder().type(type).content(content).build();
    }
}
