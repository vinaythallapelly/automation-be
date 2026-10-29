package com.automationhub.controller;

import com.automationhub.placeorder.PlaceOrderUserStore;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/commerce/place-users")
@RequiredArgsConstructor
public class PlaceOrderUserController {

    private final PlaceOrderUserStore store;

    @GetMapping
    public List<PlaceOrderUserStore.PublicUser> list() {
        return store.list();
    }

    @PostMapping
    public PlaceOrderUserStore.PublicUser add(@RequestBody Map<String, String> body) {
        return store.upsert(text(body, "email"), text(body, "password"), text(body, "accessToken"));
    }

    @PutMapping
    public PlaceOrderUserStore.PublicUser update(@RequestBody Map<String, String> body) {
        return store.upsert(text(body, "email"), text(body, "password"), body.get("accessToken"));
    }

    @DeleteMapping
    public Map<String, String> delete(@RequestParam String email) {
        store.delete(email);
        return Map.of("status", "ok");
    }

    private static String text(Map<String, String> body, String key) {
        String value = body == null ? null : body.get(key);
        return StringUtils.hasText(value) ? value.trim() : "";
    }
}
