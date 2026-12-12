package com.gacfox.meowclaw.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "spring.jpa.show-sql=false"
})
class WebMvcConfigIntegrationTest {
    @TempDir
    static Path dataDir;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("meowclaw.data-dir", () -> dataDir.toString());
    }

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void rootAndSpaRoutesServeFrontendIndex() throws Exception {
        for (String path : List.of("/", "/index.html", "/chat")) {
            HttpResponse<String> response = get(path);
            assertThat(response.statusCode()).as("GET %s", path).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("text/html");
            assertThat(response.body()).contains("<title>MeowClaw - 喵爪智能体</title>", "<div id=\"root\"></div>");
        }
    }

    @Test
    void reservedPathsAreNotHandledBySpaFallback() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl("/")))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        assertThat(httpClient.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        assertThat(get("/a2a").statusCode()).isEqualTo(404);
        assertThat(get("/.well-known/agent-card.json").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl(path))).GET().build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String baseUrl(String path) {
        return "http://127.0.0.1:" + port + path;
    }
}
