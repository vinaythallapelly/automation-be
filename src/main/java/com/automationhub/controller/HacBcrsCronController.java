package com.automationhub.controller;

import com.automationhub.dto.HacBcrsCronRequest;
import com.automationhub.dto.HacBcrsCronResponse;
import com.automationhub.service.HacBcrsCronService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/hac/bcrs-cron")
@RequiredArgsConstructor
public class HacBcrsCronController {

    private final HacBcrsCronService hacBcrsCronService;

    @GetMapping("/default-impex")
    public Map<String, String> defaultImpex() {
        return Map.of(
                "impex", hacBcrsCronService.defaultImpex(),
                "cronExpression", HacBcrsCronService.DEFAULT_CRON,
                "cronJobCode", "hubBcrsFieldsCronJob"
        );
    }

    @PostMapping("/preview")
    public HacBcrsCronResponse preview(@RequestBody(required = false) HacBcrsCronRequest request) {
        return hacBcrsCronService.preview(request == null ? new HacBcrsCronRequest() : request);
    }

    @PostMapping("/run")
    public HacBcrsCronResponse run(@RequestBody(required = false) HacBcrsCronRequest request) {
        return hacBcrsCronService.run(request == null ? new HacBcrsCronRequest() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
