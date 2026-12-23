package com.go.go.common.messaging;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Prevents JWTs, access/refresh tokens, passwords, and secrets from being published in event payloads (AC-12).
 */
@Component
@RequiredArgsConstructor
public class SensitivePayloadGuard {

    private static final Set<String> FORBIDDEN_NORMALIZED_FIELD_NAMES = Set.of(
            "password",
            "passwd",
            "secret",
            "clientsecret",
            "jwt",
            "token",
            "accesstoken",
            "refreshtoken",
            "idtoken",
            "apikey",
            "privatekey",
            "authorization",
            "credential",
            "credentials",
            "bearer"
    );

    private static final Pattern JWT_COMPACT_PATTERN = Pattern.compile(
            "(?s).*eyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}.*");
    private static final Pattern BEARER_TOKEN_PATTERN = Pattern.compile("(?i)^bearer\\s+\\S+.*");

    private final ObjectMapper objectMapper;

    public void assertSafe(String eventType, Object payload) {
        if (payload == null) {
            return;
        }
        JsonNode payloadTree;
        try {
            payloadTree = payload instanceof JsonNode existingTree
                    ? existingTree
                    : objectMapper.valueToTree(payload);
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new SensitivePayloadException(
                    "Unable to inspect payload for eventType=" + eventType + ": " + ex.getMessage());
        }
        inspectNode(eventType, "payload", payloadTree);
    }

    private void inspectNode(String eventType, String fieldPath, JsonNode currentNode) {
        if (currentNode == null || currentNode.isNull()) {
            return;
        }
        if (currentNode.isObject()) {
            for (Map.Entry<String, JsonNode> propertyEntry : currentNode.properties()) {
                String propertyName = propertyEntry.getKey();
                String childPath = fieldPath + "." + propertyName;
                if (isForbiddenFieldName(propertyName)) {
                    throw new SensitivePayloadException(
                            "Forbidden sensitive field '" + childPath + "' in eventType=" + eventType);
                }
                inspectNode(eventType, childPath, propertyEntry.getValue());
            }
            return;
        }
        if (currentNode.isArray()) {
            int itemIndex = 0;
            for (JsonNode elementNode : currentNode) {
                inspectNode(eventType, fieldPath + "[" + itemIndex + "]", elementNode);
                itemIndex++;
            }
            return;
        }
        if (currentNode.isString()) {
            String textValue = currentNode.asString("");
            if (isForbiddenTokenValue(textValue)) {
                throw new SensitivePayloadException(
                        "Forbidden token-like value detected at '" + fieldPath + "' in eventType=" + eventType);
            }
        }
    }

    private boolean isForbiddenFieldName(String rawFieldName) {
        if (rawFieldName == null || rawFieldName.isBlank()) {
            return false;
        }
        String normalizedFieldName = rawFieldName
                .toLowerCase(Locale.ROOT)
                .replace("_", "")
                .replace("-", "");
        return FORBIDDEN_NORMALIZED_FIELD_NAMES.contains(normalizedFieldName);
    }

    private boolean isForbiddenTokenValue(String textValue) {
        if (textValue == null || textValue.isBlank()) {
            return false;
        }
        String trimmedValue = textValue.trim();
        return JWT_COMPACT_PATTERN.matcher(trimmedValue).matches()
                || BEARER_TOKEN_PATTERN.matcher(trimmedValue).matches();
    }
}
