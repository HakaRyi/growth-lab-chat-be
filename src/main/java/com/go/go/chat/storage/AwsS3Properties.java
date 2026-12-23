package com.go.go.chat.storage;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Binds AWS S3 configuration properties for Chat Phase 2 media attachments. */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.chat.s3")
public class AwsS3Properties {

    private String bucket = "";
    private String region = "ap-southeast-1";
    private String accessKey = "";
    private String secretKey = "";
    private String endpoint = "";
    private long presignPutTtlSeconds = 300L;
    private long presignGetTtlSeconds = 900L;
}
