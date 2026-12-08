package com.gacfox.meowclaw.controller.a2a;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.a2aspring.web.JsonRpcRequestDispatcher;
import io.a2aspring.web.ServerCallContextFactory;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.AuthenticatedUser;
import org.a2aproject.sdk.server.tasks.TaskPersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class A2AJsonRpcControllerTest {
    private JsonRpcRequestDispatcher dispatcher;
    private A2AJsonRpcController controller;

    @BeforeEach
    void setUp() {
        dispatcher = mock(JsonRpcRequestDispatcher.class);
        ServerCallContextFactory contextFactory = request -> new ServerCallContext(
                new AuthenticatedUser("test"), Map.of(), Set.of());
        controller = new A2AJsonRpcController(dispatcher, contextFactory, mock(ScheduledExecutorService.class));
    }

    @Test
    void validJsonWithInvalidEnvelopeReturnsInvalidRequest() throws Exception {
        ResponseEntity<?> response = controller.jsonRpc(1L, "{}", request("application/json"));

        assertThat(errorCode(response)).isEqualTo(-32600);
    }

    @Test
    void objectIdReturnsInvalidRequest() throws Exception {
        ResponseEntity<?> response = controller.jsonRpc(1L,
                "{\"jsonrpc\":\"2.0\",\"method\":\"tasks/get\",\"id\":{},\"params\":{\"id\":\"task\"}}",
                request("application/json"));

        assertThat(errorCode(response)).isEqualTo(-32600);
    }

    @Test
    void malformedJsonReturnsParseError() throws Exception {
        ResponseEntity<?> response = controller.jsonRpc(1L, "{not-json", request("application/json"));

        assertThat(errorCode(response)).isEqualTo(-32700);
    }

    @Test
    void lookalikeMediaTypeIsRejected() throws Exception {
        ResponseEntity<?> response = controller.jsonRpc(1L, "{}", request("application/jsonp"));

        assertThat(errorCode(response)).isEqualTo(-32005);
    }

    @Test
    void persistenceFailureReturnsInternalError() throws Exception {
        when(dispatcher.isStreaming(anyString())).thenReturn(false);
        when(dispatcher.dispatch(anyString(), any(ServerCallContext.class)))
                .thenThrow(new TaskPersistenceException("database down"));
        ResponseEntity<?> response = controller.jsonRpc(1L,
                "{\"jsonrpc\":\"2.0\",\"method\":\"tasks/get\",\"id\":1,\"params\":{\"id\":\"task\"}}",
                request("application/json"));

        assertThat(errorCode(response)).isEqualTo(-32603);
    }

    private MockHttpServletRequest request(String contentType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContentType(contentType);
        return request;
    }

    private int errorCode(ResponseEntity<?> response) {
        JsonObject body = JsonParser.parseString((String) response.getBody()).getAsJsonObject();
        return body.getAsJsonObject("error").get("code").getAsInt();
    }
}
