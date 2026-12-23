package com.go.go.common.messaging;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class SensitivePayloadGuardUnitTest {

    private SensitivePayloadGuard sensitivePayloadGuard;

    @BeforeEach
    void setUp() {
        sensitivePayloadGuard = new SensitivePayloadGuard(JsonMapper.builder().findAndAddModules().build());
    }

    @Test
    void allowsCleanBusinessPayload() {
        Map<String, Object> safePayload = Map.of(
                "roomId", "room-123",
                "senderId", "user-456",
                "contentPreview", "Hello team",
                "attachmentIds", List.of("att-1", "att-2")
        );

        assertThatCode(() -> sensitivePayloadGuard.assertSafe("chat.message.created", safePayload))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsForbiddenSensitiveFieldNamesWithoutLeakingSecretValue() {
        String secretValue = "super-secret-value-12345";
        Map<String, Object> nestedPayload = Map.of(
                "roomId", "room-123",
                "metadata", Map.of("accessToken", secretValue)
        );

        assertThatThrownBy(() -> sensitivePayloadGuard.assertSafe("chat.message.created", nestedPayload))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageContaining("payload.metadata.accessToken")
                .hasMessageNotContaining(secretValue);

        Map<String, Object> passwordPayload = Map.of("user_password", "hunter2");
        assertThatThrownBy(() -> sensitivePayloadGuard.assertSafe("chat.user.joined", Map.of("password", "hunter2")))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageNotContaining("hunter2");
    }

    @Test
    void rejectsJwtCompactTokenValuesEvenUnderInnocentFieldName() {
        String fakeJwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U";
        Map<String, Object> disguisedPayload = Map.of(
                "items", List.of(Map.of("note", fakeJwt))
        );

        assertThatThrownBy(() -> sensitivePayloadGuard.assertSafe("chat.message.created", disguisedPayload))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageContaining("payload.items[0].note")
                .hasMessageNotContaining(fakeJwt);
    }

    @Test
    void rejectsBearerAuthorizationStrings() {
        Map<String, Object> bearerPayload = Map.of("headerCopy", "Bearer abc123xyz");

        assertThatThrownBy(() -> sensitivePayloadGuard.assertSafe("chat.message.created", bearerPayload))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageContaining("payload.headerCopy")
                .hasMessageNotContaining("abc123xyz");
    }
}
