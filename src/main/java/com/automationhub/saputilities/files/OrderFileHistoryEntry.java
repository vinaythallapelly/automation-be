package com.automationhub.saputilities.files;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class OrderFileHistoryEntry {
    private String id;
    private String runId;
    private String orderCode;
    private String env;
    private String kind;
    private String bucket;
    private String s3Bucket;
    private String s3Folder;
    private String s3Key;
    private String s3Endpoint;
    private String name;
    private String s3;
    private boolean truncated;
    private boolean existsOnS3;
    private boolean generate;
    private String createdAt;
    private int bytes;
    private String content;

    public HacFilePayload toPayload() {
        return HacFilePayload.builder()
                .kind(kind)
                .name(name)
                .s3(s3)
                .s3Bucket(s3Bucket)
                .s3Folder(s3Folder)
                .s3Key(s3Key)
                .s3Endpoint(s3Endpoint)
                .truncated(truncated)
                .existsOnS3(existsOnS3)
                .bytes(bytes)
                .content(content)
                .build();
    }
}
