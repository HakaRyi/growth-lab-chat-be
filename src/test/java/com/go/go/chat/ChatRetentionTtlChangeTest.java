package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.migration._0008__ConfigureRetentionTtlChange;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.mock.env.MockEnvironment;

class ChatRetentionTtlChangeTest {

    @Test
    void apply_skipsWhenTtlRetentionDisabledByDefault() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        MockEnvironment env = new MockEnvironment();

        new _0008__ConfigureRetentionTtlChange().apply(mongoTemplate, env);

        verify(mongoTemplate, never()).indexOps(any(String.class));
        verify(mongoTemplate, never()).executeCommand(any(Document.class));
    }

    @Test
    void apply_createsTtlIndexesWhenEnabled() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        IndexOperations msgOps = mock(IndexOperations.class);
        IndexOperations postOps = mock(IndexOperations.class);
        when(mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)).thenReturn(true);
        when(mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)).thenReturn(true);
        when(mongoTemplate.indexOps(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)).thenReturn(msgOps);
        when(mongoTemplate.indexOps(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)).thenReturn(postOps);
        when(msgOps.getIndexInfo()).thenReturn(List.of());
        when(postOps.getIndexInfo()).thenReturn(List.of());

        MockEnvironment env = new MockEnvironment()
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_TTL_ENABLED, "true")
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_RETENTION_DAYS, "180");

        new _0008__ConfigureRetentionTtlChange().apply(mongoTemplate, env);

        ArgumentCaptor<Index> msgIndexCaptor = ArgumentCaptor.forClass(Index.class);
        ArgumentCaptor<Index> postIndexCaptor = ArgumentCaptor.forClass(Index.class);
        verify(msgOps).createIndex(msgIndexCaptor.capture());
        verify(postOps).createIndex(postIndexCaptor.capture());

        assertThat(msgIndexCaptor.getValue().getIndexOptions().getString("name"))
                .isEqualTo(_0008__ConfigureRetentionTtlChange.IDX_MESSAGES_RETENTION_TTL);
        assertThat(msgIndexCaptor.getValue().getIndexOptions().getLong("expireAfterSeconds"))
                .isEqualTo(180L * 86_400L);
        assertThat(postIndexCaptor.getValue().getIndexOptions().getString("name"))
                .isEqualTo(_0008__ConfigureRetentionTtlChange.IDX_CHANNEL_POSTS_RETENTION_TTL);
        assertThat(postIndexCaptor.getValue().getIndexOptions().getLong("expireAfterSeconds"))
                .isEqualTo(180L * 86_400L);
    }

    @Test
    void apply_updatesExistingTtlIndexViaCollModWhenDaysChangeAndSkipsWhenUnchanged() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        IndexOperations msgOps = mock(IndexOperations.class);
        IndexOperations postOps = mock(IndexOperations.class);
        when(mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)).thenReturn(true);
        when(mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)).thenReturn(true);
        when(mongoTemplate.indexOps(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)).thenReturn(msgOps);
        when(mongoTemplate.indexOps(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)).thenReturn(postOps);

        IndexInfo outdatedMsgIndex = mock(IndexInfo.class);
        when(outdatedMsgIndex.getName()).thenReturn(_0008__ConfigureRetentionTtlChange.IDX_MESSAGES_RETENTION_TTL);
        when(outdatedMsgIndex.getExpireAfter()).thenReturn(Optional.of(Duration.ofDays(365)));

        IndexInfo matchingPostIndex = mock(IndexInfo.class);
        when(matchingPostIndex.getName())
                .thenReturn(_0008__ConfigureRetentionTtlChange.IDX_CHANNEL_POSTS_RETENTION_TTL);
        when(matchingPostIndex.getExpireAfter()).thenReturn(Optional.of(Duration.ofDays(90)));
        when(msgOps.getIndexInfo()).thenReturn(List.of(outdatedMsgIndex));
        when(postOps.getIndexInfo()).thenReturn(List.of(matchingPostIndex));

        MockEnvironment env = new MockEnvironment()
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_TTL_ENABLED, "true")
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_RETENTION_DAYS, "90");

        new _0008__ConfigureRetentionTtlChange().apply(mongoTemplate, env);

        verify(msgOps, never()).createIndex(any());
        verify(postOps, never()).createIndex(any());

        ArgumentCaptor<Document> commandCaptor = ArgumentCaptor.forClass(Document.class);
        verify(mongoTemplate).executeCommand(commandCaptor.capture());
        Document cmd = commandCaptor.getValue();
        assertThat(cmd.getString("collMod")).isEqualTo(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES);
        Document indexDoc = cmd.get("index", Document.class);
        assertThat(indexDoc.getString("name"))
                .isEqualTo(_0008__ConfigureRetentionTtlChange.IDX_MESSAGES_RETENTION_TTL);
        assertThat(indexDoc.getLong("expireAfterSeconds")).isEqualTo(90L * 86_400L);
    }

    @Test
    void apply_rejectsInvalidRetentionDays() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        MockEnvironment zeroDays = new MockEnvironment()
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_TTL_ENABLED, "true")
                .withProperty(_0008__ConfigureRetentionTtlChange.PROP_RETENTION_DAYS, "0");

        assertThatThrownBy(() -> new _0008__ConfigureRetentionTtlChange().apply(mongoTemplate, zeroDays))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
