package com.go.go.chat.storage;

import java.time.Instant;
import java.util.Optional;

/** Abstraction over object storage operations for Chat attachments. */
public interface ChatMediaStorage {

    record PresignedUploadResult(String uploadUrl, Instant expiresAt) {}

    record PresignedDownloadResult(String downloadUrl, Instant expiresAt) {}

    record StoredObjectMetadata(long contentLength, String contentType) {}

    PresignedUploadResult createPresignedPutUrl(String storageKey, String contentType, long contentLength);

    PresignedDownloadResult createPresignedGetUrl(
            String storageKey, String originalFilename, String contentType, boolean inline);

    Optional<StoredObjectMetadata> headObject(String storageKey);

    Optional<byte[]> readObjectHeaderBytes(String storageKey, int maxBytes);

    void deleteObject(String storageKey);
}
