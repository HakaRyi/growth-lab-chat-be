package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatGifPageResponse;
import com.go.go.chat.service.ChatGifService;
import com.go.go.common.ApiResponse;
import com.go.go.common.ErrorResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated REST proxy for trending and searched GIFs powered by GIPHY. */
@RestController
@RequestMapping("/api/v1/chat/gifs")
@RequiredArgsConstructor
@Tag(name = "Chat GIFs", description = "Browse trending GIFs and search GIPHY for the chat composer")
@SecurityRequirement(name = "bearerAuth")
public class ChatGifController {

    private final ChatGifService chatGifService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @GetMapping("/trending")
    @Operation(
            summary = "Get trending GIFs",
            description = "Returns paginated trending GIFs from GIPHY with server-side API key protection.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Trending GIFs loaded"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "502",
                description = "GIPHY upstream request failed",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "503",
                description = "GIPHY API key is not configured on the server",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatGifPageResponse>> getTrendingGifs(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            Authentication authentication) {
        authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(chatGifService.getTrending(limit, offset)));
    }

    @GetMapping("/search")
    @Operation(
            summary = "Search GIFs by keyword",
            description = "Searches GIPHY GIFs matching query q with server-side API key protection.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Matching GIFs loaded"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Search query q is blank or exceeds maximum length",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "502",
                description = "GIPHY upstream request failed",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "503",
                description = "GIPHY API key is not configured on the server",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatGifPageResponse>> searchGifs(
            @RequestParam String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            Authentication authentication) {
        authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(chatGifService.search(q, limit, offset)));
    }
}
