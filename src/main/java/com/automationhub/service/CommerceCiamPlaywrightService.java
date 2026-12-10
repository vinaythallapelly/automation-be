package com.automationhub.service;

import com.automationhub.commerce.CommerceException;
import com.automationhub.config.CommerceProperties;
import com.automationhub.config.UatProperties;
import com.automationhub.dto.CommerceCiamPlaywrightRequest;
import com.automationhub.dto.CommerceRequest;
import com.automationhub.placeorder.PlaceOrderModels;
import com.automationhub.placeorder.PlaceOrderPlaywrightBridge;
import com.automationhub.placeorder.PlaceOrderUserStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.UUID;

/**
 * Place-order style CIAM login: Playwright fills email/password, captures {@code ?code=},
 * then exchanges it for an OCC user session via {@link CommerceOpsService#ciam}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommerceCiamPlaywrightService {

    private final PlaceOrderPlaywrightBridge playwright;
    private final PlaceOrderUserStore userStore;
    private final CommerceOpsService commerceOpsService;
    private final CommerceProperties commerceProperties;
    private final UatProperties uatProperties;

    public Map<String, Object> login(CommerceCiamPlaywrightRequest request) {
        CommerceCiamPlaywrightRequest safe = request == null ? new CommerceCiamPlaywrightRequest() : request;
        String env = StringUtils.hasText(safe.getEnv()) ? safe.getEnv().trim() : "local";
        String email = safe.getEmail() == null ? "" : safe.getEmail().trim();
        if (!StringUtils.hasText(email)) {
            throw new CommerceException("CIAM email is required");
        }
        String password = resolvePassword(email, safe.getPassword());
        if (!StringUtils.hasText(password)) {
            throw new CommerceException("No CIAM password for " + email
                    + ". Add the user under Place Order / Promo Label Tester users first.");
        }

        CommerceProperties.Target target = commerceProperties.require(env);
        String loginUrl = target.getCiamLoginUrl();
        if (!StringUtils.hasText(loginUrl)) {
            throw new CommerceException("No CIAM login URL configured for env " + env);
        }

        String jobId = "ciam-login-" + UUID.randomUUID();
        PlaceOrderPlaywrightBridge.SessionBrowser browser = null;
        PlaceOrderModels.SessionStatus shots = new PlaceOrderModels.SessionStatus();
        shots.setEmail(email);
        shots.setPhase("ciam");
        try {
            browser = playwright.open(jobId, 0, safe.isHeadless(), uatProperties.getPlaywrightSlowMo());
            log.info("Playwright CIAM login env={} email={} headless={}", env, email, safe.isHeadless());
            String code = playwright.loginCiam(browser, loginUrl, email, password, shots);
            CommerceRequest ciam = new CommerceRequest();
            ciam.setEnv(env);
            ciam.setChannel(safe.getChannel());
            ciam.setCode(code);
            Map<String, Object> session = commerceOpsService.ciam(ciam);
            if (Boolean.TRUE.equals(session.get("reauth"))) {
                throw new CommerceException("CIAM reauth required: " + session.get("error"));
            }
            session.putIfAbsent("email", email);
            session.put("loginMode", "playwright-ciam");
            return session;
        } finally {
            playwright.abort(jobId);
        }
    }

    private String resolvePassword(String email, String provided) {
        if (StringUtils.hasText(provided)) {
            return provided.trim();
        }
        return userStore.find(email)
                .map(PlaceOrderUserStore.StoredUser::getPassword)
                .filter(StringUtils::hasText)
                .orElse("");
    }
}
