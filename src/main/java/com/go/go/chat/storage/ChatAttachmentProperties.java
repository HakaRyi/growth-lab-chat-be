package com.go.go.chat.storage;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/** Binds configurable attachment size and count limits for Chat Phase 2 without hardcoded defaults. */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.attachment")
public class ChatAttachmentProperties {

    @NotNull
    @Positive
    private Long maxImageBytes;

    @NotNull
    @Positive
    private Long maxDocumentBytes;

    @NotNull
    @Positive
    private Integer maxMessageAttachments;

    @NotNull
    @Positive
    private Integer maxChannelPostAttachments;
}
