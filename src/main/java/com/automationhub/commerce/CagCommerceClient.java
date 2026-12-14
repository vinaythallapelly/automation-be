package com.automationhub.commerce;

import com.automationhub.orderoperations.batch.OccTraffic;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CagCommerceClient {

    private final RestClient occRestClient;
    private final ObjectMapper objectMapper;
    private final CommerceProperties commerceProperties;

    public String appToken(CommerceProperties.Target target) {
        String clientId = target.getClientId();
        String secret = target.getClientSecret();
        if (!StringUtils.hasText(clientId) || !StringUtils.hasText(secret)) {
            throw new CommerceException("OCC client_id/client_secret is missing for " + target.getTokenUrl());
        }
        boolean wechat = OccChannel.wechatClientId(clientId);
        CommerceException last = null;
        for (String secretTry : secretsToTry(secret, wechat)) {
            LinkedMultiValueMap<String, String> form = tokenForm(clientId, secretTry);
            for (String url : oauthTokenUrls(target, wechat)) {
                if (wechat) {
                    try {
                        return readAccessToken(postQueryCredentials(url, clientId, secretTry));
                    } catch (CommerceException ex) {
                        if (!tokenRejected(ex)) {
                            throw ex;
                        }
                        last = ex;
                        log.warn("OCC query token rejected for client {} at {}: {}", clientId, url, shortError(ex));
                    }
                }
                try {
                    return readAccessToken(postForm(url, form));
                } catch (CommerceException ex) {
                    if (!tokenRejected(ex)) {
                        throw ex;
                    }
                    last = ex;
                    log.warn("OCC form token rejected for client {} at {} (secret length {}): {}",
                            clientId, url, secretTry.length(), shortError(ex));
                }
                if (wechat) {
                    continue;
                }
                try {
                    return readAccessToken(postForm(tokenQueryUrl(url, clientId, secretTry), grantOnly(form)));
                } catch (CommerceException ex) {
                    if (!tokenRejected(ex)) {
                        throw ex;
                    }
                    last = ex;
                    log.warn("OCC query token rejected for client {} at {}: {}", clientId, url, shortError(ex));
                }
                try {
                    return readAccessToken(postFormBasicClient(url, clientId, secretTry, grantOnly(form)));
                } catch (CommerceException ex) {
                    if (!tokenRejected(ex)) {
                        throw ex;
                    }
                    last = ex;
                    log.warn("OCC basic token rejected for client {} at {}: {}", clientId, url, shortError(ex));
                }
            }
        }
        throw new CommerceException("OCC client " + clientId + " rejected (secret length "
                + secret.length() + "): " + (last == null ? "401" : shortError(last)));
    }

    private static LinkedMultiValueMap<String, String> grantOnly(LinkedMultiValueMap<String, String> form) {
        LinkedMultiValueMap<String, String> grantOnly = new LinkedMultiValueMap<>();
        grantOnly.add("grant_type", "client_credentials");
        return grantOnly;
    }

    public static String bearer(String token) {
        if (!StringUtils.hasText(token)) {
            return "";
        }
        String trimmed = token.trim();
        while (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            trimmed = trimmed.substring(7).trim();
        }
        return trimmed;
    }

    /** Hybris OCC access tokens are compact JWS (three segments). CIAM/opaque values are not. */
    public static boolean looksLikeJwt(String token) {
        String raw = bearer(token);
        if (!StringUtils.hasText(raw) || raw.length() < 20) {
            return false;
        }
        int dots = 0;
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) == '.') {
                dots++;
            }
        }
        return dots == 2 && !raw.startsWith(".") && !raw.endsWith(".") && !raw.contains("..");
    }

    public JsonNode ciamToken(CommerceProperties.Target target, String appToken, String code) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, "/ciam/token"))
                .queryParam("client_id", target.getClientId())
                .queryParam("client_secret", target.getClientSecret())
                .queryParam("grant_type", "ocid_authcode")
                .queryParam("code", code)
                .queryParam("preferRedirectUrl", target.getPreferRedirect())
                .encode()
                .build()
                .toUri();
        return read(get(uri, appToken));
    }

    public JsonNode ciamOidcToken(String code, String redirectUri) {
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", commerceProperties.getCiamClientId());
        form.add("client_secret", commerceProperties.getCiamClientSecret());
        try {
            return read(postForm(commerceProperties.getCiamTokenUrl(), form));
        } catch (CommerceException first) {
            LinkedMultiValueMap<String, String> basicForm = new LinkedMultiValueMap<>();
            basicForm.add("grant_type", "authorization_code");
            basicForm.add("code", code);
            basicForm.add("redirect_uri", redirectUri);
            try {
                return read(postFormBasic(commerceProperties.getCiamTokenUrl(), basicForm));
            } catch (CommerceException second) {
                throw new CommerceException(first.getMessage() + " | basic: " + second.getMessage());
            }
        }
    }

    public JsonNode ciamUserinfo(String ciamAccessToken) {
        return read(get(URI.create(commerceProperties.getCiamUserinfoUrl()), ciamAccessToken));
    }

    public String ciamUidFrom(JsonNode oidcToken, JsonNode userinfo) {
        String uid = firstText(oidcToken, "UID", "uid", "ciamUID", "ciam_uid");
        if (!StringUtils.hasText(uid)) {
            uid = jwtClaim(oidcToken.path("id_token").asText(null), "UID");
        }
        if (!StringUtils.hasText(uid)) {
            uid = jwtClaim(oidcToken.path("id_token").asText(null), "uid");
        }
        if (!StringUtils.hasText(uid) && userinfo != null) {
            uid = firstText(userinfo, "UID", "uid", "ciamUID", "sub");
        }
        if (!StringUtils.hasText(uid)) {
            uid = jwtClaim(oidcToken.path("id_token").asText(null), "sub");
        }
        return uid;
    }

    public String ciamEmailFrom(JsonNode oidcToken, JsonNode userinfo, String... extraJwts) {
        String email = emailLike(firstText(userinfo, "email", "mail", "preferred_username", "displayUid"));
        if (email == null) {
            email = emailLike(firstText(oidcToken, "email", "mail", "preferred_username"));
        }
        if (email == null && oidcToken != null) {
            String idToken = oidcToken.path("id_token").asText(null);
            email = emailLike(jwtClaim(idToken, "email"));
            if (email == null) {
                email = emailLike(jwtClaim(idToken, "preferred_username"));
            }
            if (email == null) {
                email = emailLike(jwtClaim(idToken, "mail"));
            }
            String access = oidcToken.path("access_token").asText(null);
            if (email == null) {
                email = emailLike(jwtClaim(access, "email"));
            }
            if (email == null) {
                email = emailLike(jwtClaim(access, "preferred_username"));
            }
        }
        if (extraJwts != null) {
            for (String jwt : extraJwts) {
                if (email != null) {
                    break;
                }
                email = emailLike(jwtClaim(jwt, "email"));
                if (email == null) {
                    email = emailLike(jwtClaim(jwt, "preferred_username"));
                }
                if (email == null) {
                    email = emailLike(jwtClaim(jwt, "mail"));
                }
            }
        }
        return email;
    }

    public String emailLike(String value) {
        if (!StringUtils.hasText(value) || !value.contains("@")) {
            return null;
        }
        return value.trim();
    }

    public Long jwtEpochMillis(String jwt, String claim) {
        String raw = jwtClaim(jwt, claim);
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return Long.parseLong(raw) * 1000L;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public JsonNode search(CommerceProperties.Target target, String token, String query, Integer pageSize, Integer currentPage, String fields) {
        int size = pageSize == null || pageSize < 1 ? 48 : Math.min(pageSize, 100);
        int page = currentPage == null || currentPage < 0 ? 0 : currentPage;
        String solrQuery = OccSearchQuery.normalize(query == null ? "" : query);
        String url = ws(target, "/products/search")
                + "?lang=" + encodeQuery(occLang(target))
                + "&fields=" + encodeQuery(occFields(target, fields))
                + "&query=" + encodeQuery(solrQuery)
                + "&pageSize=" + size
                + "&currentPage=" + page;
        return read(get(URI.create(url), token));
    }

    public static boolean html404(CommerceException ex) {
        String message = ex == null || ex.getMessage() == null ? "" : ex.getMessage();
        if (leadingStatus(message) != 404) {
            return false;
        }
        return htmlErrorPage(message) || message.contains("OCC path not found") || message.contains("Tomcat HTML");
    }

    public JsonNode deals(CommerceProperties.Target target, String token, String tabs, String deliveryType) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(ws(target, "/deals"))
                .queryParam("lang", occLang(target));
        if (StringUtils.hasText(tabs) && !"all".equalsIgnoreCase(tabs.trim())) {
            builder.queryParam("tabs", tabs.trim());
        }
        String delivery = StringUtils.hasText(deliveryType) ? deliveryType.trim() : "HOMETRAVELLER";
        builder.queryParam("deliveryType", delivery);
        URI uri = builder.encode().build().toUri();
        return read(get(uri, token));
    }

    public JsonNode product(CommerceProperties.Target target, String token, String productCode, String fields) {
        String url = ws(target, "/products/" + encodePath(productCode))
                + "?lang=" + encodeQuery(occLang(target))
                + "&fields=" + encodeQuery(occFields(target, fields));
        return read(get(URI.create(url), token));
    }

    public JsonNode productOffers(CommerceProperties.Target target, String token, String productCode) {
        String url = ws(target, "/products/" + encodePath(productCode) + "/offers")
                + "?lang=" + encodeQuery(occLang(target))
                + "&fields=FULL";
        return read(get(URI.create(url), token));
    }

    public JsonNode selectedVariant(CommerceProperties.Target target, String token, String productCode) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, "/products/" + encodePath(productCode) + "/selectedVariant"))
                .queryParam("lang", occLang(target))
                .queryParam("fields", "FULL")
                .queryParam("collectionTypes", "ARRIVAL", "DEPARTURE", "HOMEDELIVERYTRAVELLER",
                        "HOMEDELIVERYNONTRAVELLER", "LANDSIDE")
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode createCart(CommerceProperties.Target target, String token, String userId) {
        return createCart(target, token, userId, null);
    }

    public JsonNode createCart(CommerceProperties.Target target, String token, String userId, String referenceGuid) {
        return withCartFieldsFallback(target, fields -> {
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts"))
                    .queryParam("fields", fields)
                    .queryParam("lang", occLang(target));
            if (StringUtils.hasText(referenceGuid)) {
                builder.queryParam("referenceGuid", referenceGuid.trim());
            }
            URI uri = builder.encode().build().toUri();
            return read(postJson(uri, token, Map.of()));
        });
    }

    public boolean anonymousUser(String userId) {
        return !StringUtils.hasText(userId) || "anonymous".equalsIgnoreCase(userId);
    }

    public boolean looksLikeGuid(String cartId) {
        return StringUtils.hasText(cartId)
                && cartId.trim().matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    public boolean isCartNotFound(CommerceException exception) {
        String message = exception.getMessage();
        if (message == null) {
            return false;
        }
        return message.contains("Cart not found")
                || message.contains("No cart created yet")
                || message.contains("CART_NOT_FOUND")
                || message.contains("\"subjectType\" : \"cart\"")
                || message.contains("\"subjectType\":\"cart\"");
    }

    public String cartIdForUser(JsonNode cart, String userId) {
        if (cart == null) {
            return null;
        }
        String code = textOrNull(cart, "code");
        if (!StringUtils.hasText(code)) {
            code = textOrNull(cart, "cartId");
        }
        String guid = textOrNull(cart, "guid");
        if (anonymousUser(userId)) {
            return StringUtils.hasText(guid) ? guid : code;
        }
        return StringUtils.hasText(code) ? code : null;
    }

    private String textOrNull(JsonNode cart, String field) {
        if (cart == null || !cart.hasNonNull(field)) {
            return null;
        }
        String value = cart.get(field).asText(null);
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    public JsonNode getCart(CommerceProperties.Target target, String token, String userId, String cartId) {
        return withCartFieldsFallback(target, fields -> {
            URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId))
                    .queryParam("fields", fields)
                    .queryParam("lang", occLang(target))
                    .queryParam("refreshCart", "false")
                    .encode()
                    .build()
                    .toUri();
            return read(get(uri, token));
        });
    }

    private JsonNode withCartFieldsFallback(CommerceProperties.Target target, java.util.function.Function<String, JsonNode> call) {
        String fields = occFields(target, null);
        CommerceException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return call.apply(fields);
            } catch (CommerceException ex) {
                last = ex;
                String next = cartFieldsFallback(fields, ex);
                if (next == null) {
                    throw ex;
                }
                log.warn("OCC cart fields {} not supported on this Hybris ({}), retrying {}", fields, shortError(ex), next);
                fields = next;
            }
        }
        throw last;
    }

    static String cartFieldsFallback(String fields, CommerceException ex) {
        if (!missingTypeAttribute(ex)) {
            return null;
        }
        String current = fields == null ? "" : fields.trim();
        if (current.isEmpty() || "FULL".equalsIgnoreCase(current) || current.toUpperCase(Locale.ROOT).contains("FULL")
                || current.toLowerCase(Locale.ROOT).contains("voucherdeal")) {
            return "DEFAULT";
        }
        if ("DEFAULT".equalsIgnoreCase(current)) {
            return "BASIC";
        }
        return null;
    }

    static boolean missingTypeAttribute(CommerceException ex) {
        String message = ex == null || ex.getMessage() == null ? "" : ex.getMessage();
        return message.contains("JaloSystemError") && message.contains("no attribute ");
    }

    public JsonNode getAllTotalUnitCount(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(
                        ws(target, users(userId) + "/carts/" + cartId + "/getAllTotalUnitCount"))
                .queryParam("lang", occLang(target))
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode shopTogetherEnable(CommerceProperties.Target target, String token, String userId) {
        return shopTogetherGet(target, token, userId, "/shop-together/enable");
    }

    public JsonNode shopTogetherHasList(CommerceProperties.Target target, String token, String userId) {
        return shopTogetherGet(target, token, userId, "/hasweshop");
    }

    public JsonNode shopTogetherHomepage(CommerceProperties.Target target, String token, String userId) {
        return shopTogetherGet(target, token, userId, "/shopper/shop-together");
    }

    public JsonNode shopTogetherBuyerHomepage(CommerceProperties.Target target, String token, String userId) {
        return shopTogetherGet(target, token, userId, "/buyer/shop-together");
    }

    public JsonNode addShopTogetherEntry(CommerceProperties.Target target, String token, String userId,
                                         String offerCode, long qty, String checkoutType) {
        return addShopTogetherBuyerEntry(target, token, userId, offerCode, qty, checkoutType);
    }

    public JsonNode addShopTogetherBuyerEntry(CommerceProperties.Target target, String token, String userId,
                                              String offerCode, long qty, String checkoutType) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/entries", Map.of(
                "qty", qty,
                "checkoutType", checkoutTypeOrDefault(checkoutType),
                "code", offerCode,
                "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode addShopTogetherShopperEntry(CommerceProperties.Target target, String token, String userId,
                                                String cartId, String offerCode, long qty, String checkoutType) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/entries", Map.of(
                "qty", qty,
                "checkoutType", checkoutTypeOrDefault(checkoutType),
                "code", offerCode,
                "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode createShopTogether(CommerceProperties.Target target, String token, String userId,
                                       Map<String, Object> body) {
        return createShopTogether(target, token, userId, body, false);
    }

    public JsonNode createShopTogether(CommerceProperties.Target target, String token, String userId,
                                       Map<String, Object> body, boolean campaign) {
        String path = campaign ? "/weshop/campaign/create" : "/weshop/create";
        URI uri = shopTogetherUri(target, userId, path, Map.of());
        return read(postJson(uri, token, body == null ? Map.of() : body));
    }

    public JsonNode shopTogetherEdit(CommerceProperties.Target target, String token, String userId) {
        return shopTogetherGet(target, token, userId, "/edit");
    }

    public JsonNode shopTogetherPreLanding(CommerceProperties.Target target, String token, String userId, String listCode) {
        URI uri = shopTogetherUri(target, userId, "/weshop/pre-landing", Map.of("code", listCode));
        return read(get(uri, token));
    }

    public JsonNode updateShopTogether(CommerceProperties.Target target, String token, String userId,
                                       Map<String, Object> body) {
        URI uri = shopTogetherUri(target, userId, "/weshop/update", Map.of());
        return read(patchJson(uri, token, body == null ? Map.of() : body));
    }

    public JsonNode deleteShopTogether(CommerceProperties.Target target, String token, String userId) {
        URI uri = shopTogetherUri(target, userId, "/weshop/delete", Map.of());
        return read(deleteJson(uri, token));
    }

    public JsonNode joinShopTogether(CommerceProperties.Target target, String token, String userId, String listCode) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/join", Map.of("code", listCode));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode leaveShopTogether(CommerceProperties.Target target, String token, String userId) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/leave", Map.of());
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode removeShopTogetherBuyers(CommerceProperties.Target target, String token, String userId, String buyers) {
        URI uri = shopTogetherUri(target, userId, "/weshop/remove", Map.of("buyers", buyers));
        return read(deleteJson(uri, token));
    }

    public JsonNode shopTogetherShopperCart(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper",
                Map.of("fields", occFields(target, null)));
        return read(get(uri, token));
    }

    public JsonNode shopTogetherBuyerCart(CommerceProperties.Target target, String token, String userId) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer", Map.of("fields", occFields(target, null)));
        return read(get(uri, token));
    }

    public JsonNode shopTogetherShopperCount(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/getTotalUnitCount", Map.of());
        return read(get(uri, token));
    }

    public JsonNode shopTogetherBuyerCount(CommerceProperties.Target target, String token, String userId) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/getTotalUnitCount", Map.of());
        return read(get(uri, token));
    }

    public JsonNode removeShopTogetherShopperEntry(CommerceProperties.Target target, String token, String userId,
                                                   String cartId, String weShopCartCode, String offerCode) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/entries", Map.of(
                "weShopCartCode", weShopCartCode,
                "offerCode", offerCode));
        return read(deleteJson(uri, token));
    }

    public JsonNode removeShopTogetherBuyerEntry(CommerceProperties.Target target, String token, String userId,
                                                 String offerCode) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/entries/remove", Map.of("offerCode", offerCode));
        return read(deleteJson(uri, token));
    }

    public JsonNode updateShopTogetherShopperEntry(CommerceProperties.Target target, String token, String userId,
                                                   String cartId, int entryNumber, long qty, String offerId, String buyerUserId) {
        URI uri = shopTogetherUri(target, userId,
                "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/entries/" + entryNumber, Map.of(
                        "qty", qty,
                        "offerId", offerId == null ? "" : offerId,
                        "userId", buyerUserId,
                        "fields", occFields(target, null)));
        return read(patchJson(uri, token, Map.of()));
    }

    public JsonNode updateShopTogetherBuyerEntry(CommerceProperties.Target target, String token, String userId,
                                                 String offerCode, long qty) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/update-entries", Map.of(
                "qty", qty,
                "code", offerCode,
                "fields", occFields(target, null)));
        return read(patchJson(uri, token, Map.of()));
    }

    public JsonNode checkShopTogetherShopper(CommerceProperties.Target target, String token, String userId,
                                             String cartId, String weShopCartCode) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/check",
                Map.of("weShopCartCode", weShopCartCode, "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode uncheckShopTogetherShopper(CommerceProperties.Target target, String token, String userId,
                                               String cartId, String weShopCartCode) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/uncheck",
                Map.of("weShopCartCode", weShopCartCode, "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode checkShopTogetherBuyer(CommerceProperties.Target target, String token, String userId, String offerCodes) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/check",
                Map.of("offerCodes", offerCodes, "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode uncheckShopTogetherBuyer(CommerceProperties.Target target, String token, String userId, String offerCodes) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/uncheck",
                Map.of("offerCodes", offerCodes, "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode lockShopTogether(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/lock", Map.of());
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode removeShopTogetherOos(CommerceProperties.Target target, String token, String userId,
                                          String cartId, String offerCodes) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/shopper/entries/remove",
                Map.of("offerCodes", offerCodes, "fields", occFields(target, null)));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode shareShopTogetherFinalPrice(CommerceProperties.Target target, String token, String userId,
                                                String cartId, String buyers) {
        URI uri = shopTogetherUri(target, userId, "/carts/" + cartOrCurrent(cartId) + "/weshop/share/finalprice",
                Map.of("buyers", buyers));
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode shopTogetherBuyerOrder(CommerceProperties.Target target, String token, String userId,
                                           String orderCode, boolean weShopCart) {
        URI uri = shopTogetherUri(target, userId, "/weshop/buyer/order/" + orderCode, Map.of("weShopCart", weShopCart));
        return read(get(uri, token));
    }

    private URI shopTogetherUri(CommerceProperties.Target target, String userId, String path, Map<String, ?> query) {
        String suffix = path.startsWith("/") ? path : "/" + path;
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(ws(target, users(userId) + suffix))
                .queryParam("lang", occLang(target));
        if (query != null) {
            query.forEach((key, value) -> {
                if (value != null && StringUtils.hasText(String.valueOf(value))) {
                    builder.queryParam(key, value);
                }
            });
        }
        return builder.encode().build().toUri();
    }

    private static String cartOrCurrent(String cartId) {
        return StringUtils.hasText(cartId) ? cartId.trim() : "current";
    }

    private static String checkoutTypeOrDefault(String checkoutType) {
        return StringUtils.hasText(checkoutType) ? checkoutType : "DEPARTURE";
    }

    private JsonNode shopTogetherGet(CommerceProperties.Target target, String token, String userId, String path) {
        String suffix = path.startsWith("/") ? path : "/" + path;
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/weshop" + suffix))
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        try {
            return read(get(uri, token));
        } catch (CommerceException exception) {
            if (isShopTogetherDisabled(exception)) {
                return disabledShopTogetherStatus();
            }
            throw exception;
        }
    }

    static boolean isShopTogetherDisabled(CommerceException exception) {
        String message = exception == null ? null : exception.getMessage();
        return message != null && message.contains("shoptogether.disabled");
    }

    private ObjectNode disabledShopTogetherStatus() {
        ObjectNode status = objectMapper.createObjectNode();
        status.put("shopTogetherEnabled", false);
        status.put("shopTogetherActive", false);
        status.put("hasWeShopCart", false);
        status.put("hasWeShop", false);
        status.put("shopper", false);
        status.put("staffUser", false);
        status.put("status", "DISABLED");
        status.put("message", "shoptogether.disabled");
        return status;
    }

    public JsonNode addEntry(CommerceProperties.Target target, String token, String userId, String cartId,
                             String offerCode, long qty, String checkoutType, String pwpCode) {
        String type = StringUtils.hasText(checkoutType) ? checkoutType : "HOMEDELIVERYNONTRAVELLER";
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/entries"))
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .queryParam("qty", qty)
                .queryParam("checkoutType", type)
                .queryParam("codes", offerCode);
        if (StringUtils.hasText(pwpCode)) {
            builder.queryParam("pwpCode", pwpCode);
        }
        URI uri = builder.encode().build().toUri();
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode patchQty(CommerceProperties.Target target, String token, String userId, String cartId,
                             int entryNumber, long qty) {
        URI uri = UriComponentsBuilder.fromUriString(
                        ws(target, users(userId) + "/carts/" + cartId + "/entries/" + entryNumber))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(patchJson(uri, token, Map.of("quantity", qty)));
    }

    public void removeEntry(CommerceProperties.Target target, String token, String userId, String cartId, int entryNumber) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/entries"))
                .queryParam("entriesNumbers", entryNumber)
                .queryParam("fields", occFields(target, null))
                .queryParam("lang", occLang(target))
                .encode()
                .build()
                .toUri();
        delete(uri, token);
    }

    public JsonNode checkCartEntries(CommerceProperties.Target target, String token, String userId, String cartId,
                                     List<Map<String, Object>> selectedEntries) {
        return postSelectedEntries(target, token, userId, cartId, "check", selectedEntries);
    }

    public JsonNode uncheckCartEntries(CommerceProperties.Target target, String token, String userId, String cartId,
                                       List<Map<String, Object>> selectedEntries) {
        return postSelectedEntries(target, token, userId, cartId, "uncheck", selectedEntries);
    }

    public JsonNode removeWishlistEntries(CommerceProperties.Target target, String token, String userId, String cartId,
                                          List<Map<String, Object>> selectedEntries) {
        return postSelectedEntries(target, token, userId, cartId, "remove", selectedEntries);
    }

    public JsonNode updateWishlistQty(CommerceProperties.Target target, String token, String userId, String cartId,
                                      String offerCode, String checkoutType, String pwpCode, long qty, Boolean oddEntry) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(
                        ws(target, users(userId) + "/carts/" + cartId + "/entries/update"))
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .queryParam("offerCode", offerCode)
                .queryParam("previousCheckoutType", checkoutType)
                .queryParam("quantity", qty);
        if (StringUtils.hasText(pwpCode)) {
            builder.queryParam("pwpCode", pwpCode);
        }
        if (oddEntry != null) {
            builder.queryParam("isODDEntry", oddEntry);
        }
        URI uri = builder.encode().build().toUri();
        return read(postJson(uri, token, Map.of()));
    }

    private JsonNode postSelectedEntries(CommerceProperties.Target target, String token, String userId, String cartId,
                                         String action, List<Map<String, Object>> selectedEntries) {
        URI uri = UriComponentsBuilder.fromUriString(
                        ws(target, users(userId) + "/carts/" + cartId + "/entries/" + action))
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of("selectedEntries", selectedEntries == null ? List.of() : selectedEntries)));
    }

    public JsonNode voucherDeals(CommerceProperties.Target target, String token, String userId, String cartId) {
        return voucherDeals(target, token, userId, cartId, null, null);
    }

    public JsonNode voucherDeals(CommerceProperties.Target target, String token, String userId, String cartId,
                                 Integer pageSize, Integer currentPage) {
        int size = occPageSize(pageSize);
        int page = occPage(currentPage);
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/voucherdeals"))
                .queryParam("lang", occLang(target))
                .queryParam("pageSize", size)
                .queryParam("currentPage", page)
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    static int occPageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return 20;
        }
        return Math.min(pageSize, 1000);
    }

    static int occPage(Integer currentPage) {
        if (currentPage == null || currentPage < 0) {
            return 0;
        }
        return currentPage;
    }

    public JsonNode applyVoucher(CommerceProperties.Target target, String token, String userId, String cartId, String voucherId) {
        return applyVoucher(target, token, userId, cartId, voucherId, false);
    }

    public JsonNode applyVoucher(CommerceProperties.Target target, String token, String userId, String cartId,
                                 String voucherId, boolean voucherWallet) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/vouchers"))
                .queryParam("voucherId", voucherId);
        if (voucherWallet) {
            builder.queryParam("lang", occLang(target)).queryParam("voucherWallet", true);
        }
        return read(postJson(builder.encode().build().toUri(), token, Map.of()));
    }

    public void deleteVoucher(CommerceProperties.Target target, String token, String userId, String cartId, String voucherId) {
        deleteVoucher(target, token, userId, cartId, voucherId, false);
    }

    public void deleteVoucher(CommerceProperties.Target target, String token, String userId, String cartId,
                              String voucherId, boolean voucherWallet) {
        String path = ws(target, users(userId) + "/carts/" + cartId + "/vouchers/" + voucherId);
        if (voucherWallet) {
            path = path + "?lang=" + occLang(target) + "&voucherWallet=true";
        }
        delete(URI.create(path), token);
    }

    public JsonNode rewardDetails(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/rewardDetails"))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode applyRewardPoints(CommerceProperties.Target target, String token, String userId, String cartId,
                                      double redemptionValue, String cycle) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/applyRewardPoints"))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of(
                "redemptionValue", redemptionValue,
                "redemptionCycle", StringUtils.hasText(cycle) ? cycle : "CURRENT")));
    }

    public void resetRewardPoints(CommerceProperties.Target target, String token, String userId, String cartId) {
        putEmpty(URI.create(ws(target, users(userId) + "/carts/" + cartId + "/resetRewardPoints")), token);
    }

    public JsonNode applySkyTrax(CommerceProperties.Target target, String token, String userId, String cartId, double redemptionValue) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/applySkyTraxVoucher"))
                .queryParam("redemptionValue", String.valueOf(redemptionValue))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of()));
    }

    public void resetSkyTrax(CommerceProperties.Target target, String token, String userId, String cartId) {
        delete(URI.create(ws(target, users(userId) + "/carts/" + cartId + "/resetSkyTraxVouchers")), token);
    }

    public JsonNode redeemSkyTrax(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/redeemSkyTraxVoucher"))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode deliveryOptions(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/getDeliveryOptions"))
                .queryParam("fields", occFields(target, null))
                .queryParam("lang", occLang(target))
                .queryParam("refreshCart", "false")
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode createDeliveryAddress(CommerceProperties.Target target, String token, String userId, String cartId,
                                          CommerceRequest request) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/addresses/delivery"))
                .queryParam("titleCode", StringUtils.hasText(request.getTitleCode()) ? request.getTitleCode() : "mr")
                .queryParam("country.isocode", "SG")
                .queryParam("line1", StringUtils.hasText(request.getLine1()) ? request.getLine1() : "59 Tuas South Ave 1, 637401, Singapore")
                .queryParam("line2", StringUtils.hasText(request.getLine2()) ? request.getLine2() : "Line 2")
                .queryParam("town", StringUtils.hasText(request.getTown()) ? request.getTown() : "Singapore")
                .queryParam("postalCode", StringUtils.hasText(request.getPostalCode()) ? request.getPostalCode() : "637401")
                .queryParam("phone", StringUtils.hasText(request.getPhone()) ? request.getPhone() : "62988967")
                .queryParam("lang", occLang(target))
                .queryParam("firstName", StringUtils.hasText(request.getFirstName()) ? request.getFirstName() : "Vinay")
                .queryParam("lastName", StringUtils.hasText(request.getLastName()) ? request.getLastName() : "Hub")
                .encode()
                .build()
                .toUri();
        return read(postEmpty(uri, token));
    }

    /**
     * Attach an address-book id to the cart, or create a cart delivery address.
     * saveDeliveryDetails rejects address-book PKs that are not on the cart (CartAddressError).
     */
    public JsonNode assignOrCreateDeliveryAddress(CommerceProperties.Target target, String token, String userId,
                                                 String cartId, CommerceRequest request, String addressId) {
        if (StringUtils.hasText(addressId)) {
            try {
                URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/addresses/delivery"))
                        .queryParam("addressId", addressId.trim())
                        .queryParam("lang", occLang(target))
                        .encode()
                        .build()
                        .toUri();
                JsonNode attached = read(postEmpty(uri, token));
                if (attached != null && attached.hasNonNull("id")) {
                    return attached;
                }
            } catch (CommerceException ex) {
                log.warn("OCC attach cart delivery addressId={} failed, creating cart address: {}", addressId, shortError(ex));
            }
        }
        return createDeliveryAddress(target, token, userId, cartId, request);
    }

    public JsonNode validateCart(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/carts/" + cartId + "/validateCart"))
                .queryParam("refreshCart", "true")
                .encode()
                .build()
                .toUri();
        return read(postEmpty(uri, token));
    }

    public JsonNode saveDelivery(CommerceProperties.Target target, String token, String userId, String cartId, Object body) {
        return read(postJson(URI.create(ws(target, users(userId) + "/carts/" + cartId + "/saveDeliveryDetails")), token, body));
    }

    public JsonNode saveCollection(CommerceProperties.Target target, String token, String userId, String cartId, Object body) {
        return read(postJson(URI.create(ws(target, users(userId) + "/carts/" + cartId + "/saveLandsideDeliveryInfo")), token, body));
    }

    public JsonNode searchFlights(CommerceProperties.Target target, String token, String type, String flightNumber, String formattedDate) {
        String path = "ARRIVAL".equalsIgnoreCase(type) ? "/oag/searchArrivingFlights" : "/oag/searchDepartingFlights";
        URI uri = UriComponentsBuilder.fromUriString(ws(target, path))
                .queryParam("fields", occFields(target, null))
                .queryParam("flightNumber", flightNumber == null ? "" : flightNumber)
                .queryParam("formattedDate", formattedDate == null ? "" : formattedDate)
                .queryParam("pageNumber", "1")
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode saveFlight(CommerceProperties.Target target, String token, String userId, String cartId,
                               String flightNumber, String scheduledTime, String flightType, String formattedDate) {
        String number = flightNumber == null ? "" : flightNumber.trim();
        String requested = scheduledTime == null ? "" : scheduledTime.trim();
        String type = flightType == null ? "ARRIVAL" : flightType.trim();
        String day = StringUtils.hasText(formattedDate) ? formattedDate.trim()
                : (requested.length() >= 10 ? requested.substring(0, 10) : requested);
        JsonNode search = searchFlights(target, token, type, number, day);
        String resolvedNumber = resolveFlightNumber(search, number);
        String resolved = resolveScheduledTime(search, resolvedNumber, requested);
        if (!StringUtils.hasText(resolved)) {
            throw new CommerceException("No OAG scheduledDateString for " + number + " on " + day);
        }
        String uri = ws(target, users(userId) + "/carts/" + cartId + "/saveFlight")
                + "?flightNumber=" + encodePath(resolvedNumber)
                + "&scheduledTime=" + encodePath(resolved)
                + "&flightType=" + encodePath(type)
                + "&lang=" + encodeQuery(occLang(target)) + "&refreshCart=false";
        return read(postJson(URI.create(uri), token, Map.of()));
    }

    private String resolveFlightNumber(JsonNode search, String flightNumber) {
        JsonNode list = search.path("scheduledFlights");
        String wanted = flightNumber == null ? "" : flightNumber.trim();
        if (!list.isArray() || list.size() == 0) {
            return wanted;
        }
        String prefix = wanted.toUpperCase();
        for (JsonNode flight : list) {
            String code = flight.path("flightNumber").asText("");
            if (wanted.equalsIgnoreCase(code) || (!prefix.isEmpty() && code.toUpperCase().startsWith(prefix))) {
                return code;
            }
        }
        return firstNonBlank(list.get(0).path("flightNumber").asText(null), wanted);
    }

    private String resolveScheduledTime(JsonNode search, String flightNumber, String requested) {
        JsonNode list = search.path("scheduledFlights");
        if (!list.isArray() || list.size() == 0) {
            return requested;
        }
        String wanted = flightNumber == null ? "" : flightNumber.trim();
        String firstMatch = "";
        for (JsonNode flight : list) {
            String code = flight.path("flightNumber").asText("");
            String stamp = firstNonBlank(
                    flight.path("scheduledDateString").asText(null),
                    flight.path("departureDateTimeString").asText(null),
                    flight.path("arrivalDateTimeString").asText(null));
            if (!StringUtils.hasText(stamp)) {
                continue;
            }
            if (wanted.equalsIgnoreCase(code) && (stamp.equals(requested) || stamp.startsWith(requested) || requested.startsWith(stamp))) {
                return stamp;
            }
            if (wanted.equalsIgnoreCase(code) && !StringUtils.hasText(firstMatch)) {
                firstMatch = stamp;
            }
        }
        if (StringUtils.hasText(firstMatch)) {
            return firstMatch;
        }
        return firstNonBlank(
                list.get(0).path("scheduledDateString").asText(null),
                list.get(0).path("departureDateTimeString").asText(null),
                requested);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    public JsonNode addresses(CommerceProperties.Target target, String token, String userId) {
        return read(get(URI.create(ws(target, users(userId) + "/addresses")), token));
    }

    public JsonNode userProfile(CommerceProperties.Target target, String token, String userId) {
        return userProfile(target, token, userId, null);
    }

    public JsonNode userProfile(CommerceProperties.Target target, String token, String userId, String fields) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId)))
                .queryParam("fields", occFields(target, fields))
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode preparePayment(CommerceProperties.Target target, String token, String userId, String cartId,
                                   LinkedMultiValueMap<String, String> form) {
        return read(postFormAuth(ws(target, users(userId) + "/carts/" + cartId + "/preparePaymentRequest"), token, form));
    }

    /** OCC PaymentModesController.getSupportedPayments — savedCards for the signed-in customer. */
    public JsonNode paymentPageDetails(CommerceProperties.Target target, String token, String userId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/paymentmodes/getPaymentPageDetails"))
                .queryParam("fields", "FULL")
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    /** OCC PaymentDetailsController.getPaymentDetailsList for cards marked saved. */
    public JsonNode savedPaymentDetails(CommerceProperties.Target target, String token, String userId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/paymentdetails"))
                .queryParam("saved", true)
                .queryParam("fields", "FULL")
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    /** OCC PaymentDetailsController.removePaymentDetails — deletes the saved card and its 2C2P token. */
    public void removePaymentDetails(CommerceProperties.Target target, String token, String userId, String paymentDetailsId) {
        URI uri = UriComponentsBuilder.fromUriString(
                        ws(target, users(userId) + "/paymentdetails/" + paymentDetailsId))
                .encode()
                .build()
                .toUri();
        delete(uri, token);
    }

    public JsonNode messageRelay(String invoiceId) {
        String base = trimSlash(commerceProperties.getMessageRelayUrl());
        String url = base + "?invoiceId=" + encodeQuery(invoiceId);
        return read(get(URI.create(url), null));
    }

    /**
     * OCC {@code OrdersController.placeOrder}: POST /users/{uid}/orders?cartId=
     * Used when amount payable is 0 (CR/EVS covers the cart). Not 2C2P
     * {@code /orders/backEndPlaceOrder}.
     */
    public JsonNode placeOrder(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/orders"))
                .queryParam("cartId", cartId)
                .queryParam("fields", occFields(target, null))
                .queryParam("lang", occLang(target))
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode backEndPlaceOrder(CommerceProperties.Target target, String token, Object payload) {
        return read(postJson(URI.create(ws(target, "/orders/backEndPlaceOrder")), token, payload == null ? Map.of() : payload));
    }

    public JsonNode frontEndValidate(CommerceProperties.Target target, String token, String userId, String cartId, String paymentResponse) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/orders/frontEndValidate"))
                .queryParam("cartId", cartId)
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .queryParam("response", paymentResponse == null ? "" : paymentResponse)
                .encode()
                .build()
                .toUri();
        return read(postJson(uri, token, Map.of()));
    }

    public JsonNode checkOrder(CommerceProperties.Target target, String token, String userId, String cartId) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/orders/checkOrder"))
                .queryParam("cartId", cartId)
                .queryParam("lang", occLang(target))
                .queryParam("fields", occFields(target, null))
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode orders(CommerceProperties.Target target, String token, String userId) {
        return orders(target, token, userId, 10, null);
    }

    public JsonNode orders(CommerceProperties.Target target, String token, String userId, int maxPages) {
        return orders(target, token, userId, maxPages, null);
    }

    public JsonNode orders(CommerceProperties.Target target, String token, String userId, int maxPages, String fields) {
        return pagedUserOrders(target, token, userId, "/orders", maxPages, fields);
    }

    /**
     * OCC {@code OrdersController.getActiveOrders}: GET /users/{uid}/active-orders
     * (not {@code /users/{uid}/orders}).
     */
    public JsonNode activeOrders(CommerceProperties.Target target, String token, String userId) {
        return pagedUserOrders(target, token, userId, "/active-orders", 10, "DEFAULT");
    }

    private JsonNode pagedUserOrders(
            CommerceProperties.Target target,
            String token,
            String userId,
            String path,
            int maxPages,
            String fields) {
        ObjectNode combined = objectMapper.createObjectNode();
        ArrayNode all = combined.putArray("orders");
        int page = 0;
        int totalPages = 1;
        int pages = Math.max(1, maxPages);
        do {
            URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + path))
                    .queryParam("fields", occFields(target, fields))
                    .queryParam("lang", occLang(target))
                    .queryParam("pageSize", "50")
                    .queryParam("currentPage", String.valueOf(page))
                    .encode()
                    .build()
                    .toUri();
            JsonNode chunk;
            try {
                chunk = read(get(uri, token));
            } catch (CommerceException ex) {
                if (page == 0) {
                    throw ex;
                }
                log.warn("OCC {} page {} failed, returning {} already loaded: {}", path, page, all.size(), ex.getMessage());
                break;
            }
            if (page == 0) {
                combined.put("occPath", users(userId) + path);
                combined.put("occUrl", String.valueOf(uri));
            }
            JsonNode list = chunk.path("orders");
            if (!list.isArray()) {
                list = chunk.path("orderHistoryList").path("orders");
            }
            if (!list.isArray()) {
                list = chunk.path("orderList");
            }
            if (list.isArray()) {
                for (JsonNode order : list) {
                    all.add(order);
                }
            }
            JsonNode pagination = chunk.path("pagination");
            if (pagination.isMissingNode()) {
                pagination = chunk.path("orderHistoryList").path("pagination");
            }
            int pagesFromOcc = pagination.path("totalPages").asInt(0);
            if (pagesFromOcc <= 0) {
                pagesFromOcc = pagination.path("numberOfPages").asInt(1);
            }
            totalPages = Math.max(1, pagesFromOcc);
            page++;
        } while (page < totalPages && page < pages);
        combined.put("totalResults", all.size());
        return combined;
    }

    public JsonNode order(CommerceProperties.Target target, String token, String userId, String orderCode) {
        return order(target, token, userId, orderCode, null);
    }

    public JsonNode order(CommerceProperties.Target target, String token, String userId, String orderCode, String fields) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/orders/" + orderCode))
                .queryParam("fields", occFields(target, fields))
                .queryParam("lang", occLang(target))
                .encode()
                .build()
                .toUri();
        return read(get(uri, token));
    }

    public JsonNode cancelOrder(CommerceProperties.Target target, String token, String userId, String orderCode, String reason) {
        URI uri = UriComponentsBuilder.fromUriString(ws(target, users(userId) + "/orders/" + orderCode + "/cancel"))
                .queryParam("reason", StringUtils.hasText(reason) ? reason : "REFUND_101")
                .encode()
                .build()
                .toUri();
        putEmpty(uri, token);
        return objectMapper.createObjectNode().put("cancelled", true).put("orderCode", orderCode);
    }

    public JsonNode middlewareCancel(CommerceProperties.Target target, String token, Object payload) {
        URI uri = URI.create(ws(target, "/middleware/orders/cancel"));
        return read(postJson(uri, token, payload == null ? Map.of() : payload));
    }

    public JsonNode middlewareRevise(CommerceProperties.Target target, String token, Object payload) {
        URI uri = URI.create(ws(target, "/middleware/orders/reviseorder"));
        return read(postJson(uri, token, payload == null ? Map.of() : payload));
    }

    /** Trusted client token ({@code client_credentials} / {@code cag_trusted_client}), not shopper JWT. */
    public JsonNode middlewareCreateMiraklOrder(CommerceProperties.Target target, String token, Object payload) {
        URI uri = URI.create(ws(target, "/middleware/orders/createmiraklorder"));
        return read(postJson(uri, token, payload == null ? Map.of() : payload));
    }

    public String firstText(JsonNode node, String... fields) {
        if (node == null) {
            return null;
        }
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && !value.isNull() && StringUtils.hasText(value.asText())) {
                return value.asText();
            }
        }
        return null;
    }

    public String jwtClaim(String jwt, String claim) {
        if (!StringUtils.hasText(jwt) || !StringUtils.hasText(claim)) {
            return null;
        }
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            String json = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            JsonNode node = objectMapper.readTree(json);
            JsonNode value = node.get(claim);
            if (value == null || value.isNull()) {
                return null;
            }
            if (value.isArray() && value.size() > 0) {
                return value.get(0).asText(null);
            }
            return value.asText(null);
        } catch (Exception e) {
            return null;
        }
    }

    public String jwtClientId(String jwt) {
        for (String claim : List.of("client_id", "clientId", "azp")) {
            String value = jwtClaim(jwt, claim);
            if (StringUtils.hasText(value) && !"anonymous".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    public String pretty(JsonNode node) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (Exception e) {
            return String.valueOf(node);
        }
    }

    private String users(String userId) {
        return "/users/" + (StringUtils.hasText(userId) ? userId : "anonymous");
    }

    private String ws(CommerceProperties.Target target, String path) {
        String host = trimSlash(target.getHostBase());
        String ws = trimSlash(target.getWsPath());
        String suffix = path.startsWith("/") ? path : "/" + path;
        return host + "/" + ws + suffix;
    }

    private String trimSlash(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private String get(URI uri, String token) {
        return exchange("GET", String.valueOf(uri), null, () -> {
            RestClient.RequestHeadersSpec<?> spec = occRestClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON);
            spec = auth(spec, token);
            return spec.retrieve().body(String.class);
        });
    }

    private String postEmpty(URI uri, String token) {
        return exchange("POST", String.valueOf(uri), Map.of(), () -> {
            RestClient.RequestBodySpec spec = occRestClient.post().uri(uri);
            if (StringUtils.hasText(token)) {
                spec = spec.header("Authorization", "Bearer " + bearer(token));
            }
            return spec.retrieve().body(String.class);
        });
    }

    private String postForm(String url, LinkedMultiValueMap<String, String> form) {
        return postFormAuth(url, null, form);
    }

    private String postFormAuth(String url, String token, LinkedMultiValueMap<String, String> form) {
        return exchange("POST", url, form, () -> {
            RestClient.RequestBodySpec spec = occRestClient.post()
                    .uri(URI.create(url))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED);
            if (StringUtils.hasText(token)) {
                spec = spec.header("Authorization", "Bearer " + bearer(token));
            }
            return spec.body(form).retrieve().body(String.class);
        });
    }

    private String postFormBasic(String url, LinkedMultiValueMap<String, String> form) {
        return exchange("POST", url, form, () -> {
            String basic = Base64.getEncoder().encodeToString(
                    (commerceProperties.getCiamClientId() + ":" + commerceProperties.getCiamClientSecret())
                            .getBytes(StandardCharsets.UTF_8));
            return occRestClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .header("Authorization", "Basic " + basic)
                    .body(form)
                    .retrieve()
                    .body(String.class);
        });
    }

    private String postFormBasicClient(String url, String clientId, String secret,
                                       LinkedMultiValueMap<String, String> form) {
        return exchange("POST", url, form, () -> {
            String basic = Base64.getEncoder().encodeToString(
                    (clientId + ":" + secret).getBytes(StandardCharsets.UTF_8));
            return occRestClient.post()
                    .uri(URI.create(url))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .header("Authorization", "Basic " + basic)
                    .body(form)
                    .retrieve()
                    .body(String.class);
        });
    }

    private LinkedMultiValueMap<String, String> tokenForm(String clientId, String secret) {
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", clientId);
        form.add("client_secret", secret);
        return form;
    }

    private String tokenQueryUrl(String url, String clientId, String secret) {
        return oauthQueryTokenUrl(url, clientId, secret);
    }

    static String oauthQueryTokenUrl(String url, String clientId, String secret) {
        String base = stripQuery(url);
        return base
                + "?client_id=" + urlEncode(clientId)
                + "&client_secret=" + urlEncode(secret)
                + "&grant_type=client_credentials";
    }

    private static String stripQuery(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }

    private String postQueryCredentials(String tokenUrl, String clientId, String secret) {
        String url = oauthQueryTokenUrl(tokenUrl, clientId, secret);
        return exchange("POST", url, Map.of(), () -> occRestClient.post()
                .uri(URI.create(url))
                .retrieve()
                .body(String.class));
    }

    private List<String> oauthTokenUrls(CommerceProperties.Target target, boolean wechat) {
        List<String> urls = new ArrayList<>();
        if (wechat) {
            String wechatUrl = StringUtils.hasText(target.getWechatTokenUrl())
                    ? target.getWechatTokenUrl().trim()
                    : trimSlash(target.getHostBase()) + "/authorizationserver/oauth/token";
            addUrl(urls, wechatUrl);
            addUrl(urls, alternateOauthTokenUrl(wechatUrl));
            addUrl(urls, target.getTokenUrl());
            return urls;
        }
        String primary = target.getTokenUrl();
        addUrl(urls, primary);
        addUrl(urls, alternateOauthTokenUrl(primary));
        return urls;
    }

    private static void addUrl(List<String> urls, String url) {
        if (!StringUtils.hasText(url)) {
            return;
        }
        String trimmed = stripQuery(url.trim());
        if (!urls.contains(trimmed)) {
            urls.add(trimmed);
        }
    }

    private static List<String> secretsToTry(String secret, boolean wechat) {
        String value = secret == null ? "" : secret;
        if (wechat) {
            // curl uses a single `$` (`%24`). Spring `$$` placeholders must not be sent literally.
            return List.of(value.replace("$$", "$"));
        }
        List<String> secrets = new ArrayList<>();
        secrets.add(value);
        if (value.contains("$$")) {
            String single = value.replace("$$", "$");
            if (!secrets.contains(single)) {
                secrets.add(single);
            }
        } else if (value.contains("$")) {
            String doubled = value.replace("$", "$$");
            if (!secrets.contains(doubled)) {
                secrets.add(doubled);
            }
        }
        return secrets;
    }

    private static String alternateOauthTokenUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return "";
        }
        if (url.contains("/defaultauthorizationserver/")) {
            return url.replace("/defaultauthorizationserver/", "/authorizationserver/");
        }
        if (url.contains("/authorizationserver/")) {
            return url.replace("/authorizationserver/", "/defaultauthorizationserver/");
        }
        return "";
    }

    private String readAccessToken(String body) {
        JsonNode node = read(body);
        if (node == null || !node.has("access_token") || !StringUtils.hasText(node.path("access_token").asText())) {
            throw new CommerceException("401 Token response missing access_token: " + node);
        }
        return bearer(node.get("access_token").asText());
    }

    static boolean tokenRejected(CommerceException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (cloudForbidden(message) || htmlErrorPage(message)) {
            return false;
        }
        int status = leadingStatus(message);
        if (status == 401 || status == 400) {
            return true;
        }
        if (status >= 402) {
            return false;
        }
        return message.contains("Unauthorized")
                || message.contains("invalid_client")
                || message.contains("Client authentication failed")
                || message.contains("invalid_grant")
                || message.contains("missing access_token")
                || message.contains("Bad Request");
    }

    static int leadingStatus(String message) {
        if (message == null) {
            return 0;
        }
        int end = 0;
        while (end < message.length() && end < 3 && Character.isDigit(message.charAt(end))) {
            end++;
        }
        if (end == 3 && (end == message.length() || message.charAt(end) == ' ')) {
            return Integer.parseInt(message.substring(0, 3));
        }
        return 0;
    }

    static boolean cloudForbidden(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase();
        return lower.contains("sap commerce cloud")
                || lower.contains("mt_error")
                || lower.contains("the server did not authorize the request");
    }

    static boolean htmlErrorPage(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase();
        return lower.contains("<!doctype html") || lower.contains("<html");
    }

    static String shortError(CommerceException ex) {
        return summarizeOccError(ex == null ? null : ex.getMessage());
    }

    static String summarizeOccError(String text) {
        if (!StringUtils.hasText(text)) {
            return "OCC call failed";
        }
        int status = leadingStatus(text);
        if (htmlErrorPage(text) && status == 404) {
            return "404 OCC path not found. The host returned Tomcat HTML, not Hybris OCC JSON. "
                    + "Header env is hitting a server without cagcommercewebservices "
                    + "(Local Hybris :9002). Switch to DEV/SIT or start OCC on this machine.";
        }
        if (cloudForbidden(text) || (htmlErrorPage(text) && (status == 403 || status == 0))
                || (status == 403 && text.contains("<"))) {
            return status + " SAP Commerce Cloud blocked the OCC token call. "
                    + "This is a CCv2 edge/WAF forbidden page, not invalid_client. "
                    + "Switch the hub header to Local Hybris, or use a network CCv2 allows.";
        }
        if (htmlErrorPage(text)) {
            return status + " OCC returned an HTML error page instead of JSON.";
        }
        String compact = text.replaceAll("\\s+", " ").trim();
        return compact.length() > 280 ? compact.substring(0, 280) + "…" : compact;
    }

    private String postJson(URI uri, String token, Object body) {
        Object payload = body == null ? Map.of() : body;
        return exchange("POST", String.valueOf(uri), payload, () -> {
            RestClient.RequestBodySpec spec = occRestClient.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON);
            if (StringUtils.hasText(token)) {
                spec = spec.header("Authorization", "Bearer " + bearer(token));
            }
            return spec.body(payload).retrieve().body(String.class);
        });
    }

    private String patchJson(URI uri, String token, Object body) {
        Object payload = body == null ? Map.of() : body;
        return exchange("PATCH", String.valueOf(uri), payload, () -> {
            RestClient.RequestBodySpec spec = occRestClient.patch()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON);
            if (StringUtils.hasText(token)) {
                spec = spec.header("Authorization", "Bearer " + bearer(token));
            }
            return spec.body(payload).retrieve().body(String.class);
        });
    }

    private void putEmpty(URI uri, String token) {
        exchange("PUT", String.valueOf(uri), Map.of(), () -> {
            RestClient.RequestBodySpec spec = occRestClient.put().uri(uri);
            if (StringUtils.hasText(token)) {
                spec = spec.header("Authorization", "Bearer " + bearer(token));
            }
            spec.retrieve().toBodilessEntity();
            return "";
        });
    }

    private void delete(URI uri, String token) {
        exchange("DELETE", String.valueOf(uri), Map.of(), () -> {
            RestClient.RequestHeadersSpec<?> spec = occRestClient.delete().uri(uri);
            spec = auth(spec, token);
            spec.retrieve().toBodilessEntity();
            return "";
        });
    }

    private String deleteJson(URI uri, String token) {
        return exchange("DELETE", String.valueOf(uri), Map.of(), () -> {
            RestClient.RequestHeadersSpec<?> spec = occRestClient.delete().uri(uri);
            spec = auth(spec, token);
            String body = spec.retrieve().body(String.class);
            return body == null ? "" : body;
        });
    }

    @FunctionalInterface
    private interface OccExchange {
        String call();
    }

    private String exchange(String method, String url, Object request, OccExchange call) {
        long started = System.nanoTime();
        try {
            String body = call.call();
            OccTraffic.emit(method, url, request, body, 200, ms(started), null);
            return body;
        } catch (RestClientResponseException e) {
            OccTraffic.emit(method, url, request, summarizeOccError(e.getStatusCode().value() + " " + e.getResponseBodyAsString()),
                    e.getStatusCode().value(), ms(started), e.getMessage());
            if (isShopTogetherDisabledResponse(e)) {
                log.debug("OCC {} {} -> Shop Together is disabled", method, redactUrl(url));
            } else {
                log.error("OCC {} {} -> {}", method, redactUrl(url), e.getStatusCode().value());
            }
            throw wrap(e);
        } catch (RestClientException e) {
            OccTraffic.emit(method, url, request, null, 0, ms(started), e.getMessage());
            if (url != null && url.contains("localhost:9002")) {
                log.warn("OCC {} {} failed: {} (local Hybris is not running — use UAT)", method, redactUrl(url), e.getMessage());
            } else {
                log.error("OCC {} {} failed: {}", method, redactUrl(url), e.getMessage());
            }
            throw new CommerceException(e.getMessage(), e);
        }
    }

    private static long ms(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private String redactUrl(String url) {
        return OccTraffic.redactUrl(url);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private RestClient.RequestHeadersSpec<?> auth(RestClient.RequestHeadersSpec spec, String token) {
        if (StringUtils.hasText(token)) {
            return spec.header("Authorization", "Bearer " + bearer(token));
        }
        return spec;
    }

    private JsonNode read(String body) {
        if (!StringUtils.hasText(body)) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(body);
        } catch (Exception e) {
            throw new CommerceException("Not JSON: " + body, e);
        }
    }

    private String occFields(CommerceProperties.Target target, String fields) {
        if (StringUtils.hasText(fields)) {
            return fields.trim();
        }
        if (target != null && StringUtils.hasText(target.getDefaultFields())) {
            return target.getDefaultFields().trim();
        }
        return "FULL";
    }

    private String occLang(CommerceProperties.Target target) {
        if (target != null && StringUtils.hasText(target.getLang())) {
            String value = target.getLang().trim().toLowerCase();
            return value.startsWith("zh") ? "zh" : "en";
        }
        return "en";
    }

    private String occFields(String fields) {
        return occFields(null, fields);
    }

    private String encodeQuery(String value) {
        return urlEncode(value);
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private String encodePath(String value) {
        return encodeQuery(value).replace("+", "%20");
    }

    private static boolean isShopTogetherDisabledResponse(RestClientResponseException exception) {
        String body = exception.getResponseBodyAsString();
        return exception.getStatusCode().value() == 503 && body != null && body.contains("shoptogether.disabled");
    }

    public CommerceException wrap(RestClientResponseException e) {
        String body = e.getResponseBodyAsString();
        String text = StringUtils.hasText(body) ? body : e.getStatusText();
        if (text != null && text.contains("CHECKOUT_ERR_001")) {
            text = text + " (delivery date is before Hybris earliestDeliveryDate — cutoff, holidays, or latest-vs-earliest)";
        }
        return new CommerceException(summarizeOccError(e.getStatusCode().value() + " " + text));
    }
}
