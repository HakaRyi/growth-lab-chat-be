package com.go.go.auth.entities;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.Column;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PersonalAccessTokenEntityTest {

    @Test
    void activeStateReflectsRevocationAndExpiration() {
        Instant checkTime = Instant.parse("2026-12-23T09:00:00Z");

        PersonalAccessTokenEntity tokenWithoutExpiry = PersonalAccessTokenEntity.builder()
                .createdAt(checkTime.minusSeconds(60))
                .build();
        assertThat(tokenWithoutExpiry.isRevoked()).isFalse();
        assertThat(tokenWithoutExpiry.isExpiredAt(checkTime)).isFalse();
        assertThat(tokenWithoutExpiry.isActiveAt(checkTime)).isTrue();

        PersonalAccessTokenEntity tokenBeforeExpiry = PersonalAccessTokenEntity.builder()
                .createdAt(checkTime.minusSeconds(60))
                .expiresAt(checkTime.plusSeconds(1))
                .build();
        assertThat(tokenBeforeExpiry.isExpiredAt(checkTime)).isFalse();
        assertThat(tokenBeforeExpiry.isActiveAt(checkTime)).isTrue();

        PersonalAccessTokenEntity tokenAtExactExpiry = PersonalAccessTokenEntity.builder()
                .createdAt(checkTime.minusSeconds(60))
                .expiresAt(checkTime)
                .build();
        assertThat(tokenAtExactExpiry.isExpiredAt(checkTime)).isTrue();
        assertThat(tokenAtExactExpiry.isActiveAt(checkTime)).isFalse();

        PersonalAccessTokenEntity expiredToken = PersonalAccessTokenEntity.builder()
                .createdAt(checkTime.minusSeconds(120))
                .expiresAt(checkTime.minusSeconds(1))
                .build();
        assertThat(expiredToken.isExpiredAt(checkTime)).isTrue();
        assertThat(expiredToken.isActiveAt(checkTime)).isFalse();

        PersonalAccessTokenEntity revokedToken = PersonalAccessTokenEntity.builder()
                .createdAt(checkTime.minusSeconds(60))
                .revokedAt(checkTime.minusSeconds(10))
                .build();
        assertThat(revokedToken.isRevoked()).isTrue();
        assertThat(revokedToken.isActiveAt(checkTime)).isFalse();
    }

    @Test
    void entityMappingUsesLazyAccountUniqueHashAndNeverStoresPlainToken() throws NoSuchFieldException {
        Field accountField = PersonalAccessTokenEntity.class.getDeclaredField("account");
        ManyToOne accountRelation = accountField.getAnnotation(ManyToOne.class);
        assertThat(accountRelation).isNotNull();
        assertThat(accountRelation.fetch()).isEqualTo(FetchType.LAZY);
        assertThat(accountRelation.optional()).isFalse();

        Field tokenHashField = PersonalAccessTokenEntity.class.getDeclaredField("tokenHash");
        Column tokenHashColumn = tokenHashField.getAnnotation(Column.class);
        assertThat(tokenHashColumn).isNotNull();
        assertThat(tokenHashColumn.unique()).isTrue();
        assertThat(tokenHashColumn.nullable()).isFalse();
        assertThat(tokenHashColumn.length()).isEqualTo(64);

        List<String> declaredFieldNames = Arrays.stream(PersonalAccessTokenEntity.class.getDeclaredFields())
                .map(Field::getName)
                .toList();
        assertThat(declaredFieldNames)
                .doesNotContain("plainToken", "rawToken", "token");
    }
}
