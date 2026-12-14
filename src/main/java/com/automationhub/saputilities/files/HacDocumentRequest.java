package com.automationhub.saputilities.files;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class HacDocumentRequest {
    private String env;
    private String hacUrl;
    private String hacUsername;
    private String hacPassword;
    private String orderCode = "";
    private List<String> documents = new ArrayList<>();
    private boolean presign = true;
    private boolean headless;
    private String envFolder = "";
}
