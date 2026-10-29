package com.automationhub.controller;

import com.automationhub.rewards.RewardsUserStore;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/commerce/rewards-users")
@RequiredArgsConstructor
public class RewardsUserController {

    private final RewardsUserStore store;

    @GetMapping
    public List<RewardsUserStore.SavedUser> list() {
        return store.list();
    }

    @PostMapping
    public RewardsUserStore.SavedUser save(@RequestBody Map<String, String> body) {
        return store.remember(text(body, "email"), text(body, "ciamUid"), text(body, "cardNumber"));
    }

    @DeleteMapping
    public Map<String, String> delete(@RequestParam String key) {
        store.delete(key);
        return Map.of("status", "ok");
    }

    private static String text(Map<String, String> body, String key) {
        String value = body == null ? null : body.get(key);
        return StringUtils.hasText(value) ? value.trim() : "";
    }
}
