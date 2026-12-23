package com.go.go.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.McpServerJsonMapperAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.ToolCallbackConverterAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerAnnotationScannerAutoConfiguration;
import org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerSpecificationFactoryAutoConfiguration;
import org.springframework.ai.mcp.server.webmvc.autoconfigure.McpServerStreamableHttpWebMvcAutoConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Smoke test verifying Spring AI 2.0.4 Streamable HTTP MCP server works cleanly on Spring Boot
 * 4.1.1 at /api/v1/mcp using the production properties from application.properties.
 */
@SpringBootTest(
        classes = McpServerSmokeTest.McpSmokeTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class McpServerSmokeTest {

    private static final String MCP_ENDPOINT_PATH = "/api/v1/mcp";
    private static final String MCP_SESSION_ID_HEADER = "Mcp-Session-Id";
    private static final String ACCEPT_HEADER_VALUE = "application/json, text/event-stream";

    @LocalServerPort
    private int serverPort;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void initializeAndListToolsOverStreamableHttp() throws Exception {
        URI mcpEndpointUri = URI.create("http://localhost:" + serverPort + MCP_ENDPOINT_PATH);

        String initializeRequestBody = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "method": "initialize",
                  "params": {
                    "protocolVersion": "2025-03-26",
                    "capabilities": {},
                    "clientInfo": {
                      "name": "smoke-test-client",
                      "version": "1.0.0"
                    }
                  }
                }
                """;

        HttpResponse<String> initializeResponse = sendMcpPost(mcpEndpointUri, initializeRequestBody, null);
        assertThat(initializeResponse.statusCode()).isEqualTo(200);
        assertThat(initializeResponse.body())
                .contains("project-go-mcp")
                .contains("capabilities");

        String sessionId = initializeResponse.headers().firstValue(MCP_SESSION_ID_HEADER).orElse(null);

        String initializedNotificationBody = """
                {
                  "jsonrpc": "2.0",
                  "method": "notifications/initialized"
                }
                """;
        HttpResponse<String> initializedResponse = sendMcpPost(mcpEndpointUri, initializedNotificationBody, sessionId);
        assertThat(initializedResponse.statusCode()).isBetween(200, 204);

        String listToolsRequestBody = """
                {
                  "jsonrpc": "2.0",
                  "id": 2,
                  "method": "tools/list",
                  "params": {}
                }
                """;
        HttpResponse<String> listToolsResponse = sendMcpPost(mcpEndpointUri, listToolsRequestBody, sessionId);
        assertThat(listToolsResponse.statusCode()).isEqualTo(200);
        assertThat(listToolsResponse.body()).contains("mcp_ping");
    }

    private HttpResponse<String> sendMcpPost(URI endpointUri, String jsonBody, String sessionId)
            throws Exception {
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(endpointUri)
                .header("Content-Type", "application/json")
                .header("Accept", ACCEPT_HEADER_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
        if (sessionId != null && !sessionId.isBlank()) {
            requestBuilder.header(MCP_SESSION_ID_HEADER, sessionId);
        }
        return httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SpringBootConfiguration
    @Import(McpHealthTool.class)
    @ImportAutoConfiguration({
            TomcatServletWebServerAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            JacksonAutoConfiguration.class,
            McpServerJsonMapperAutoConfiguration.class,
            ToolCallbackConverterAutoConfiguration.class,
            McpServerSpecificationFactoryAutoConfiguration.class,
            McpServerAnnotationScannerAutoConfiguration.class,
            McpServerAutoConfiguration.class,
            McpServerStreamableHttpWebMvcAutoConfiguration.class
    })
    static class McpSmokeTestApplication {
    }
}
