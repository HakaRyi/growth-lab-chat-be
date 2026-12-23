package com.go.go.chat.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.go.go.chat.config.ChatGifProperties;
import com.go.go.chat.dto.ChatGifItemResponse;
import com.go.go.chat.dto.ChatGifPageResponse;
import com.go.go.common.ErrorCode;
import com.go.go.exception.ExternalServiceException;
import com.go.go.exception.FieldValidationException;
import java.net.http.HttpClient;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Proxies GIPHY trending and search endpoints with short-lived in-memory caching,
 * normalized sizing metadata, and safe error handling that never leaks {@code api_key}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatGifServiceImpl implements ChatGifService {

    private static final int MAX_QUERY_LENGTH = 100;
    private static final int MAX_GIPHY_OFFSET = 4999;
    private static final int MAX_CACHE_ENTRIES = 200;
    private static final int DEFAULT_DIMENSION_PX = 200;
    private static final String BUNDLE_MESSAGING = "messaging_non_clips";
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final ChatGifProperties chatGifProperties;
    private final Map<String, CachedGifPage> responseCache = new ConcurrentHashMap<>();
    private volatile RestClient giphyRestClient;

    private RestClient getGiphyRestClient() {
        RestClient client = giphyRestClient;
        if (client == null) {
            client = buildDefaultRestClient(chatGifProperties);
            giphyRestClient = client;
        }
        return client;
    }

    private static RestClient buildDefaultRestClient(ChatGifProperties properties) {
        int connectTimeoutMs = Math.max(500, properties.getConnectTimeoutMs());
        int readTimeoutMs = Math.max(500, properties.getReadTimeoutMs());
        HttpClient.Builder httpClientBuilder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs));
        try {
            // Pin TLSv1.2 for GIPHY edge compatibility on Java 21 (avoids TLS 1.3 handshake resets)
            SSLContext tls12Context = SSLContext.getInstance("TLSv1.2");
            tls12Context.init(null, null, null);
            SSLParameters tls12Params = new SSLParameters();
            tls12Params.setProtocols(new String[] {"TLSv1.2"});
            httpClientBuilder.sslContext(tls12Context).sslParameters(tls12Params);
        } catch (NoSuchAlgorithmException | KeyManagementException ex) {
            log.debug("Falling back to default SSLContext for GIPHY client: {}", ex.getMessage());
        }
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClientBuilder.build());
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder()
                .baseUrl(normalizeBaseUrl(properties.getBaseUrl()))
                .requestFactory(requestFactory)
                .build();
    }

    private static String normalizeBaseUrl(String rawBaseUrl) {
        String trimmed = rawBaseUrl == null ? "" : rawBaseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? "https://api.giphy.com/v1/gifs" : trimmed;
    }

    @Override
    public ChatGifPageResponse getTrending(Integer limit, Integer offset) {
        String apiKey = requireConfiguredApiKey();
        int resolvedLimit = clampLimit(limit);
        int resolvedOffset = clampOffset(offset);
        String cacheKey = "trending|" + resolvedLimit + "|" + resolvedOffset + "|" + chatGifProperties.getRating();

        ChatGifPageResponse cachedPage = findFreshCachedPage(cacheKey);
        if (cachedPage != null) {
            return cachedPage;
        }

        String rawJson = executeTrendingRequest(apiKey, resolvedLimit, resolvedOffset);
        ChatGifPageResponse gifPage = parseGiphyResponse(rawJson, resolvedLimit, resolvedOffset);
        putCachedPage(cacheKey, gifPage);
        return gifPage;
    }

    @Override
    public ChatGifPageResponse search(String query, Integer limit, Integer offset) {
        String apiKey = requireConfiguredApiKey();
        String normalizedQuery = validateAndNormalizeQuery(query);
        int resolvedLimit = clampLimit(limit);
        int resolvedOffset = clampOffset(offset);
        String cacheKey = "search|"
                + normalizedQuery.toLowerCase()
                + "|"
                + resolvedLimit
                + "|"
                + resolvedOffset
                + "|"
                + chatGifProperties.getRating();

        ChatGifPageResponse cachedPage = findFreshCachedPage(cacheKey);
        if (cachedPage != null) {
            return cachedPage;
        }

        String rawJson = executeSearchRequest(apiKey, normalizedQuery, resolvedLimit, resolvedOffset);
        ChatGifPageResponse gifPage = parseGiphyResponse(rawJson, resolvedLimit, resolvedOffset);
        putCachedPage(cacheKey, gifPage);
        return gifPage;
    }

    private String requireConfiguredApiKey() {
        String apiKey = chatGifProperties.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new ExternalServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    ErrorCode.GIF_NOT_CONFIGURED,
                    "GIPHY API key is not configured on the server");
        }
        return apiKey.trim();
    }

    private String validateAndNormalizeQuery(String rawQuery) {
        String trimmed = rawQuery == null ? "" : rawQuery.trim();
        if (trimmed.isEmpty()) {
            throw new FieldValidationException("q", "Search query must not be blank");
        }
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new FieldValidationException(
                    "q", "Search query must be at most " + MAX_QUERY_LENGTH + " characters");
        }
        return trimmed;
    }

    private int clampLimit(Integer requestedLimit) {
        int maxLimit = Math.max(1, chatGifProperties.getMaxLimit());
        int defaultLimit = Math.max(1, Math.min(chatGifProperties.getDefaultLimit(), maxLimit));
        if (requestedLimit == null) {
            return defaultLimit;
        }
        return Math.max(1, Math.min(requestedLimit, maxLimit));
    }

    private int clampOffset(Integer requestedOffset) {
        if (requestedOffset == null) {
            return 0;
        }
        return Math.max(0, Math.min(requestedOffset, MAX_GIPHY_OFFSET));
    }

    private String executeTrendingRequest(String apiKey, int limit, int offset) {
        return executeGetWithSingleRetry("trending", () -> getGiphyRestClient()
                .get()
                .uri(uriBuilder -> uriBuilder
                        .path("/trending")
                        .queryParam("api_key", apiKey)
                        .queryParam("limit", limit)
                        .queryParam("offset", offset)
                        .queryParam("rating", chatGifProperties.getRating())
                        .queryParam("bundle", BUNDLE_MESSAGING)
                        .build())
                .retrieve()
                .body(String.class));
    }

    private String executeSearchRequest(String apiKey, String query, int limit, int offset) {
        return executeGetWithSingleRetry("search", () -> getGiphyRestClient()
                .get()
                .uri(uriBuilder -> uriBuilder
                        .path("/search")
                        .queryParam("api_key", apiKey)
                        .queryParam("q", query)
                        .queryParam("limit", limit)
                        .queryParam("offset", offset)
                        .queryParam("rating", chatGifProperties.getRating())
                        .queryParam("bundle", BUNDLE_MESSAGING)
                        .build())
                .retrieve()
                .body(String.class));
    }

    private String executeGetWithSingleRetry(String operationName, java.util.function.Supplier<String> requestCall) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return requestCall.get();
            } catch (RestClientResponseException ex) {
                log.warn(
                        "GIPHY {} request failed with HTTP status {} (attempt {})",
                        operationName,
                        ex.getStatusCode().value(),
                        attempt);
                throw new ExternalServiceException(
                        HttpStatus.BAD_GATEWAY, ErrorCode.GIF_PROVIDER_ERROR, "Unable to load GIFs from GIPHY", ex);
            } catch (RestClientException ex) {
                String rootCauseName = ex.getCause() != null
                        ? ex.getCause().getClass().getSimpleName()
                        : ex.getClass().getSimpleName();
                log.warn(
                        "GIPHY {} request failed on attempt {} ({}: {})",
                        operationName,
                        attempt,
                        ex.getClass().getSimpleName(),
                        rootCauseName);
                if (attempt == 2) {
                    throw new ExternalServiceException(
                            HttpStatus.BAD_GATEWAY,
                            ErrorCode.GIF_PROVIDER_ERROR,
                            "Unable to load GIFs from GIPHY",
                            ex);
                }
            }
        }
        throw new ExternalServiceException(
                HttpStatus.BAD_GATEWAY, ErrorCode.GIF_PROVIDER_ERROR, "Unable to load GIFs from GIPHY");
    }

    private ChatGifPageResponse parseGiphyResponse(String rawJson, int limit, int offset) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new ExternalServiceException(
                    HttpStatus.BAD_GATEWAY, ErrorCode.GIF_PROVIDER_ERROR, "Unable to load GIFs from GIPHY");
        }
        try {
            JsonNode responseRoot = JSON_MAPPER.readTree(rawJson);
            JsonNode dataArray = responseRoot.path("data");
            List<ChatGifItemResponse> gifItems = new ArrayList<>();
            if (dataArray.isArray()) {
                for (JsonNode gifNode : dataArray) {
                    ChatGifItemResponse mappedGif = toGifItemResponse(gifNode);
                    if (mappedGif != null) {
                        gifItems.add(mappedGif);
                    }
                }
            }
            JsonNode paginationNode = responseRoot.path("pagination");
            int totalCount = Math.max(gifItems.size(), paginationNode.path("total_count").asInt(gifItems.size()));
            int returnedCount = paginationNode.path("count").asInt(gifItems.size());
            boolean hasMore = returnedCount > 0
                    && !gifItems.isEmpty()
                    && (offset + returnedCount) < totalCount
                    && (offset + limit) <= MAX_GIPHY_OFFSET;
            return new ChatGifPageResponse(List.copyOf(gifItems), offset, limit, totalCount, hasMore);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to parse GIPHY JSON payload: {}", ex.getOriginalMessage());
            throw new ExternalServiceException(
                    HttpStatus.BAD_GATEWAY, ErrorCode.GIF_PROVIDER_ERROR, "Unable to load GIFs from GIPHY", ex);
        }
    }

    private ChatGifItemResponse toGifItemResponse(JsonNode gifNode) {
        String gifId = trimToNull(gifNode.path("id").asText(null));
        if (gifId == null) {
            return null;
        }
        JsonNode imagesNode = gifNode.path("images");
        JsonNode primaryRendition = selectFirstRenditionWithUrl(
                imagesNode.path("fixed_width"),
                imagesNode.path("downsized"),
                imagesNode.path("original"));
        if (primaryRendition == null) {
            return null;
        }
        String primaryUrl = trimToNull(primaryRendition.path("url").asText(null));
        if (primaryUrl == null) {
            return null;
        }
        JsonNode previewRendition = selectFirstRenditionWithUrl(
                imagesNode.path("fixed_width_small"),
                imagesNode.path("fixed_width"),
                primaryRendition);
        String previewUrl = previewRendition != null
                ? trimToNull(previewRendition.path("url").asText(null))
                : primaryUrl;
        if (previewUrl == null) {
            previewUrl = primaryUrl;
        }

        int width = parsePositiveInt(primaryRendition.path("width").asText(null), DEFAULT_DIMENSION_PX);
        int height = parsePositiveInt(primaryRendition.path("height").asText(null), DEFAULT_DIMENSION_PX);
        String title = trimToNull(gifNode.path("title").asText(null));
        return new ChatGifItemResponse(gifId, title, primaryUrl, previewUrl, width, height);
    }

    private JsonNode selectFirstRenditionWithUrl(JsonNode... candidates) {
        for (JsonNode candidate : candidates) {
            if (candidate != null && !candidate.isMissingNode() && trimToNull(candidate.path("url").asText(null)) != null) {
                return candidate;
            }
        }
        return null;
    }

    private int parsePositiveInt(String rawValue, int fallbackValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return fallbackValue;
        }
        try {
            int parsed = Integer.parseInt(rawValue.trim());
            return parsed > 0 ? parsed : fallbackValue;
        } catch (NumberFormatException ex) {
            return fallbackValue;
        }
    }

    private String trimToNull(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String trimmed = rawValue.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ChatGifPageResponse findFreshCachedPage(String cacheKey) {
        CachedGifPage cachedEntry = responseCache.get(cacheKey);
        if (cachedEntry == null) {
            return null;
        }
        if (Instant.now().isAfter(cachedEntry.expiresAt())) {
            responseCache.remove(cacheKey, cachedEntry);
            return null;
        }
        return cachedEntry.gifPage();
    }

    private void putCachedPage(String cacheKey, ChatGifPageResponse gifPage) {
        if (responseCache.size() >= MAX_CACHE_ENTRIES) {
            Instant now = Instant.now();
            responseCache.entrySet().removeIf(entry -> now.isAfter(entry.getValue().expiresAt()));
            if (responseCache.size() >= MAX_CACHE_ENTRIES) {
                responseCache.clear();
            }
        }
        long ttlSeconds = Math.max(1L, chatGifProperties.getCacheTtlSeconds());
        responseCache.put(cacheKey, new CachedGifPage(gifPage, Instant.now().plusSeconds(ttlSeconds)));
    }

    private record CachedGifPage(ChatGifPageResponse gifPage, Instant expiresAt) {
    }
}
