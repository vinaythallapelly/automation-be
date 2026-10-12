package com.automationhub.dto;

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
    private boolean truncated;
    private boolean existsOnS3;
    private String content;
    private int bytes;
}
