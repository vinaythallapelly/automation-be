package com.automationhub.controller;

import com.automationhub.dto.PromotionApprovalReq1Request;
import com.automationhub.dto.PromotionApprovalReq1Response;
import com.automationhub.service.PromotionApprovalReq1Service;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/backoffice/promotion-approval")
@RequiredArgsConstructor
public class PromotionApprovalReq1Controller {

    private final PromotionApprovalReq1Service promotionApprovalReq1Service;
    private final com.automationhub.service.PromotionApprovalReq2Service promotionApprovalReq2Service;
    private final com.automationhub.service.PromotionApprovalReq4Service promotionApprovalReq4Service;
    private final com.automationhub.service.PromotionApprovalReq56Service promotionApprovalReq56Service;
    private final com.automationhub.service.PromotionApprovalReq7Service promotionApprovalReq7Service;
    private final com.automationhub.service.PromotionApprovalReq910Service promotionApprovalReq910Service;
    private final com.automationhub.service.PromotionApprovalReq1112Service promotionApprovalReq1112Service;
    private final com.automationhub.service.PromotionApprovalReq13Service promotionApprovalReq13Service;
    private final com.automationhub.service.PromotionApprovalReq14Service promotionApprovalReq14Service;
    private final com.automationhub.service.PromotionApprovalReq1516Service promotionApprovalReq1516Service;
    private final com.automationhub.service.PromotionApprovalReq17Service promotionApprovalReq17Service;
    private final com.automationhub.service.PromotionApprovalReq1820Service promotionApprovalReq1820Service;

    @PostMapping("/req1")
    public PromotionApprovalReq1Response req1(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq1Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req2")
    public PromotionApprovalReq1Response req2(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq2Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req4")
    public PromotionApprovalReq1Response req4(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq4Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req56")
    public PromotionApprovalReq1Response req56(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq56Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req7")
    public PromotionApprovalReq1Response req7(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq7Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req910")
    public PromotionApprovalReq1Response req910(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq910Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req1112")
    public PromotionApprovalReq1Response req1112(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq1112Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req13")
    public PromotionApprovalReq1Response req13(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq13Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req14")
    public PromotionApprovalReq1Response req14(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq14Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req1516")
    public PromotionApprovalReq1Response req1516(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq1516Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req17")
    public PromotionApprovalReq1Response req17(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq17Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @PostMapping("/req1820")
    public PromotionApprovalReq1Response req1820(@RequestBody(required = false) PromotionApprovalReq1Request request) {
        return promotionApprovalReq1820Service.run(request == null ? new PromotionApprovalReq1Request() : request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", String.valueOf(exception.getMessage())));
    }
}
