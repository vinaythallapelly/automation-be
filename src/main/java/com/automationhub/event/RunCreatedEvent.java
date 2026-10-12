package com.automationhub.event;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class RunCreatedEvent {

    private Long runDbId;
}