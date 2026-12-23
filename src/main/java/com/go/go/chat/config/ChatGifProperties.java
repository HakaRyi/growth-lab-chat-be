package com.go.go.chat.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for the GIPHY GIF picker integration in Chat. */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.gif")
public class ChatGifProperties {

    /** Optional GIPHY API key; blank value disables GIF search gracefully without failing startup. */
    private String apiKey = "";

    @NotBlank
    private String baseUrl = "https://api.giphy.com/v1/gifs";

    @NotBlank
    private String rating = "pg";

    @Positive
    private int defaultLimit = 24;

    @Positive
    private int maxLimit = 50;

    @Positive
    private long cacheTtlSeconds = 120;

    @Positive
    private int connectTimeoutMs = 5000;

    @Positive
    private int readTimeoutMs = 10000;
}
