package com.automationhub.dto.trex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrexSavedApisFile {
    private int version = 1;
    private List<TrexApiOperation> operations = new ArrayList<>();
}
