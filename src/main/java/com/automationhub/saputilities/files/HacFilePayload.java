package com.automationhub.saputilities.files;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class HacFilePayload {
    private String kind;
    private String name;
    private String s3;
    /** Live Hybris S3 bucket for this env/run. Not the history kind group. */
    private String s3Bucket;
    private String s3Folder;
    private String s3Key;
    private String s3Endpoint;
    private boolean truncated;
    private boolean existsOnS3;
    private String content;
    private int bytes;
}
