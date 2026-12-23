package com.go.go.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Component;

/**
 * Sample MCP tool used in Phase 1 Task 1 to verify Spring AI Streamable HTTP compatibility
 * on Spring Boot 4.1.1 before implementing Personal Access Token auth and Self-Chat tools.
 */
@Component
public class McpHealthTool {

    public record McpPingResponse(String status, String serverName) {
    }

    @McpTool(
            name = "mcp_ping",
            description = "Checks whether the Project Go MCP server is reachable and responding.")
    public McpPingResponse ping() {
        return new McpPingResponse("pong", "project-go-mcp");
    }
}
