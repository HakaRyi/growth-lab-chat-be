package com.go.go.chat.policy;

import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document.OutputSettings;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;

/**
 * Server-side HTML sanitizer and plain-text extractor for Channel Rich Text blog posts
 * ({@code US-CHAT-V2-13}), stripping XSS payloads and enforcing safe external anchor attributes.
 */
@Component
public class ChatChannelPostHtmlSanitizer {

    public static final int MAX_RAW_HTML_LENGTH = 25_000;

    private static final Safelist SAFE_LIST = new Safelist()
            .addTags("b", "strong", "i", "em", "u", "h2", "h3", "ul", "ol", "li", "p", "br", "code", "pre", "a")
            .addAttributes("a", "href")
            .addProtocols("a", "href", "http", "https")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer nofollow")
            .addEnforcedAttribute("a", "target", "_blank");

    private static final OutputSettings OUTPUT_SETTINGS = new OutputSettings().prettyPrint(false);

    public record SanitizedRichText(String cleanHtml, String plainText) {
        public boolean hasContent() {
            return plainText != null && !plainText.isBlank();
        }
    }

    public SanitizedRichText sanitize(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return new SanitizedRichText(null, null);
        }
        if (rawHtml.length() > MAX_RAW_HTML_LENGTH) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED, "Rich text HTML exceeds maximum allowed length");
        }
        String cleanHtml = Jsoup.clean(rawHtml, "", SAFE_LIST, OUTPUT_SETTINGS).trim();
        String plainText = Jsoup.parseBodyFragment(cleanHtml).text().trim();
        if (plainText.isEmpty()) {
            return new SanitizedRichText(null, null);
        }
        return new SanitizedRichText(cleanHtml, plainText);
    }
}
