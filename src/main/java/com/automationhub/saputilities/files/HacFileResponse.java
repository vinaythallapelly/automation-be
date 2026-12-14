package com.automationhub.saputilities.files;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Builder
public class HacFileResponse {
    private boolean ok;
    private String env;
    private String hacUrl;
    private boolean generate;
    private boolean commit;
    private String output;
    private String script;
    private String error;
    @Builder.Default
    private List<HacFilePayload> files = new ArrayList<>();
}
