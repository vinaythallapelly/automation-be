package com.automationhub;

import com.automationhub.commerce.rewards.atlas.AtlasProperties;
import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableAsync
@EnableConfigurationProperties({UatProperties.class, CommerceProperties.class, AtlasProperties.class})
public class AutomationBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(
                AutomationBackendApplication.class,
                args
        );
    }
}
