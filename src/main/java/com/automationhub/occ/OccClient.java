package com.automationhub.occ;

import com.automationhub.config.UatProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OccClient {

    private final RestClient occRestClient;
    private final UatProperties uatProperties;
    private final ObjectMapper objectMapper;

    public String token() {
        UatProperties.Occ occ = uatProperties.getOcc();
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", occ.getClientId());
        form.add("client_secret", occ.getClientSecret());
        String body = occRestClient.post()
                .uri(occ.getTokenUrl())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class);
        JsonNode node = read(body);
        if (node == null || !node.has("access_token")) {
            throw new RuntimeException("OCC token response did not include access_token: " + body);
        }
        return node.get("access_token").asText();
    }

    public JsonNode createCart(String token, String userId) {
        return post(token, users(userId) + "/carts?fields=" + fields(), Map.of());
    }

    public JsonNode addEntry(String token, String userId, String cartId, String productCode, long qty) {
        Map<String, Object> body = new HashMap<>();
        body.put("product", Map.of("code", productCode));
        body.put("quantity", qty);
        return post(token, users(userId) + "/carts/" + cartId + "/entries?fields=" + fields(), body);
    }

    public JsonNode patchQty(String token, String userId, String cartId, int entryNumber, long qty) {
        return patch(token, users(userId) + "/carts/" + cartId + "/entries/" + entryNumber + "?fields=" + fields(),
                Map.of("quantity", qty));
    }

    public JsonNode removeEntry(String token, String userId, String cartId, int entryNumber) {
        occRestClient.delete()
                .uri(base() + users(userId) + "/carts/" + cartId + "/entries?entriesNumbers=" + entryNumber + "&fields=" + fields() + "&lang=en")
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .toBodilessEntity();
        return getCart(token, userId, cartId);
    }

    public JsonNode getCart(String token, String userId, String cartId) {
        return get(token, users(userId) + "/carts/" + cartId + "?fields=" + fields());
    }

    public JsonNode applyVoucher(String token, String userId, String cartId, String voucherId) {
        return post(token, users(userId) + "/carts/" + cartId + "/vouchers?voucherId=" + voucherId, Map.of());
    }

    public JsonNode applyCr(String token, String userId, String cartId, double amount) {
        String path = uatProperties.getOcc().getApplyCrPath()
                .replace("{userId}", userId)
                .replace("{cartId}", cartId);
        return post(token, path + "?fields=" + fields(), Map.of("amount", amount));
    }

    public JsonNode getOrder(String token, String userId, String orderCode) {
        return get(token, users(userId) + "/orders/" + orderCode + "?fields=" + fields());
    }

    public JsonNode cancelOrder(String token, String userId, String orderCode) {
        String path = uatProperties.getOcc().getCancelOrderPath()
                .replace("{userId}", userId)
                .replace("{orderCode}", orderCode);
        return post(token, path, Map.of());
    }

    public JsonNode searchProducts(String token, String query) {
        String path = "/" + uatProperties.getOcc().getSite()
                + "/products/search?query=" + query
                + "&fields=" + fields();
        return get(token, path);
    }

    public JsonNode get(String token, String path) {
        String body = occRestClient.get()
                .uri(base() + path)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(String.class);
        return read(body);
    }

    public JsonNode post(String token, String path, Object body) {
        String response = occRestClient.post()
                .uri(base() + path)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body == null ? Map.of() : body)
                .retrieve()
                .body(String.class);
        return read(response);
    }

    public JsonNode patch(String token, String path, Object body) {
        String response = occRestClient.patch()
                .uri(base() + path)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body == null ? Map.of() : body)
                .retrieve()
                .body(String.class);
        return read(response);
    }

    public String cartId(JsonNode cart) {
        return cartId(cart, "anonymous");
    }

    public String cartId(JsonNode cart, String userId) {
        if (cart == null) {
            return null;
        }
        String code = cart.hasNonNull("code") ? cart.get("code").asText(null) : null;
        String guid = cart.hasNonNull("guid") ? cart.get("guid").asText(null) : null;
        boolean anonymous = userId == null || userId.isBlank() || "anonymous".equalsIgnoreCase(userId);
        if (anonymous) {
            return guid != null && !guid.isBlank() ? guid : code;
        }
        return code != null && !code.isBlank() ? code : null;
    }

    public double money(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return 0d;
        }
        JsonNode value = node.get(field);
        if (value.isNumber()) {
            return value.asDouble();
        }
        if (value.has("value")) {
            return value.get("value").asDouble();
        }
        if (value.has("formattedValue")) {
            String formatted = value.get("formattedValue").asText().replaceAll("[^0-9.\\-]", "");
            if (StringUtils.hasText(formatted)) {
                return Double.parseDouble(formatted);
            }
        }
        return 0d;
    }

    public String pretty(JsonNode node) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (Exception ex) {
            return String.valueOf(node);
        }
    }

    private String users(String userId) {
        return "/" + uatProperties.getOcc().getSite() + "/users/" + (StringUtils.hasText(userId) ? userId : "anonymous");
    }

    private String base() {
        String url = uatProperties.getOcc().getBaseUrl();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String fields() {
        return uatProperties.getOcc().getFields();
    }

    private JsonNode read(String body) {
        if (!StringUtils.hasText(body)) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {
            throw new RuntimeException("Unable to parse OCC JSON: " + body, ex);
        }
    }
}
