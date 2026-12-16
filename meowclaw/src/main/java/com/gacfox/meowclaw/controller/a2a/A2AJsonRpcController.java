package com.gacfox.meowclaw.controller.a2a;

import com.gacfox.meowclaw.service.a2a.A2AConstants;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.a2aspring.web.JsonRpcRequestDispatcher;
import io.a2aspring.web.ServerCallContextFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.server.ServerCallContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 仅负责 Servlet 与官方 JSONRPC dispatcher 之间的适配，不实现协议方法。
 */
@RestController
public class A2AJsonRpcController {
    private static final Logger log = LoggerFactory.getLogger(A2AJsonRpcController.class);
    private static final long SSE_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(630);

    private final JsonRpcRequestDispatcher dispatcher;
    private final ServerCallContextFactory contextFactory;
    private final ScheduledExecutorService heartbeatExecutor;

    @Autowired
    public A2AJsonRpcController(JsonRpcRequestDispatcher dispatcher, ServerCallContextFactory contextFactory,
                                ScheduledExecutorService a2aSseHeartbeatExecutor) {
        this.dispatcher = dispatcher;
        this.contextFactory = contextFactory;
        this.heartbeatExecutor = a2aSseHeartbeatExecutor;
    }

    @PostMapping("/a2a/agents/{agentId:[0-9]+}")
    public ResponseEntity<?> jsonRpc(@PathVariable Long agentId, @RequestBody String request,
                                     HttpServletRequest servletRequest) throws Exception {
        servletRequest.setAttribute(A2AConstants.AGENT_ID_ATTRIBUTE, agentId);
        ServerCallContext context = contextFactory.create(servletRequest);
        if (!supportedContentType(servletRequest.getContentType())) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32005, "Content type is not supported")));
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(request);
        } catch (RuntimeException e) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32700, "Parse error")));
        }
        if (!parsed.isJsonObject()) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32600, "Invalid Request")));
        }
        JsonObject root = parsed.getAsJsonObject();
        try {
            validateEnvelope(root);
        } catch (RuntimeException e) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32600, "Invalid Request")));
        }
        try {
            if (!dispatcher.isStreaming(request)) {
                String response = dispatcher.dispatch(request, context);
                return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response);
            }
            ResponseBodyEmitter emitter = new ResponseBodyEmitter(SSE_TIMEOUT_MS);
            ScheduledFuture<?> heartbeat = heartbeatExecutor.scheduleWithFixedDelay(() -> {
                try {
                    emitter.send(": keep-alive\n\n", MediaType.TEXT_PLAIN);
                } catch (Exception e) {
                    emitter.completeWithError(e);
                }
            }, 15, 15, TimeUnit.SECONDS);
            Runnable cancelCallback = () -> {
                heartbeat.cancel(false);
                context.invokeEventConsumerCancelCallback();
            };
            emitter.onCompletion(cancelCallback);
            emitter.onTimeout(cancelCallback);
            emitter.onError(ignored -> cancelCallback.run());
            dispatcher.dispatchStreaming(request, context).subscribe(new java.util.concurrent.Flow.Subscriber<>() {
                @Override
                public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
                    subscription.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse response) {
                    try {
                        emitter.send("data: " + JsonUtil.toJson(response) + "\n\n", MediaType.TEXT_PLAIN);
                    } catch (Exception e) {
                        emitter.completeWithError(e);
                    }
                }

                @Override
                public void onError(Throwable throwable) {
                    emitter.completeWithError(throwable);
                }

                @Override
                public void onComplete() {
                    emitter.complete();
                }
            });
            return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
        } catch (org.a2aproject.sdk.spec.A2AError e) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request,
                            e.getCode() == null ? -32006 : e.getCode(), e.getMessage())));
        } catch (com.google.gson.JsonParseException | IllegalArgumentException e) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32602, "Invalid params")));
        } catch (Exception e) {
            log.error("A2A JSON-RPC 内部错误: agentId={}", agentId, e);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(errorResponse(request, -32603, "Internal error")));
        }
    }

    private boolean supportedContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType mediaType = MediaType.parseMediaType(contentType);
            return "application".equalsIgnoreCase(mediaType.getType())
                    && ("json".equalsIgnoreCase(mediaType.getSubtype())
                    || "a2a+json".equalsIgnoreCase(mediaType.getSubtype()));
        } catch (Exception e) {
            return false;
        }
    }

    private void validateEnvelope(JsonObject root) {
        boolean invalidId = root.has("id") && !root.get("id").isJsonNull()
                && (!root.get("id").isJsonPrimitive()
                || (!root.getAsJsonPrimitive("id").isString()
                && !root.getAsJsonPrimitive("id").isNumber()));
        if (!root.has("jsonrpc") || !root.get("jsonrpc").isJsonPrimitive()
                || !root.getAsJsonPrimitive("jsonrpc").isString()
                || !"2.0".equals(root.get("jsonrpc").getAsString())
                || !root.has("method") || !root.get("method").isJsonPrimitive()
                || !root.getAsJsonPrimitive("method").isString()
                || root.get("method").getAsString().isBlank()
                || invalidId) {
            throw new IllegalArgumentException("Invalid JSON-RPC envelope");
        }
    }

    private Map<String, Object> errorResponse(String request, int code, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        try {
            JsonObject root = JsonParser.parseString(request).getAsJsonObject();
            response.put("id", root.has("id")
                    ? JsonUtil.OBJECT_MAPPER.fromJson(root.get("id"), Object.class) : null);
        } catch (RuntimeException ignored) {
            response.put("id", null);
        }
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        error.put("data", java.util.List.of(Map.of(
                "@type", "type.googleapis.com/google.rpc.ErrorInfo",
                "reason", switch (code) {
                    case -32001 -> "TASK_NOT_FOUND";
                    case -32002 -> "TASK_NOT_CANCELABLE";
                    case -32003 -> "PUSH_NOTIFICATION_NOT_SUPPORTED";
                    case -32004 -> "UNSUPPORTED_OPERATION";
                    case -32005 -> "CONTENT_TYPE_NOT_SUPPORTED";
                    case -32009 -> "VERSION_NOT_SUPPORTED";
                    case -32700 -> "PARSE_ERROR";
                    case -32600 -> "INVALID_REQUEST";
                    case -32602 -> "INVALID_PARAMS";
                    case -32603 -> "INTERNAL_ERROR";
                    default -> "INTERNAL_ERROR";
                },
                "domain", "a2a-protocol.org")));
        response.put("error", error);
        return response;
    }
}
