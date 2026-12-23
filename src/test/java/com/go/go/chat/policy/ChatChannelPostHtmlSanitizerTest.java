package com.go.go.chat.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.go.go.chat.policy.ChatChannelPostHtmlSanitizer.SanitizedRichText;
import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import org.junit.jupiter.api.Test;

class ChatChannelPostHtmlSanitizerTest {

    private final ChatChannelPostHtmlSanitizer sanitizer = new ChatChannelPostHtmlSanitizer();

    @Test
    void sanitize_preservesAllowedBlogFormattingAndEnforcesSafeAnchorAttributes() {
        String rawHtml = "<h2>Release Notes</h2>"
                + "<p>Deployed <strong>v2.1</strong> with <em>underline</em> <u>checks</u>.</p>"
                + "<h3>Highlights</h3>"
                + "<ul><li>Item <b>one</b></li></ul>"
                + "<ol><li><code>mvn test</code></li></ol>"
                + "<pre><code>echo ok</code></pre>"
                + "<p>Docs: <a href=\"https://example.com/guide\" onclick=\"evil()\">Read more</a></p>";

        SanitizedRichText result = sanitizer.sanitize(rawHtml);

        assertThat(result.hasContent()).isTrue();
        assertThat(result.cleanHtml())
                .contains("<h2>Release Notes</h2>")
                .contains("<strong>v2.1</strong>")
                .contains("<em>underline</em>")
                .contains("<u>checks</u>")
                .contains("<h3>Highlights</h3>")
                .contains("<ul><li>Item <b>one</b></li></ul>")
                .contains("<ol><li><code>mvn test</code></li></ol>")
                .contains("<pre><code>echo ok</code></pre>")
                .contains("href=\"https://example.com/guide\"")
                .contains("rel=\"noopener noreferrer nofollow\"")
                .contains("target=\"_blank\"")
                .doesNotContain("onclick");
        assertThat(result.plainText())
                .contains("Release Notes", "Deployed v2.1", "Read more");
    }

    @Test
    void sanitize_stripsXssScriptsEventHandlersStylesAndDangerousSchemes() {
        String malicious = "<p style=\"color:red\">Hi "
                + "<script>alert('xss')</script>"
                + "<iframe src=\"https://evil.test\"></iframe>"
                + "<img src=x onerror=alert(1)>"
                + "<a href=\"javascript:alert(2)\">bad-js</a> "
                + "<a href=\"data:text/html,<script>alert(3)</script>\">bad-data</a>"
                + "</p>";

        SanitizedRichText result = sanitizer.sanitize(malicious);

        assertThat(result.hasContent()).isTrue();
        assertThat(result.cleanHtml())
                .doesNotContain("<script", "<iframe", "<img", "onerror", "style=", "javascript:", "data:", "href=")
                .contains("Hi", "bad-js", "bad-data");
        assertThat(result.plainText()).isEqualTo("Hi bad-js bad-data");
    }

    @Test
    void sanitize_treatsEmptyMarkupAndPureXssPayloadAsEmpty() {
        assertThat(sanitizer.sanitize(null).hasContent()).isFalse();
        assertThat(sanitizer.sanitize("   ").hasContent()).isFalse();
        assertThat(sanitizer.sanitize("<p><br></p>").hasContent()).isFalse();
        assertThat(sanitizer.sanitize("<script>alert(1)</script><img src=x onerror=alert(2)>").hasContent())
                .isFalse();
    }

    @Test
    void sanitize_rejectsOverlongRawHtml() {
        String tooLarge = "<p>" + "a".repeat(ChatChannelPostHtmlSanitizer.MAX_RAW_HTML_LENGTH) + "</p>";

        assertThatThrownBy(() -> sanitizer.sanitize(tooLarge))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
