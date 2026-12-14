package com.automationhub.commerce;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class CommerceTargetResponse {
    private String id;
    private String name;
    private String hostBase;
    private String tokenUrl;
    private String ciamLoginUrl;
    private String preferRedirect;
    private String site;
    private boolean wechatEnabled;
}
