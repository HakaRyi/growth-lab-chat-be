package com.go.go.chat.config;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Configurable policies and length bounds for Group Chat profile management ({@code GOP-49 / US-CHAT-V2-11}).
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.group")
public class ChatGroupProperties {

    private boolean allowDefaultGroupProfileEdit = true;

    @Positive
    private int maxNameLength = 120;

    @Positive
    private int maxDescriptionLength = 500;
}
