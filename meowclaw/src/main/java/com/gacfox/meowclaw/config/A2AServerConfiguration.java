package com.gacfox.meowclaw.config;

import com.gacfox.meowclaw.service.a2a.A2AAgentCardService;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.auth.TaskAuthorizationProvider;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.events.QueueManager;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.tasks.PushNotificationConfigStore;
import org.a2aproject.sdk.server.tasks.TaskStore;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.*;

@Configuration
public class A2AServerConfiguration {
    private static final int MAX_POOL_SIZE = 64;
    private static final long KEEP_ALIVE_SECONDS = 60L;

    @Bean
    AgentCard a2aAgentCard(A2AAgentCardService agentCardService) {
        return agentCardService.getInternalAgentCard();
    }

    @Bean(destroyMethod = "shutdown")
    ExecutorService a2aExecutor() {
        return cachedThreadPool("a2a-agent-");
    }

    @Bean(destroyMethod = "shutdown")
    ExecutorService a2aEventConsumerExecutor() {
        return cachedThreadPool("a2a-event-consumer-");
    }

    @Bean(destroyMethod = "shutdown")
    ScheduledExecutorService a2aSseHeartbeatExecutor() {
        return Executors.newSingleThreadScheduledExecutor(threadFactory("a2a-sse-heartbeat-"));
    }

    @Bean
    JSONRPCHandler a2aJsonRpcHandler(AgentExecutor agentExecutor,
                                     AgentCard agentCard,
                                     TaskStore taskStore,
                                     QueueManager queueManager,
                                     MainEventBusProcessor eventBusProcessor,
                                     PushNotificationConfigStore pushConfigStore,
                                     TaskAuthorizationProvider authorizationProvider,
                                     ExecutorService a2aExecutor,
                                     ExecutorService a2aEventConsumerExecutor) {
        // 不让 DefaultRequestHandler 成为独立 Spring Bean，避免其 CDI @PostConstruct
        // 覆盖此处显式提供的授权提供器与线程池配置。
        DefaultRequestHandler requestHandler = DefaultRequestHandler.builder()
                .agentExecutor(agentExecutor)
                .taskStore(taskStore)
                .queueManager(queueManager)
                .pushConfigStore(pushConfigStore)
                .mainEventBusProcessor(eventBusProcessor)
                .authorizationProvider(authorizationProvider)
                .authorizationRequired(true)
                .executor(a2aExecutor)
                .eventConsumerExecutor(a2aEventConsumerExecutor)
                .agentCompletionTimeoutSeconds(600)
                .consumptionCompletionTimeoutSeconds(30)
                .reconciliationTimeoutSeconds(5)
                .pushNotificationsEnabled(false)
                .build();
        return new JSONRPCHandler(agentCard, requestHandler, a2aExecutor);
    }

    private ExecutorService cachedThreadPool(String threadNamePrefix) {
        return new ThreadPoolExecutor(0, MAX_POOL_SIZE, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS,
                new SynchronousQueue<>(), threadFactory(threadNamePrefix));
    }

    private ThreadFactory threadFactory(String prefix) {
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + System.nanoTime());
            thread.setDaemon(true);
            return thread;
        };
    }
}
