package com.go.go.chat.storage;

import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** AWS SDK v2 S3 implementation for presigned Chat media uploads, downloads, and object checks. */
@Slf4j
@Component
@ConditionalOnExpression("!'${app.chat.s3.bucket:}'.isBlank()")
public class S3ChatMediaStorage implements ChatMediaStorage {

    private final AwsS3Properties awsS3Properties;
    private final S3Client s3Client;
    private final S3Presigner s3Presigner;

    public S3ChatMediaStorage(AwsS3Properties awsS3Properties) {
        this.awsS3Properties = awsS3Properties;
        Region awsRegion = Region.of(
                awsS3Properties.getRegion() != null && !awsS3Properties.getRegion().isBlank()
                        ? awsS3Properties.getRegion().trim()
                        : "ap-southeast-1");
        AwsCredentialsProvider credentialsProvider = resolveCredentialsProvider(awsS3Properties);
        String configuredEndpoint = awsS3Properties.getEndpoint() != null
                ? awsS3Properties.getEndpoint().trim()
                : "";

        S3ClientBuilder clientBuilder = S3Client.builder()
                .region(awsRegion)
                .credentialsProvider(credentialsProvider);
        S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                .region(awsRegion)
                .credentialsProvider(credentialsProvider);

        if (!configuredEndpoint.isBlank()) {
            URI endpointUri = URI.create(configuredEndpoint);
            S3Configuration pathStyleConfig = S3Configuration.builder()
                    .pathStyleAccessEnabled(true)
                    .build();
            clientBuilder.endpointOverride(endpointUri).serviceConfiguration(pathStyleConfig);
            presignerBuilder.endpointOverride(endpointUri).serviceConfiguration(pathStyleConfig);
        }

        this.s3Client = clientBuilder.build();
        this.s3Presigner = presignerBuilder.build();
    }

    @Override
    public PresignedUploadResult createPresignedPutUrl(String storageKey, String contentType, long contentLength) {
        Duration signatureDuration = Duration.ofSeconds(Math.max(30L, awsS3Properties.getPresignPutTtlSeconds()));
        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(awsS3Properties.getBucket())
                .key(storageKey)
                .contentType(contentType)
                .contentLength(contentLength)
                .build();
        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(signatureDuration)
                .putObjectRequest(putObjectRequest)
                .build();
        PresignedPutObjectRequest presignedPut = s3Presigner.presignPutObject(presignRequest);
        return new PresignedUploadResult(presignedPut.url().toString(), Instant.now().plus(signatureDuration));
    }

    @Override
    public PresignedDownloadResult createPresignedGetUrl(
            String storageKey, String originalFilename, String contentType, boolean inline) {
        Duration signatureDuration = Duration.ofSeconds(Math.max(30L, awsS3Properties.getPresignGetTtlSeconds()));
        String dispositionType = inline ? "inline" : "attachment";
        String safeHeaderFilename = sanitizeContentDispositionFilename(originalFilename);
        String contentDisposition = dispositionType + "; filename=\"" + safeHeaderFilename + "\"";

        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(awsS3Properties.getBucket())
                .key(storageKey)
                .responseContentType(contentType)
                .responseContentDisposition(contentDisposition)
                .build();
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(signatureDuration)
                .getObjectRequest(getObjectRequest)
                .build();
        PresignedGetObjectRequest presignedGet = s3Presigner.presignGetObject(presignRequest);
        return new PresignedDownloadResult(presignedGet.url().toString(), Instant.now().plus(signatureDuration));
    }

    @Override
    public Optional<StoredObjectMetadata> headObject(String storageKey) {
        try {
            HeadObjectResponse headResponse = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(awsS3Properties.getBucket())
                    .key(storageKey)
                    .build());
            long objectLength = headResponse.contentLength() != null ? headResponse.contentLength() : 0L;
            return Optional.of(new StoredObjectMetadata(objectLength, headResponse.contentType()));
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return Optional.empty();
            }
            throw ex;
        }
    }

    @Override
    public Optional<byte[]> readObjectHeaderBytes(String storageKey, int maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive, got: " + maxBytes);
        }
        try {
            ResponseBytes<GetObjectResponse> headerResponse = s3Client.getObjectAsBytes(GetObjectRequest.builder()
                    .bucket(awsS3Properties.getBucket())
                    .key(storageKey)
                    .range("bytes=0-" + (maxBytes - 1))
                    .build());
            return Optional.of(headerResponse.asByteArray());
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return Optional.empty();
            }
            if (ex.statusCode() == 416) {
                return Optional.of(new byte[0]);
            }
            throw ex;
        }
    }

    @Override
    public void deleteObject(String storageKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(awsS3Properties.getBucket())
                    .key(storageKey)
                    .build());
        } catch (S3Exception ex) {
            if (ex.statusCode() != 404) {
                log.warn("Failed to delete S3 object for storageKey={}: status={}", storageKey, ex.statusCode());
            }
        }
    }

    @PreDestroy
    public void closeClients() {
        s3Presigner.close();
        s3Client.close();
    }

    private static AwsCredentialsProvider resolveCredentialsProvider(AwsS3Properties properties) {
        String accessKey = properties.getAccessKey() != null ? properties.getAccessKey().trim() : "";
        String secretKey = properties.getSecretKey() != null ? properties.getSecretKey().trim() : "";
        if (!accessKey.isEmpty() && !secretKey.isEmpty()) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        }
        return DefaultCredentialsProvider.create();
    }

    private static String sanitizeContentDispositionFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) {
            return "attachment";
        }
        String sanitized = rawFilename.replaceAll("[\\r\\n\"\\\\/]+", "_").trim();
        return sanitized.isEmpty() ? "attachment" : sanitized;
    }
}
