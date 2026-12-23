package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.go.go.chat.entities.DirectKey;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DirectKeyTest {

    @Test
    void of_createsCanonicalDmKeyRegardlessOfArgumentOrder_andIdentifiesSelfChat() {
        UUID first = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID second = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID outsider = UUID.fromString("33333333-3333-3333-3333-333333333333");

        DirectKey forward = DirectKey.of(first, second);
        DirectKey reverse = DirectKey.of(second, first);

        assertThat(forward).isEqualTo(reverse);
        assertThat(forward.value()).isEqualTo(first + ":" + second);
        assertThat(forward.isSelfChat()).isFalse();
        assertThat(forward.peerOf(first)).contains(second);
        assertThat(forward.peerOf(second)).contains(first);
        assertThat(forward.peerOf(outsider)).isEmpty();
        assertThat(forward.peerOf(null)).isEmpty();

        DirectKey selfKey = DirectKey.of(first, first);
        assertThat(selfKey.value()).isEqualTo("self:" + first);
        assertThat(selfKey.isSelfChat()).isTrue();
        assertThat(selfKey.peerOf(first)).isEmpty();

        assertThatThrownBy(() -> DirectKey.of(null, second))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DirectKey.of(first, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parse_validatesFormatAndRejectsMalformedValues() {
        UUID first = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID second = UUID.fromString("22222222-2222-2222-2222-222222222222");

        assertThat(DirectKey.parse("self:" + first))
                .isPresent()
                .get()
                .satisfies(key -> {
                    assertThat(key.isSelfChat()).isTrue();
                    assertThat(key.peerOf(first)).isEmpty();
                });

        assertThat(DirectKey.parse(first + ":" + second))
                .isPresent()
                .get()
                .satisfies(key -> {
                    assertThat(key.isSelfChat()).isFalse();
                    assertThat(key.peerOf(first)).contains(second);
                });

        assertThat(DirectKey.parse(null)).isEmpty();
        assertThat(DirectKey.parse("   ")).isEmpty();
        assertThat(DirectKey.parse("self:not-a-uuid")).isEmpty();
        assertThat(DirectKey.parse(first + ":" + first)).isEmpty();
        assertThat(DirectKey.parse(first + ":" + second + ":extra")).isEmpty();
        assertThat(DirectKey.parse("invalid")).isEmpty();
    }
}
