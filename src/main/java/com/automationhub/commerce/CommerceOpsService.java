package com.automationhub.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommerceOpsService {

    private static final long CIAM_CODE_CACHE_MS = 60_000L;

    private final CommerceProperties commerceProperties;
    private final CagCommerceClient client;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Object> ciamLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CachedCiam> ciamByCode = new ConcurrentHashMap<>();

    public List<CommerceTargetResponse> targets() {
        List<CommerceTargetResponse> items = new ArrayList<>();
        commerceProperties.getTargets().forEach((id, target) -> items.add(CommerceTargetResponse.builder()
                .id(id)
                .name(StringUtils.hasText(target.getName()) ? target.getName() : id.toUpperCase())
                .hostBase(target.getHostBase())
                .tokenUrl(target.getTokenUrl())
                .ciamLoginUrl(target.getCiamLoginUrl())
                .preferRedirect(target.getPreferRedirect())
                .site(target.getSite())
                .wechatEnabled(target.isWechatEnabled())
                .build()));
        return items;
    }

    public Map<String, Object> appToken(CommerceRequest request) {
        CommerceProperties.Target used = target(request);
        String token = client.appToken(used);
        return guestSession(request, used, token);
    }

    public Map<String, Object> ciam(CommerceRequest request) {
        if (!StringUtils.hasText(request.getCode())) {
            throw new CommerceException("CIAM auth code is required (same as cagdevsf /login?code=)");
        }
        String code = request.getCode().trim();
        CachedCiam cached = cachedCiam(code);
        if (cached != null) {
            return new LinkedHashMap<>(cached.session);
        }
        Object lock = ciamLocks.computeIfAbsent(code, key -> new Object());
        try {
            synchronized (lock) {
                cached = cachedCiam(code);
                if (cached != null) {
                    return new LinkedHashMap<>(cached.session);
                }
                Map<String, Object> session = exchangeCiam(request, code);
                if (!Boolean.TRUE.equals(session.get("reauth"))) {
                    ciamByCode.put(code, new CachedCiam(session));
                }
                return session;
            }
        } finally {
            ciamLocks.remove(code, lock);
        }
    }

    private Map<String, Object> exchangeCiam(CommerceRequest request, String code) {
        CommerceProperties.Target target = target(request);
        String app;
        try {
            app = appTokenForTarget(request, target);
        } catch (CommerceException exception) {
            log.warn("OCC app token failed before CIAM exchange: {}", exception.getMessage());
            return reauthSession(request, target, exception.getMessage());
        }
        CommerceException hybrisFailure = null;
        try {
            JsonNode raw = client.ciamToken(target, app, code);
            Map<String, Object> hybris = hybrisCiamSession(request, target, raw, app);
            if (hybris != null) {
                return hybris;
            }
            log.warn("Hybris /ciam/token returned no access token, trying OIDC");
        } catch (CommerceException exception) {
            hybrisFailure = exception;
            if (ciamCodeAlreadyUsed(exception.getMessage())) {
                log.warn("Hybris already consumed CIAM code, skipping OIDC: {}", exception.getMessage());
                return reauthSession(request, target, exception.getMessage());
            }
            log.warn("Hybris /ciam/token failed, trying OIDC: {}", exception.getMessage());
        }
        try {
            return oidcCiamSession(request, target, app, code);
        } catch (CommerceException exception) {
            String detail = hybrisFailure == null
                    ? exception.getMessage()
                    : hybrisFailure.getMessage() + " | " + exception.getMessage();
            log.warn("CIAM OIDC failed, clearing session and requesting reauth: {}", detail);
            return reauthSession(request, target, detail);
        }
    }

    private CachedCiam cachedCiam(String code) {
        CachedCiam cached = ciamByCode.get(code);
        if (cached == null) {
            return null;
        }
        if (System.currentTimeMillis() - cached.atMillis > CIAM_CODE_CACHE_MS) {
            ciamByCode.remove(code, cached);
            return null;
        }
        return cached;
    }

    private static boolean ciamCodeAlreadyUsed(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase();
        return lower.contains("invalid_grant")
                || lower.contains("getciamaccesstokenresponsedata")
                || lower.contains("nullpointererror")
                || lower.contains("authorization code")
                || lower.contains("expected a string but was begin_object");
    }

    private Map<String, Object> hybrisCiamSession(CommerceRequest request, CommerceProperties.Target target,
                                                  JsonNode raw, String guestToken) {
        String access = raw.path("ciamAccessTokenResponseData").path("accessToken").asText(null);
        if (!StringUtils.hasText(access)) {
            access = raw.path("access_token").asText(null);
        }
        if (!StringUtils.hasText(access)) {
            return null;
        }
        String uid = raw.path("ciamUID").asText(null);
        if (!StringUtils.hasText(uid)) {
            uid = client.jwtClaim(access, "ciam_uid");
        }
        if (!StringUtils.hasText(uid)) {
            uid = client.jwtClaim(access, "UID");
        }
        String email = client.emailLike(client.firstText(raw, "email", "ciamEmail", "displayUid"));
        if (email == null) {
            email = client.ciamEmailFrom(raw, raw.path("ciamAccessTokenResponseData"), access);
        }
        Map<String, Object> result = sessionIdentity(request, target, access, guestToken, access, uid, email, "hybris-ciam");
        result.put("raw", raw);
        enrichShopperIdentity(result, target, access, uid);
        return result;
    }

    private Map<String, Object> oidcCiamSession(CommerceRequest request, CommerceProperties.Target target,
                                                String appToken, String code) {
        if (!StringUtils.hasText(commerceProperties.getCiamClientSecret())) {
            throw new CommerceException("Hybris /ciam/token failed and CIAM_OIDC_CLIENT_SECRET is not set");
        }
        JsonNode oidc = client.ciamOidcToken(code, target.getPreferRedirect());
        String ciamAccess = oidc.path("access_token").asText(null);
        if (!StringUtils.hasText(ciamAccess)) {
            throw new CommerceException("CIAM OIDC token missing access_token: " + oidc);
        }
        JsonNode userinfo = null;
        try {
            userinfo = client.ciamUserinfo(ciamAccess);
        } catch (CommerceException ignored) {
            // UID often lives on id_token even if userinfo is blocked
        }
        String uid = client.ciamUidFrom(oidc, userinfo);
        if (!StringUtils.hasText(uid)) {
            throw new CommerceException("CIAM login succeeded but UID was not in token/userinfo");
        }
        String email = client.ciamEmailFrom(oidc, userinfo, ciamAccess);
        Map<String, Object> result = sessionIdentity(request, target, appToken, appToken, ciamAccess, uid, email, "ciam-oidc");
        result.put("raw", oidc);
        enrichShopperIdentity(result, target, appToken, uid);
        return result;
    }

    private Map<String, Object> sessionIdentity(CommerceRequest request, CommerceProperties.Target target,
                                                String occToken, String guestToken, String userToken,
                                                String uid, String email, String loginMode) {
        String resolvedUid = StringUtils.hasText(uid) ? uid : "current";
        String clientId = firstNonBlank(client.jwtClientId(occToken), target.getClientId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("env", env(request));
        result.put("channel", OccChannel.fromClientId(clientId));
        result.put("clientId", clientId);
        result.put("token", occToken);
        result.put("guestToken", guestToken);
        result.put("userToken", userToken);
        result.put("userId", resolvedUid);
        result.put("ciamUid", resolvedUid);
        if (StringUtils.hasText(email)) {
            result.put("email", email);
        }
        Long expiresAt = client.jwtEpochMillis(userToken, "exp");
        if (expiresAt != null) {
            result.put("userTokenExpiresAt", expiresAt);
        }
        result.put("hostBase", target.getHostBase());
        result.put("ciamLoginUrl", target.getCiamLoginUrl());
        result.put("preferRedirect", target.getPreferRedirect());
        result.put("loginMode", loginMode);
        return result;
    }

    private void enrichShopperIdentity(Map<String, Object> result, CommerceProperties.Target target,
                                       String occToken, String uid) {
        if (StringUtils.hasText((String) result.get("email"))) {
            return;
        }
        String profileUser = StringUtils.hasText(uid) && !"anonymous".equalsIgnoreCase(uid) ? uid : "current";
        try {
            JsonNode user = client.userProfile(target, occToken, profileUser);
            String email = client.emailLike(client.firstText(user, "displayUid", "email", "uid"));
            if (StringUtils.hasText(email)) {
                result.put("email", email);
            }
            String name = client.firstText(user, "name");
            if (StringUtils.hasText(name)) {
                result.put("name", name);
            }
            String profileUid = client.firstText(user, "uid", "customerId");
            if (StringUtils.hasText(profileUid) && ("current".equals(result.get("ciamUid")) || !StringUtils.hasText(uid))) {
                result.put("userId", profileUid);
                result.put("ciamUid", profileUid);
            }
        } catch (CommerceException ignored) {
            // email/uid already come from CIAM when OCC /users is blocked
        }
    }

    public Map<String, Object> shopperProfile(CommerceRequest request) {
        CommerceProperties.Target target = target(request);
        String occToken = token(request);
        String uid = user(request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("env", env(request));
        result.put("userId", uid);
        result.put("ciamUid", uid);
        result.put("channel", OccChannel.fromClientId(firstNonBlank(client.jwtClientId(occToken), target.getClientId())));
        result.put("clientId", firstNonBlank(client.jwtClientId(occToken), target.getClientId()));
        enrichShopperIdentity(result, target, occToken, uid);
        return result;
    }

    public JsonNode shopperOccProfile(CommerceRequest request) {
        String fields = StringUtils.hasText(request.getFields()) ? request.getFields() : "FULL";
        return client.userProfile(target(request), token(request), user(request), fields);
    }

    public Map<String, Object> sessionFromUserToken(CommerceRequest request) {
        if (request == null || !StringUtils.hasText(request.getToken())) {
            throw new CommerceException("Paste a CIAM/OCC user access token.");
        }
        CommerceProperties.Target target = target(request);
        String occToken = CagCommerceClient.bearer(request.getToken());
        String jwtClient = client.jwtClientId(occToken);
        if (StringUtils.hasText(jwtClient)) {
            target.setClientId(jwtClient);
        }
        String uid = jwtShopperUid(occToken);
        String email = client.emailLike(client.jwtClaim(occToken, "email"));
        if (!StringUtils.hasText(email)) {
            email = client.emailLike(client.jwtClaim(occToken, "preferred_username"));
        }
        if (!StringUtils.hasText(email)) {
            email = client.emailLike(client.jwtClaim(occToken, "user_name"));
        }
        Map<String, Object> result = sessionIdentity(request, target, occToken, occToken, occToken,
                StringUtils.hasText(uid) ? uid : "current", email, "pasted-user-token");
        enrichShopperIdentity(result, target, occToken, String.valueOf(result.get("userId")));
        String userId = String.valueOf(result.getOrDefault("userId", ""));
        if (!StringUtils.hasText(userId) || "anonymous".equalsIgnoreCase(userId) || "current".equalsIgnoreCase(userId)) {
            throw new CommerceException("Token did not resolve a shopper on " + env(request)
                    + ". Paste a user OCC token for this env, not the guest/app token.");
        }
        return result;
    }

    private String jwtShopperUid(String jwt) {
        for (String claim : List.of("user_name", "userId", "uid", "ciam_uid", "sub", "preferred_username")) {
            String value = client.jwtClaim(jwt, claim);
            if (StringUtils.hasText(value) && !"anonymous".equalsIgnoreCase(value)) {
                return value;
            }
        }
        return null;
    }

    private Map<String, Object> reauthSession(CommerceRequest request, CommerceProperties.Target target, String error) {
        String token;
        try {
            token = client.appToken(target);
        } catch (CommerceException exception) {
            token = "";
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("env", env(request));
        result.put("channel", OccChannel.fromClientId(firstNonBlank(client.jwtClientId(token), target.getClientId())));
        result.put("clientId", firstNonBlank(client.jwtClientId(token), target.getClientId()));
        result.put("token", token);
        result.put("guestToken", token);
        result.put("userId", "anonymous");
        result.put("reauth", true);
        result.put("loginMode", "reauth");
        result.put("ciamLoginUrl", target.getCiamLoginUrl());
        result.put("preferRedirect", target.getPreferRedirect());
        result.put("hostBase", target.getHostBase());
        result.put("error", error);
        return result;
    }

    private static final class CachedCiam {
        private final Map<String, Object> session;
        private final long atMillis = System.currentTimeMillis();

        private CachedCiam(Map<String, Object> session) {
            this.session = new LinkedHashMap<>(session);
        }
    }

    public JsonNode search(CommerceRequest request) {
        return withCatalogToken(request, token -> client.search(
                target(request),
                token,
                request.getQuery(),
                request.getPageSize(),
                request.getCurrentPage(),
                fields(request)));
    }

    public JsonNode deals(CommerceRequest request) {
        return withCatalogToken(request, token -> client.deals(
                target(request),
                token,
                request.getTabs(),
                request.getDeliveryType()));
    }

    public JsonNode product(CommerceRequest request) {
        if (!StringUtils.hasText(request.getProductCode())) {
            throw new CommerceException("productCode is required");
        }
        String productCode = request.getProductCode().trim();
        return withCatalogToken(request, token -> {
            CommerceProperties.Target target = target(request);
            try {
                return client.product(target, token, productCode, fields(request));
            } catch (CommerceException exception) {
                if (!OccProductFallback.isClassificationMappingFailure(exception.getMessage())) {
                    throw exception;
                }
                JsonNode recovered = recoverProductAfterClassificationFailure(target, token, productCode);
                if (recovered != null && StringUtils.hasText(recovered.path("code").asText(null))) {
                    log.warn("OCC product {} failed classification mapping; returning search and offer fallback", productCode);
                    return recovered;
                }
                throw exception;
            }
        });
    }

    /**
     * Hybris product detail populates classification features and NPEs when a feature has no
     * class attribute assignment. Search, selected variant, and offer calls skip that mapping.
     */
    private JsonNode recoverProductAfterClassificationFailure(
            CommerceProperties.Target target, String token, String productCode) {
        ObjectNode product = objectMapper.createObjectNode();
        product.put("code", productCode);
        JsonNode searchHit = findExactSearchHit(target, token, productCode);
        if (searchHit != null) {
            copySearchFields(searchHit, product);
        }
        JsonNode selected = findSelectedVariant(target, token, productCode);
        Set<String> variantCodes = new LinkedHashSet<>();
        if (selected != null) {
            addCode(variantCodes, selected.path("selectedVariant").asText(null));
            collectOfferProductCodes(selected.path("offers"), variantCodes);
            copyText(selected, product, "selectedOffer", "selectedVariant", "selectedChannel", "selectedVariantType");
        }
        collectImageProductCodes(product, variantCodes);
        int variantCount = searchHit == null ? 0 : searchHit.path("variantCount").asInt(0);
        if (variantCount > 1) {
            addSiblingVariantCodes(target, token, productCode, variantCount, variantCodes);
        }
        ArrayNode variantOptions = objectMapper.createArrayNode();
        ArrayNode ownOffers = offersOf(findProductOffers(target, token, productCode));
        for (String variantCode : variantCodes) {
            if (!StringUtils.hasText(variantCode) || variantCode.equalsIgnoreCase(productCode)) {
                continue;
            }
            ArrayNode offers = offersOf(findProductOffers(target, token, variantCode));
            if (offers.isEmpty()) {
                continue;
            }
            ObjectNode variant = objectMapper.createObjectNode();
            variant.put("code", variantCode);
            variant.set("offers", offers);
            variant.set("variantOptionQualifiers", variantLabel(variantCode, searchHit));
            variantOptions.add(variant);
        }
        if (!ownOffers.isEmpty()) {
            product.set("offers", ownOffers);
            copyOfferPrice(product, ownOffers.get(0));
        } else if (!variantOptions.isEmpty()) {
            copyOfferPrice(product, variantOptions.get(0).path("offers").path(0));
        }
        if (!variantOptions.isEmpty()) {
            product.set("variantOptions", variantOptions);
        }
        attachGallery(product, searchHit);
        boolean hasOffers = product.path("offers").isArray() && !product.path("offers").isEmpty();
        boolean hasVariants = product.path("variantOptions").isArray() && !product.path("variantOptions").isEmpty();
        if (!hasOffers && !hasVariants && searchHit == null) {
            return objectMapper.nullNode();
        }
        return product;
    }

    private JsonNode findExactSearchHit(CommerceProperties.Target target, String token, String productCode) {
        try {
            JsonNode search = client.search(target, token, productCode, 8, 0, "FULL");
            JsonNode products = search.path("products");
            if (!products.isArray()) {
                return null;
            }
            for (JsonNode hit : products) {
                if (productCode.equalsIgnoreCase(hit.path("code").asText(""))) {
                    return hit;
                }
            }
        } catch (CommerceException exception) {
            log.warn("OCC product fallback search failed for {}: {}", productCode, exception.getMessage());
        }
        return null;
    }

    private boolean searchReturnsBase(CommerceProperties.Target target, String token, String candidate, String baseCode) {
        try {
            JsonNode search = client.search(target, token, candidate, 8, 0, "FULL");
            JsonNode products = search.path("products");
            if (!products.isArray()) {
                return false;
            }
            for (JsonNode hit : products) {
                if (baseCode.equalsIgnoreCase(hit.path("code").asText(""))) {
                    return true;
                }
            }
        } catch (CommerceException exception) {
            log.warn("OCC product fallback sibling search failed for {}: {}", candidate, exception.getMessage());
        }
        return false;
    }

    private JsonNode findSelectedVariant(CommerceProperties.Target target, String token, String productCode) {
        try {
            return client.selectedVariant(target, token, productCode);
        } catch (CommerceException exception) {
            log.warn("OCC selected variant fallback failed for {}: {}", productCode, exception.getMessage());
            return null;
        }
    }

    private JsonNode findProductOffers(CommerceProperties.Target target, String token, String productCode) {
        try {
            return client.productOffers(target, token, productCode);
        } catch (CommerceException exception) {
            log.warn("OCC product offers fallback failed for {}: {}", productCode, exception.getMessage());
            return null;
        }
    }

    private void addSiblingVariantCodes(
            CommerceProperties.Target target,
            String token,
            String productCode,
            int variantCount,
            Set<String> variantCodes) {
        String lower = productCode.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("mp") || lower.length() < 4) {
            return;
        }
        String digits = lower.substring(2);
        if (!digits.chars().allMatch(Character::isDigit)) {
            return;
        }
        long start;
        try {
            start = Long.parseLong(digits);
        } catch (NumberFormatException exception) {
            return;
        }
        int scanLimit = Math.min(48, Math.max(variantCount * 4, 16));
        int found = variantCodes.size();
        for (int offset = 1; offset <= scanLimit && found < variantCount; offset++) {
            String candidate = "mp" + String.format(Locale.ROOT, "%0" + digits.length() + "d", start + offset);
            if (variantCodes.contains(candidate)) {
                found = Math.max(found, variantCodes.size());
                continue;
            }
            if (searchReturnsBase(target, token, candidate, productCode)) {
                variantCodes.add(candidate);
                found = variantCodes.size();
            }
        }
    }

    private static void copySearchFields(JsonNode source, ObjectNode target) {
        String[] fields = {
                "name", "nameInEnglish", "productDisplayName", "manufacturer", "description", "additionalDescription",
                "imageUrl", "exclusive", "promo", "sellingFast", "newProduct", "onlyFewLeft", "from", "eligibleForBcrs",
                "cagGiftWrapping", "potentialPromotionLabels", "price", "originPrice", "categories", "brandCategories",
                "ranking", "sequence", "loveSG", "changi1st", "gstAbsorbed", "variantCount", "variantLabel",
                "featuredProductImages", "inStock"
        };
        for (String field : fields) {
            JsonNode value = source.get(field);
            if (value != null && !value.isNull() && !value.isMissingNode()) {
                target.set(field, value);
            }
        }
        if (!target.hasNonNull("name") && source.hasNonNull("productDisplayName")) {
            target.set("name", source.get("productDisplayName"));
        }
    }

    private static void copyText(JsonNode source, ObjectNode target, String... fields) {
        for (String field : fields) {
            String value = source.path(field).asText(null);
            if (StringUtils.hasText(value)) {
                target.put(field, value);
            }
        }
    }

    private static void addCode(Set<String> codes, String code) {
        if (StringUtils.hasText(code)) {
            codes.add(code.trim().toLowerCase(Locale.ROOT));
        }
    }

    private static void collectOfferProductCodes(JsonNode offers, Set<String> codes) {
        if (offers == null || !offers.isArray()) {
            return;
        }
        for (JsonNode offer : offers) {
            addCode(codes, offer.path("productCode").asText(null));
        }
    }

    private static void collectImageProductCodes(ObjectNode product, Set<String> codes) {
        for (String code : OccProductFallback.productCodesInText(product.path("imageUrl").asText(null))) {
            codes.add(code);
        }
        JsonNode featured = product.get("featuredProductImages");
        if (featured != null && featured.isArray()) {
            for (JsonNode image : featured) {
                String text = image.isTextual() ? image.asText() : image.path("url").asText(null);
                codes.addAll(OccProductFallback.productCodesInText(text));
            }
        }
    }

    private ArrayNode offersOf(JsonNode payload) {
        ArrayNode offers = objectMapper.createArrayNode();
        if (payload == null) {
            return offers;
        }
        JsonNode source = payload.path("offers");
        if (source.isArray()) {
            offers.addAll((ArrayNode) source);
        }
        return offers;
    }

    private ArrayNode variantLabel(String variantCode, JsonNode searchHit) {
        ArrayNode qualifiers = objectMapper.createArrayNode();
        ObjectNode qualifier = objectMapper.createObjectNode();
        String label = searchHit == null ? "" : searchHit.path("variantLabel").asText("");
        if (StringUtils.hasText(label)) {
            qualifier.put("name", label);
        }
        qualifier.put("value", variantCode);
        qualifiers.add(qualifier);
        return qualifiers;
    }

    private static void copyOfferPrice(ObjectNode product, JsonNode offer) {
        if (offer == null || offer.isMissingNode() || offer.isNull()) {
            return;
        }
        if (!product.hasNonNull("price") && offer.hasNonNull("price")) {
            product.set("price", offer.get("price"));
        }
        if (!product.hasNonNull("originPrice") && offer.hasNonNull("originPrice")) {
            product.set("originPrice", offer.get("originPrice"));
        }
    }

    private void attachGallery(ObjectNode product, JsonNode searchHit) {
        if (product.has("images") || !product.hasNonNull("imageUrl")) {
            return;
        }
        ArrayNode images = objectMapper.createArrayNode();
        ObjectNode primary = objectMapper.createObjectNode();
        primary.put("url", product.path("imageUrl").asText());
        primary.put("imageType", "PRIMARY");
        images.add(primary);
        JsonNode featured = searchHit == null ? null : searchHit.get("featuredProductImages");
        if (featured != null && featured.isArray()) {
            for (JsonNode image : featured) {
                String url = image.isTextual() ? image.asText() : image.path("url").asText(null);
                if (StringUtils.hasText(url)) {
                    ObjectNode extra = objectMapper.createObjectNode();
                    extra.put("url", url);
                    images.add(extra);
                }
            }
        }
        product.set("images", images);
    }

    public JsonNode createCart(CommerceRequest request) {
        JsonNode cart = withOccToken(request, token ->
                client.createCart(target(request), token, user(request), request.getReferenceGuid()));
        return cartPayload(request, cart);
    }

    public JsonNode getCart(CommerceRequest request) {
        try {
            JsonNode cart = withOccToken(request, token ->
                    client.getCart(target(request), token, user(request), requestedCart(request)));
            return cartPayload(request, cart);
        } catch (CommerceException exception) {
            if (!client.isCartNotFound(exception) || client.anonymousUser(user(request))) {
                throw exception;
            }
            JsonNode cart = restoreRegisteredCart(request, true);
            return cartPayload(request, cart);
        }
    }

    public JsonNode addEntry(CommerceRequest request) {
        if (!StringUtils.hasText(request.getProductCode())) {
            throw new CommerceException("offer code is required (Postman codes=offer_xxxxx, not MP JSON)");
        }
        long qty = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        String cartId = cartIdForCheckout(request);
        try {
            return withBagCount(request, stampCartId(client.addEntry(
                    target(request),
                    token(request),
                    user(request),
                    cartId,
                    request.getProductCode().trim(),
                    qty,
                    request.getCheckoutType(),
                    request.getPwpCode()), cartId, null));
        } catch (CommerceException exception) {
            if (travelModeCartError(exception)) {
                String switched = openLinkedCart(request, cartId);
                return withBagCount(request, stampCartId(client.addEntry(
                        target(request),
                        token(request),
                        user(request),
                        switched,
                        request.getProductCode().trim(),
                        qty,
                        request.getCheckoutType(),
                        request.getPwpCode()), switched, null));
            }
            if (!client.isCartNotFound(exception)) {
                throw exception;
            }
            JsonNode cart = restoreRegisteredCart(request, true);
            String fresh = client.cartIdForUser(cart, user(request));
            if (!StringUtils.hasText(fresh)) {
                throw exception;
            }
            request.setCartId(fresh);
            return withBagCount(request, stampCartId(client.addEntry(
                    target(request),
                    token(request),
                    user(request),
                    fresh,
                    request.getProductCode().trim(),
                    qty,
                    request.getCheckoutType(),
                    request.getPwpCode()), fresh, cart));
        }
    }

    public JsonNode patchQty(CommerceRequest request) {
        if (request.getEntryNumber() == null) {
            throw new CommerceException("entryNumber is required");
        }
        long qty = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        return withBagCount(request, client.patchQty(target(request), token(request), user(request), cart(request), request.getEntryNumber(), qty));
    }

    public JsonNode removeEntry(CommerceRequest request) {
        if (request.getEntryNumber() == null) {
            throw new CommerceException("entryNumber is required");
        }
        client.removeEntry(target(request), token(request), user(request), cart(request), request.getEntryNumber());
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode checkCartEntries(CommerceRequest request) {
        return withBagCount(request, stampCartId(client.checkCartEntries(
                target(request), token(request), user(request), cart(request), selectedEntries(request)), cart(request), null));
    }

    public JsonNode uncheckCartEntries(CommerceRequest request) {
        return withBagCount(request, stampCartId(client.uncheckCartEntries(
                target(request), token(request), user(request), cart(request), selectedEntries(request)), cart(request), null));
    }

    public JsonNode removeWishlistEntries(CommerceRequest request) {
        return withBagCount(request, stampCartId(client.removeWishlistEntries(
                target(request), token(request), user(request), cart(request), selectedEntries(request)), cart(request), null));
    }

    public JsonNode updateWishlistQty(CommerceRequest request) {
        if (!StringUtils.hasText(request.getProductCode())) {
            throw new CommerceException("offerId is required");
        }
        if (!StringUtils.hasText(request.getCheckoutType())) {
            throw new CommerceException("checkoutType is required");
        }
        long qty = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        return withBagCount(request, stampCartId(client.updateWishlistQty(
                target(request),
                token(request),
                user(request),
                cart(request),
                request.getProductCode().trim(),
                request.getCheckoutType().trim(),
                request.getPwpCode(),
                qty,
                request.getOddEntry()), cart(request), null));
    }

    public JsonNode voucherDeals(CommerceRequest request) {
        return withOccToken(request, token ->
                client.voucherDeals(
                        target(request),
                        token,
                        user(request),
                        cart(request),
                        request.getPageSize(),
                        request.getCurrentPage()));
    }

    public JsonNode applyVoucher(CommerceRequest request) {
        if (!StringUtils.hasText(request.getVoucherId())) {
            throw new CommerceException("voucherId is required");
        }
        return withOccToken(request, token -> {
            client.applyVoucher(
                    target(request),
                    token,
                    user(request),
                    cart(request),
                    request.getVoucherId().trim(),
                    Boolean.TRUE.equals(request.getVoucherWallet()));
            return cartPayload(request, client.getCart(target(request), token, user(request), cart(request)));
        });
    }

    public JsonNode deleteVoucher(CommerceRequest request) {
        if (!StringUtils.hasText(request.getVoucherId())) {
            throw new CommerceException("voucherId is required");
        }
        client.deleteVoucher(
                target(request),
                token(request),
                user(request),
                cart(request),
                request.getVoucherId().trim(),
                Boolean.TRUE.equals(request.getVoucherWallet()));
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode rewardDetails(CommerceRequest request) {
        return client.rewardDetails(target(request), token(request), user(request), cart(request));
    }

    public JsonNode applyRewardPoints(CommerceRequest request) {
        if (request.getRedemptionValue() == null || request.getRedemptionValue() <= 0) {
            throw new CommerceException("redemptionValue in SGD is required");
        }
        client.applyRewardPoints(
                target(request),
                token(request),
                user(request),
                cart(request),
                request.getRedemptionValue(),
                request.getRedemptionCycle());
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode resetRewardPoints(CommerceRequest request) {
        client.resetRewardPoints(target(request), token(request), user(request), cart(request));
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode applySkyTrax(CommerceRequest request) {
        if (request.getRedemptionValue() == null || request.getRedemptionValue() <= 0) {
            throw new CommerceException("redemptionValue in SGD is required");
        }
        client.applySkyTrax(target(request), token(request), user(request), cart(request), request.getRedemptionValue());
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode resetSkyTrax(CommerceRequest request) {
        client.resetSkyTrax(target(request), token(request), user(request), cart(request));
        return cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode redeemSkyTrax(CommerceRequest request) {
        JsonNode redeemed = client.redeemSkyTrax(target(request), token(request), user(request), cart(request));
        requireOccOk(redeemed, "redeemSkyTraxVoucher");
        return redeemed != null && (redeemed.has("guid") || redeemed.has("code") || redeemed.has("entries"))
                ? withBagCount(request, redeemed)
                : cartPayload(request, client.getCart(target(request), token(request), user(request), cart(request)));
    }

    public JsonNode shopTogetherEnable(CommerceRequest request) {
        return client.shopTogetherEnable(target(request), token(request), user(request));
    }

    public JsonNode shopTogetherHasList(CommerceRequest request) {
        return client.shopTogetherHasList(target(request), token(request), user(request));
    }

    public JsonNode shopTogetherHomepage(CommerceRequest request) {
        if (shopTogetherBuyer(request)) {
            return client.shopTogetherBuyerHomepage(target(request), token(request), user(request));
        }
        try {
            return client.shopTogetherHomepage(target(request), token(request), user(request));
        } catch (CommerceException exception) {
            return client.shopTogetherBuyerHomepage(target(request), token(request), user(request));
        }
    }

    public JsonNode shopTogetherEdit(CommerceRequest request) {
        return client.shopTogetherEdit(target(request), token(request), user(request));
    }

    public JsonNode shopTogetherPreLanding(CommerceRequest request) {
        String listCode = shopTogetherListCode(request);
        if (!StringUtils.hasText(listCode)) {
            throw new CommerceException("listCode is required (OCC pre-landing ?code=)");
        }
        return client.shopTogetherPreLanding(target(request), token(request), user(request), listCode);
    }

    public JsonNode updateShopTogether(CommerceRequest request) {
        JsonNode updated = client.updateShopTogether(target(request), token(request), user(request), shopTogetherCreateBody(request, false));
        requireShopTogetherOk(updated, "weshop/update");
        return updated;
    }

    public JsonNode deleteShopTogether(CommerceRequest request) {
        JsonNode deleted = emptyIfBlank(client.deleteShopTogether(target(request), token(request), user(request)));
        if (deleted.isObject() && deleted.size() > 0) {
            requireShopTogetherOk(deleted, "weshop/delete");
        }
        return deleted;
    }

    public JsonNode joinShopTogether(CommerceRequest request) {
        String listCode = shopTogetherListCode(request);
        if (!StringUtils.hasText(listCode)) {
            throw new CommerceException("listCode is required (OCC buyer/join ?code=)");
        }
        JsonNode joined = client.joinShopTogether(target(request), token(request), user(request), listCode);
        requireShopTogetherOk(joined, "weshop/buyer/join");
        return joined;
    }

    public JsonNode leaveShopTogether(CommerceRequest request) {
        JsonNode left = client.leaveShopTogether(target(request), token(request), user(request));
        requireShopTogetherOk(left, "weshop/buyer/leave");
        return left;
    }

    public JsonNode removeShopTogetherBuyers(CommerceRequest request) {
        String buyers = firstText(request.getBuyers(), request.getListCode());
        if (!StringUtils.hasText(buyers)) {
            throw new CommerceException("buyers is required");
        }
        JsonNode removed = emptyIfBlank(client.removeShopTogetherBuyers(target(request), token(request), user(request), buyers));
        if (removed.isObject() && removed.size() > 0) {
            requireShopTogetherOk(removed, "weshop/remove");
        }
        return removed;
    }

    public JsonNode shopTogetherCart(CommerceRequest request) {
        if (shopTogetherBuyer(request)) {
            return client.shopTogetherBuyerCart(target(request), token(request), user(request));
        }
        String cartId = weShopShopperCartId(request);
        JsonNode shopper = null;
        try {
            shopper = client.shopTogetherShopperCart(target(request), token(request), user(request), cartId);
            if (hasCartLines(shopper)) {
                return stampCartId(shopper, cartId, shopper);
            }
        } catch (CommerceException exception) {
            log.warn("OCC weshop/shopper cart failed for {}: {}", cartId, exception.getMessage());
        }
        if (StringUtils.hasText(cartId) && !"current".equalsIgnoreCase(cartId)) {
            try {
                JsonNode direct = client.getCart(target(request), token(request), user(request), cartId);
                if (hasCartLines(direct)) {
                    return stampCartId(direct, cartId, direct);
                }
            } catch (CommerceException exception) {
                log.warn("OCC GET WeShop cart {} failed: {}", cartId, exception.getMessage());
            }
        }
        if (shopper != null) {
            return stampCartId(shopper, cartId, shopper);
        }
        return client.shopTogetherBuyerCart(target(request), token(request), user(request));
    }

    public JsonNode shopTogetherCount(CommerceRequest request) {
        if (shopTogetherBuyer(request)) {
            return client.shopTogetherBuyerCount(target(request), token(request), user(request));
        }
        return client.shopTogetherShopperCount(target(request), token(request), user(request), weShopShopperCartId(request));
    }

    public JsonNode addShopTogetherEntry(CommerceRequest request) {
        String offer = firstText(request.getProductCode(), request.getOfferCode());
        if (!StringUtils.hasText(offer)) {
            throw new CommerceException("offer code is required for ShopTogether add");
        }
        long qty = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        String checkoutType = StringUtils.hasText(request.getCheckoutType()) ? request.getCheckoutType() : "DEPARTURE";
        JsonNode added = shopTogetherBuyer(request)
                ? client.addShopTogetherBuyerEntry(target(request), token(request), user(request), offer.trim(), qty, checkoutType)
                : client.addShopTogetherShopperEntry(target(request), token(request), user(request),
                "current", offer.trim(), qty, checkoutType);
        requireShopTogetherOk(added, shopTogetherBuyer(request) ? "weshop/buyer/entries" : "weshop/shopper/entries");
        return added;
    }

    public JsonNode removeShopTogetherEntry(CommerceRequest request) {
        String offer = firstText(request.getOfferCode(), request.getProductCode());
        if (!StringUtils.hasText(offer)) {
            throw new CommerceException("offerCode is required");
        }
        if (shopTogetherBuyer(request)) {
            return emptyIfBlank(client.removeShopTogetherBuyerEntry(target(request), token(request), user(request), offer.trim()));
        }
        if (!StringUtils.hasText(request.getWeShopCartCode())) {
            throw new CommerceException("weShopCartCode is required for staff remove");
        }
        return emptyIfBlank(client.removeShopTogetherShopperEntry(target(request), token(request), user(request),
                weShopShopperCartId(request), request.getWeShopCartCode().trim(), offer.trim()));
    }

    public JsonNode updateShopTogetherEntry(CommerceRequest request) {
        String offer = firstText(request.getOfferCode(), request.getProductCode());
        long qty = request.getQuantity() == null || request.getQuantity() < 1 ? 1 : request.getQuantity();
        if (shopTogetherBuyer(request)) {
            if (!StringUtils.hasText(offer)) {
                throw new CommerceException("offer code is required");
            }
            JsonNode updated = client.updateShopTogetherBuyerEntry(target(request), token(request), user(request), offer.trim(), qty);
            requireShopTogetherOk(updated, "weshop/buyer/update-entries");
            return updated;
        }
        if (request.getEntryNumber() == null) {
            throw new CommerceException("entryNumber is required for staff qty update");
        }
        JsonNode updated = client.updateShopTogetherShopperEntry(target(request), token(request), user(request),
                weShopShopperCartId(request), request.getEntryNumber(), qty,
                offer == null ? "" : offer, firstText(request.getBuyers(), user(request)));
        requireShopTogetherOk(updated, "weshop/shopper/entries");
        return updated;
    }

    public JsonNode checkShopTogether(CommerceRequest request) {
        if (shopTogetherBuyer(request)) {
            String offers = firstText(request.getOfferCode(), request.getProductCode());
            if (!StringUtils.hasText(offers)) {
                throw new CommerceException("offerCodes is required");
            }
            return client.checkShopTogetherBuyer(target(request), token(request), user(request), offers);
        }
        if (!StringUtils.hasText(request.getWeShopCartCode())) {
            throw new CommerceException("weShopCartCode is required");
        }
        return client.checkShopTogetherShopper(target(request), token(request), user(request),
                weShopShopperCartId(request), request.getWeShopCartCode().trim());
    }

    public JsonNode uncheckShopTogether(CommerceRequest request) {
        if (shopTogetherBuyer(request)) {
            String offers = firstText(request.getOfferCode(), request.getProductCode());
            if (!StringUtils.hasText(offers)) {
                throw new CommerceException("offerCodes is required");
            }
            return client.uncheckShopTogetherBuyer(target(request), token(request), user(request), offers);
        }
        if (!StringUtils.hasText(request.getWeShopCartCode())) {
            throw new CommerceException("weShopCartCode is required");
        }
        return client.uncheckShopTogetherShopper(target(request), token(request), user(request),
                weShopShopperCartId(request), request.getWeShopCartCode().trim());
    }

    public JsonNode lockShopTogether(CommerceRequest request) {
        JsonNode locked = client.lockShopTogether(target(request), token(request), user(request), weShopShopperCartId(request));
        requireShopTogetherOk(locked, "weshop/shopper/lock");
        return locked;
    }

    public JsonNode removeShopTogetherOos(CommerceRequest request) {
        String offers = firstText(request.getOfferCode(), request.getProductCode());
        if (!StringUtils.hasText(offers)) {
            throw new CommerceException("offerCodes is required");
        }
        return client.removeShopTogetherOos(target(request), token(request), user(request),
                weShopShopperCartId(request), offers);
    }

    public JsonNode shareShopTogetherFinalPrice(CommerceRequest request) {
        if (!StringUtils.hasText(request.getBuyers())) {
            throw new CommerceException("buyers is required");
        }
        JsonNode sent = client.shareShopTogetherFinalPrice(target(request), token(request), user(request),
                weShopShopperCartId(request), request.getBuyers().trim());
        requireShopTogetherOk(sent, "weshop/share/finalprice");
        return sent;
    }

    public JsonNode createShopTogether(CommerceRequest request) {
        Map<String, Object> body = shopTogetherCreateBody(request, true);
        boolean campaign = Boolean.TRUE.equals(request.getCampaign())
                || Boolean.TRUE.equals(body.get("campaign"));
        JsonNode created = client.createShopTogether(target(request), token(request), user(request), body, campaign);
        requireShopTogetherOk(created, campaign ? "weshop/campaign/create" : "weshop/create");
        ObjectNode out = objectMapper.createObjectNode();
        if (created != null && created.isObject()) {
            out.setAll((ObjectNode) created);
        }
        try {
            out.set("homepage", client.shopTogetherHomepage(target(request), token(request), user(request)));
        } catch (RuntimeException ignored) {
            // list URL is optional after create
        }
        return out;
    }

    private Map<String, Object> shopTogetherCreateBody(CommerceRequest request, boolean requireDeadline) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (request.getPayload() != null) {
            body.putAll(request.getPayload());
        }
        Object name = body.get("name");
        if (name == null || !StringUtils.hasText(String.valueOf(name))) {
            throw new CommerceException("List name is required");
        }
        Object collectionPoint = body.get("collectionPoint");
        if (collectionPoint == null || !StringUtils.hasText(String.valueOf(collectionPoint))) {
            throw new CommerceException("Collection point is required");
        }
        Object expiryDate = body.get("expiryDate");
        if (requireDeadline && (expiryDate == null || !StringUtils.hasText(String.valueOf(expiryDate)))) {
            throw new CommerceException("Order deadline is required");
        }
        body.putIfAbsent("brands", List.of());
        body.putIfAbsent("merchants", List.of());
        body.putIfAbsent("staffPrice", Boolean.FALSE);
        body.putIfAbsent("salePrice", Boolean.FALSE);
        body.remove("campaign");
        return body;
    }

    private boolean shopTogetherBuyer(CommerceRequest request) {
        return request != null && "buyer".equalsIgnoreCase(request.getShopTogetherRole());
    }

    private String shopTogetherListCode(CommerceRequest request) {
        if (request == null) {
            return null;
        }
        if (StringUtils.hasText(request.getListCode())) {
            return request.getListCode().trim();
        }
        if (request.getPayload() != null && request.getPayload().get("code") != null) {
            return String.valueOf(request.getPayload().get("code")).trim();
        }
        return null;
    }

    private String requestedCartOrCurrent(CommerceRequest request) {
        try {
            return requestedCart(request);
        } catch (CommerceException exception) {
            return "current";
        }
    }

    /**
     * OCC {@code /carts/{id}/weshop/shopper} binds the session cart from {@code cartId}.
     * The regular TR/NT bag has {@code shopTogether == null} and Hybris NPEs. Use the
     * {@code *_SHOPTOGETHER} bag from {@code getAllTotalUnitCount}, else {@code current}.
     */
    private static boolean hasCartLines(JsonNode cart) {
        if (cart == null || cart.isNull() || !cart.isObject()) {
            return false;
        }
        if (cart.path("entries").isArray() && cart.get("entries").size() > 0) {
            return true;
        }
        if (cart.path("cartGroups").isArray() && cart.get("cartGroups").size() > 0) {
            return true;
        }
        return cart.path("totalUnitCount").asInt(0) > 0 || cart.path("totalItems").asInt(0) > 0;
    }

    private String weShopShopperCartId(CommerceRequest request) {
        String probe = requestedCartOrCurrent(request);
        try {
            JsonNode counts = client.getAllTotalUnitCount(target(request), token(request), user(request), probe);
            if (StringUtils.hasText(request.getCartId())) {
                OccCartUnitCount.Bag match = OccCartUnitCount.bagForCartId(counts, request.getCartId().trim());
                if (match != null && match.shopTogether() && StringUtils.hasText(match.cartId())) {
                    return match.cartId();
                }
            }
            OccCartUnitCount.Bag together = OccCartUnitCount.firstShopTogether(counts);
            if (together != null && StringUtils.hasText(together.cartId())) {
                return together.cartId();
            }
        } catch (RuntimeException ignored) {
            // fall through to current
        }
        return "current";
    }

    private static String firstText(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private JsonNode emptyIfBlank(JsonNode node) {
        return node == null || node.isMissingNode() || (node.isTextual() && !StringUtils.hasText(node.asText()))
                ? objectMapper.createObjectNode()
                : node;
    }

    private void requireShopTogetherOk(JsonNode node, String action) {
        if (node == null || node.isNull() || node.isMissingNode() || (node.isObject() && node.size() == 0)) {
            return;
        }
        requireOccOk(node, action);
        String status = node.path("status").asText("");
        if (StringUtils.hasText(status) && !"SUCCESS".equalsIgnoreCase(status) && !"OK".equalsIgnoreCase(status)) {
            String message = node.path("message").asText(action + " failed");
            throw new CommerceException(message);
        }
    }

    private void requireOccOk(JsonNode node, String action) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return;
        }
        if (node.has("errors") && node.get("errors").isArray() && node.get("errors").size() > 0) {
            throw new CommerceException(action + " failed: " + node.get("errors"));
        }
        String status = node.path("status").asText("");
        if (StringUtils.hasText(status)
                && ("FAILURE".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status) || "ERROR".equalsIgnoreCase(status))) {
            String detail = node.path("message").asText(node.path("error").asText(node.path("respDesc").asText("")));
            throw new CommerceException(action + " " + status + (StringUtils.hasText(detail) ? " " + detail : ""));
        }
        if (node.path("error").isTextual() && StringUtils.hasText(node.path("error").asText())) {
            throw new CommerceException(action + " failed: " + node.path("error").asText());
        }
    }

    public JsonNode deliveryOptions(CommerceRequest request) {
        return client.deliveryOptions(target(request), token(request), user(request), cart(request));
    }

    public JsonNode createDeliveryAddress(CommerceRequest request) {
        return client.createDeliveryAddress(target(request), token(request), user(request), cart(request), request);
    }

    public JsonNode saveHomeDelivery(CommerceRequest request) {
        JsonNode options = client.deliveryOptions(target(request), token(request), user(request), cart(request));
        JsonNode address = client.assignOrCreateDeliveryAddress(
                target(request), token(request), user(request), cart(request), request, null);
        String addressId = address.path("id").asText(null);
        if (!StringUtils.hasText(addressId)) {
            throw new CommerceException("Delivery address created without id: " + address);
        }
        Map<String, Object> incoming = new LinkedHashMap<>();
        incoming.put("addressId", addressId);
        Map<String, Object> body = normalizeSaveDelivery(incoming, options);
        return client.saveDelivery(target(request), token(request), user(request), cart(request), body);
    }

    public JsonNode validateCart(CommerceRequest request) {
        return client.validateCart(target(request), token(request), user(request), cart(request));
    }

    private List<Map<String, Object>> shippingOptionsFrom(JsonNode options) {
        List<Map<String, Object>> shipping = new ArrayList<>();
        JsonNode list = options.path("shippingOptions");
        if (!list.isArray()) {
            return shipping;
        }
        for (JsonNode option : list) {
            String shippingCode = nodeCode(option.path("code"));
            if (!StringUtils.hasText(shippingCode)) {
                continue;
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            for (JsonNode delivery : deliveryNodes(option)) {
                String date = occDate(delivery.path("earliestDeliveryDate").asText(null));
                if (!StringUtils.hasText(date)) {
                    date = occDate(delivery.path("latestDeliveryDate").asText(null));
                }
                String detailCode = nodeCode(delivery.path("code"));
                if (!StringUtils.hasText(date) || !StringUtils.hasText(detailCode)) {
                    continue;
                }
                detail.put("code", detailCode);
                detail.put("deliveryDate", date);
                String slot = firstActiveSlot(delivery);
                if (StringUtils.hasText(slot)) {
                    detail.put("deliverySlot", slot);
                }
                break;
            }
            if (!detail.containsKey("code")) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", shippingCode);
            row.put("deliveryDetail", detail);
            shipping.add(row);
        }
        return shipping;
    }

    public JsonNode saveDelivery(CommerceRequest request) {
        if (request.getDelivery() == null || request.getDelivery().isEmpty()) {
            throw new CommerceException("delivery payload is required");
        }
        Map<String, Object> incoming = request.getDelivery();
        applyDeliveryAddressFields(request, incoming);
        JsonNode cartAddress = client.assignOrCreateDeliveryAddress(
                target(request), token(request), user(request), cart(request), request, text(incoming.get("addressId")));
        String cartAddressId = cartAddress.path("id").asText(null);
        if (!StringUtils.hasText(cartAddressId)) {
            throw new CommerceException("Cart delivery address created without id: " + cartAddress);
        }
        incoming.put("addressId", cartAddressId);
        JsonNode live = client.deliveryOptions(target(request), token(request), user(request), cart(request));
        Map<String, Object> body = normalizeSaveDelivery(incoming, live);
        return client.saveDelivery(target(request), token(request), user(request), cart(request), body);
    }

    private void applyDeliveryAddressFields(CommerceRequest request, Map<String, Object> incoming) {
        if (!StringUtils.hasText(request.getFirstName())) {
            request.setFirstName(text(incoming.get("firstName")));
        }
        if (!StringUtils.hasText(request.getLastName())) {
            request.setLastName(text(incoming.get("lastName")));
        }
        if (!StringUtils.hasText(request.getLine1())) {
            request.setLine1(text(incoming.get("line1")));
        }
        if (!StringUtils.hasText(request.getLine2())) {
            request.setLine2(text(incoming.get("line2")));
        }
        if (!StringUtils.hasText(request.getTown())) {
            request.setTown(text(incoming.get("town")));
        }
        if (!StringUtils.hasText(request.getPostalCode())) {
            request.setPostalCode(text(incoming.get("postalCode")));
        }
        if (!StringUtils.hasText(request.getPhone())) {
            request.setPhone(text(incoming.get("phone")));
        }
    }

    public JsonNode saveCollection(CommerceRequest request) {
        Map<String, Object> incoming = request.getCollection() == null ? Map.of() : request.getCollection();
        JsonNode live = client.deliveryOptions(target(request), token(request), user(request), cart(request));
        Map<String, Object> body = normalizeSaveLandside(incoming, live, request);
        JsonNode saved = client.saveCollection(target(request), token(request), user(request), cart(request), body);
        String message = saved.path("message").asText("");
        if (message.toLowerCase().contains("internal server error") || saved.has("errors")) {
            throw new CommerceException("saveLandsideDeliveryInfo failed: " + saved + " payload=" + body);
        }
        return saved;
    }

    public JsonNode searchFlights(CommerceRequest request) {
        return client.searchFlights(
                target(request),
                token(request),
                request.getFlightType(),
                request.getFlightNumber(),
                request.getFormattedDate());
    }

    public JsonNode saveFlight(CommerceRequest request) {
        if (!StringUtils.hasText(request.getFlightNumber()) || !StringUtils.hasText(request.getFlightType())) {
            throw new CommerceException("flightNumber and flightType are required");
        }
        return client.saveFlight(
                target(request),
                token(request),
                user(request),
                cart(request),
                request.getFlightNumber().trim(),
                request.getScheduledTime(),
                request.getFlightType().trim(),
                request.getFormattedDate());
    }

    public JsonNode addresses(CommerceRequest request) {
        return client.addresses(target(request), token(request), user(request));
    }

    public JsonNode preparePayment(CommerceRequest request) {
        if (!StringUtils.hasText(request.getEncryptedValue()) && !"creditcard".equalsIgnoreCase(blankTo(request.getPaymentType(), "creditcard"))) {
            // non-card modes (alipay etc) only need paymentType
        }
        if ("creditcard".equalsIgnoreCase(blankTo(request.getPaymentType(), "creditcard"))
                && !StringUtils.hasText(request.getEncryptedValue())) {
            throw new CommerceException("Card PAN cannot be sent in clear. Encrypt with My2c2p JS first, then POST encryptedValue (same as cagdevsf checkout.js).");
        }
        LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        put(form, "encryptedValue", request.getEncryptedValue());
        put(form, "maskedCardNumber", request.getMaskedCardNumber());
        put(form, "expMonthCardInfo", request.getExpMonthCardInfo());
        put(form, "expYearCardInfo", request.getExpYearCardInfo());
        form.add("paymentType", blankTo(request.getPaymentType(), "creditcard"));
        form.add("storeCard", SavedCardSupport.storeCardFlag(request.getStoreCard()));
        put(form, "storeCardUniqueID", request.getStoreCardUniqueID());
        form.add("isIPP", blankTo(request.getIsIPP(), "N"));
        put(form, "cardHolderName", request.getCardHolderName());
        put(form, "lang", blankTo(request.getLang(), "en"));
        if (!"creditcard".equalsIgnoreCase(blankTo(request.getPaymentType(), "creditcard"))) {
            form.add("v3n6h1l5", blankTo(request.getV3n6h1l5(), "false"));
        }
        return client.preparePayment(target(request), token(request), user(request), cart(request), form);
    }

    public JsonNode savedCards(CommerceRequest request) {
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode cards = result.putArray("savedCards");
        if (client.anonymousUser(user(request))) {
            return result;
        }
        List<Map<String, Object>> savedCards;
        try {
            savedCards = SavedCardSupport.fromPaymentDetails(
                    client.savedPaymentDetails(target(request), token(request), user(request)));
        } catch (CommerceException detailsFailure) {
            log.warn("Saved cards from paymentdetails unavailable: {}", detailsFailure.getMessage());
            JsonNode page = client.paymentPageDetails(target(request), token(request), user(request));
            savedCards = SavedCardSupport.fromPaymentPage(page);
        }
        for (Map<String, Object> card : savedCards) {
            cards.add(objectMapper.valueToTree(card));
        }
        return result;
    }

    public JsonNode removeSavedCard(CommerceRequest request) {
        if (!StringUtils.hasText(request.getPaymentDetailsId())
                || !request.getPaymentDetailsId().trim().matches("[A-Za-z0-9_-]+")) {
            throw new CommerceException("paymentDetailsId is required");
        }
        if (client.anonymousUser(user(request))) {
            throw new CommerceException("CIAM login is required to remove a saved card");
        }
        client.removePaymentDetails(
                target(request), token(request), user(request), request.getPaymentDetailsId().trim());
        return savedCards(request);
    }

    public JsonNode messageRelay(CommerceRequest request) {
        if (!StringUtils.hasText(request.getInvoiceId())) {
            throw new CommerceException("invoiceId is required (2C2P paymentResponse.invoiceNo)");
        }
        return client.messageRelay(request.getInvoiceId().trim());
    }

    public JsonNode placeOrder(CommerceRequest request) {
        return client.placeOrder(target(request), token(request), user(request), cart(request));
    }

    public JsonNode backEndPlaceOrder(CommerceRequest request) {
        if (request.getPayload() == null || request.getPayload().isEmpty()) {
            throw new CommerceException("2C2P callback payload is required (same AWS messageRelay body cagdevsf posts to backEndPlaceOrder)");
        }
        return client.backEndPlaceOrder(target(request), request.getToken(), request.getPayload());
    }

    public JsonNode frontEndValidate(CommerceRequest request) {
        return client.frontEndValidate(target(request), token(request), user(request), cart(request), request.getPaymentResponse());
    }

    public JsonNode checkOrder(CommerceRequest request) {
        return client.checkOrder(target(request), token(request), user(request), cart(request));
    }

    public JsonNode orders(CommerceRequest request) {
        return client.orders(target(request), token(request), user(request));
    }

    public JsonNode activeOrders(CommerceRequest request) {
        return client.activeOrders(target(request), token(request), user(request));
    }

    public JsonNode recentOrders(CommerceRequest request) {
        return client.orders(target(request), token(request), user(request), 1, "BASIC");
    }

    public JsonNode order(CommerceRequest request) {
        if (!StringUtils.hasText(request.getOrderCode())) {
            throw new CommerceException("orderCode is required");
        }
        return client.order(target(request), token(request), user(request), request.getOrderCode().trim(),
                StringUtils.hasText(request.getFields()) ? request.getFields() : "FULL");
    }

    public JsonNode cancelOrder(CommerceRequest request) {
        if (!StringUtils.hasText(request.getOrderCode())) {
            throw new CommerceException("orderCode is required");
        }
        return client.cancelOrder(
                target(request),
                token(request),
                user(request),
                request.getOrderCode().trim(),
                request.getReason());
    }

    public JsonNode middlewareCancel(CommerceRequest request) {
        if (request.getPayload() == null || request.getPayload().isEmpty()) {
            throw new CommerceException("middleware /orders/cancel body is required (entityRef, entityStatus, attributes.cancelReason)");
        }
        CommerceProperties.Target target = target(request);
        return client.middlewareCancel(target, client.appToken(target), request.getPayload());
    }

    public JsonNode middlewareRevise(CommerceRequest request) {
        if (request.getPayload() == null || request.getPayload().isEmpty()) {
            throw new CommerceException("middleware /orders/reviseorder body is required (entityRef, attributes.revisedItems)");
        }
        CommerceProperties.Target target = target(request);
        return client.middlewareRevise(target, client.appToken(target), request.getPayload());
    }

    /**
     * OCC {@code POST /middleware/orders/createmiraklorder}. Auth is the OCC
     * trusted client ({@code client_credentials} / {@code cag_trusted_client}),
     * not the shopper CIAM token. Works with or without a logged-in user.
     */
    public JsonNode createMiraklOrder(CommerceRequest request) {
        Map<String, Object> body = createMiraklOrderBody(request.getPayload());
        CommerceProperties.Target target = target(request);
        return client.middlewareCreateMiraklOrder(target, client.appToken(target), body);
    }

    private Map<String, Object> createMiraklOrderBody(Map<String, Object> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            throw new CommerceException("Paste the local middleware mock JSON or set entityId + rootEntityRef");
        }
        String entityId = firstPayloadText(incoming, "entityId", "entity_id");
        String rootEntityRef = firstPayloadText(incoming, "rootEntityRef", "root_entity_ref", "entityRef", "consignmentCode");
        if (!StringUtils.hasText(entityId) || !StringUtils.hasText(rootEntityRef)) {
            throw new CommerceException("Hybris createmiraklorder only uses entityId (Fluent fulfilment id) and rootEntityRef (consignment code)");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("entityId", entityId.trim());
        body.put("rootEntityRef", rootEntityRef.trim());
        return body;
    }

    private String firstPayloadText(Map<String, Object> incoming, String... keys) {
        for (String key : keys) {
            Object value = incoming.get(key);
            if (value != null && StringUtils.hasText(String.valueOf(value)) && !"null".equals(String.valueOf(value))) {
                return String.valueOf(value).trim();
            }
        }
        return "";
    }

    /**
     * Hybris identifies ISC vs WECHAT from the OAuth client on the bearer token.
     * Host/site stay the same; only client_id / client_secret change.
     */
    private CommerceProperties.Target target(CommerceRequest request) {
        CommerceProperties.Target copy = copyTarget(commerceProperties.require(env(request)), request);
        String channel = channel(request);
        if ("wechat".equals(channel)) {
            CommerceProperties.Target src = commerceProperties.require(env(request));
            if (!src.isWechatEnabled()) {
                throw new CommerceException("WECHAT channel is not available on " + env(request) + " — use ISC");
            }
            if (!StringUtils.hasText(src.getWechatClientId())) {
                throw new CommerceException("WECHAT client id is not configured for " + env(request));
            }
            copy.setClientId(src.getWechatClientId());
            copy.setClientSecret(src.getWechatClientSecret());
        }
        if (request != null && StringUtils.hasText(request.getClientId())) {
            copy.setClientId(request.getClientId());
        }
        if (request != null && StringUtils.hasText(request.getClientSecret())) {
            copy.setClientSecret(request.getClientSecret());
        }
        return copy;
    }

    private CommerceProperties.Target copyTarget(CommerceProperties.Target src, CommerceRequest request) {
        CommerceProperties.Target copy = new CommerceProperties.Target();
        copy.setName(src.getName());
        copy.setHostBase(src.getHostBase());
        copy.setTokenUrl(src.getTokenUrl());
        copy.setClientId(src.getClientId());
        copy.setClientSecret(src.getClientSecret());
        copy.setWechatEnabled(src.isWechatEnabled());
        copy.setWechatClientId(src.getWechatClientId());
        copy.setWechatClientSecret(src.getWechatClientSecret());
        copy.setWechatTokenUrl(src.getWechatTokenUrl());
        copy.setCiamLoginUrl(src.getCiamLoginUrl());
        copy.setPreferRedirect(src.getPreferRedirect());
        copy.setSite(src.getSite());
        copy.setWsPath(src.getWsPath());
        copy.setDefaultFields(fields(request));
        copy.setLang(lang(request));
        return copy;
    }

    private Map<String, Object> guestSession(CommerceRequest request, CommerceProperties.Target used, String token) {
        String clientId = firstNonBlank(client.jwtClientId(token), used.getClientId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("env", env(request));
        result.put("channel", OccChannel.fromClientId(clientId));
        result.put("clientId", clientId);
        result.put("token", token);
        result.put("guestToken", token);
        result.put("userId", "anonymous");
        result.put("hostBase", used.getHostBase());
        result.put("ciamLoginUrl", used.getCiamLoginUrl());
        result.put("preferRedirect", used.getPreferRedirect());
        return result;
    }

    private String appTokenForTarget(CommerceRequest request, CommerceProperties.Target target) {
        String inbound = request == null ? "" : CagCommerceClient.bearer(request.getToken());
        if (CagCommerceClient.looksLikeJwt(inbound)) {
            String inboundClient = firstNonBlank(client.jwtClientId(inbound), request.getClientId());
            if (!StringUtils.hasText(inboundClient)
                    || OccChannel.fromClientId(inboundClient).equals(OccChannel.fromClientId(target.getClientId()))) {
                return inbound;
            }
            log.warn("Ignoring inbound OCC token from client {} — selected channel uses {}",
                    inboundClient, target.getClientId());
        } else if (StringUtils.hasText(inbound)) {
            log.warn("Ignoring inbound OCC token — not a JWT (length {})", inbound.length());
        }
        return client.appToken(target);
    }

    private String channel(CommerceRequest request) {
        if (request != null && StringUtils.hasText(request.getToken())) {
            String jwtClient = client.jwtClientId(request.getToken());
            if (StringUtils.hasText(jwtClient)) {
                return OccChannel.fromClientId(jwtClient);
            }
        }
        return OccChannel.normalize(request == null ? null : request.getChannel());
    }

    private String fields(CommerceRequest request) {
        return request != null && StringUtils.hasText(request.getFields()) ? request.getFields().trim() : "FULL";
    }

    private String lang(CommerceRequest request) {
        if (request != null && StringUtils.hasText(request.getLang())) {
            String value = request.getLang().trim().toLowerCase();
            return value.startsWith("zh") ? "zh" : "en";
        }
        return "wechat".equals(channel(request)) ? "zh" : "en";
    }

    private String env(CommerceRequest request) {
        return request != null && StringUtils.hasText(request.getEnv()) ? request.getEnv().trim().toLowerCase() : "uat";
    }

    private String token(CommerceRequest request) {
        String current = request == null ? "" : CagCommerceClient.bearer(request.getToken());
        if (CagCommerceClient.looksLikeJwt(current)) {
            return current;
        }
        if (client.anonymousUser(user(request))) {
            String fresh = client.appToken(target(request));
            if (request != null) {
                request.setToken(fresh);
            }
            log.warn("OCC anonymous token missing or malformed, minted {} token", target(request).getClientId());
            return fresh;
        }
        throw new CommerceException("OCC token missing. Call /api/commerce/token first (cagdevsf app token).");
    }

    private JsonNode withOccToken(CommerceRequest request, java.util.function.Function<String, JsonNode> call) {
        try {
            return call.apply(token(request));
        } catch (CommerceException ex) {
            if (!isOccAuthFailure(ex) || !client.anonymousUser(user(request))) {
                throw ex;
            }
            CommerceProperties.Target used = target(request);
            log.warn("OCC anonymous token rejected, retrying with {} token: {}", used.getClientId(), ex.getMessage());
            String fresh = client.appToken(used);
            if (request != null) {
                request.setToken(fresh);
            }
            return call.apply(fresh);
        }
    }

    private JsonNode withCatalogToken(CommerceRequest request, java.util.function.Function<String, JsonNode> call) {
        CommerceProperties.Target target = target(request);
        String current = request != null ? CagCommerceClient.bearer(request.getToken()) : "";
        try {
            if (!CagCommerceClient.looksLikeJwt(current)) {
                current = client.appToken(target);
                if (request != null) {
                    request.setToken(current);
                }
            }
            return call.apply(current);
        } catch (CommerceException ex) {
            if (!isOccAuthFailure(ex)) {
                throw ex;
            }
            log.warn("OCC catalog token rejected, retrying with {} token: {}", target.getClientId(), ex.getMessage());
            String fresh = client.appToken(target);
            if (request != null) {
                request.setToken(fresh);
            }
            return call.apply(fresh);
        }
    }

    private static boolean isOccAuthFailure(CommerceException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        return message.contains("401")
                || message.contains("invalid_token")
                || message.contains("Malformed token")
                || message.contains("Invalid access token")
                || message.contains("invalid_grant");
    }

    private String user(CommerceRequest request) {
        return request != null && StringUtils.hasText(request.getUserId()) ? request.getUserId() : "anonymous";
    }

    private String requestedCart(CommerceRequest request) {
        if (request != null && StringUtils.hasText(request.getCartId())) {
            return request.getCartId().trim();
        }
        if (!client.anonymousUser(user(request))) {
            return "current";
        }
        throw new CommerceException("cartId is required");
    }

    private String cart(CommerceRequest request) {
        return resolveCartId(request, true);
    }

    private List<Map<String, Object>> selectedEntries(CommerceRequest request) {
        List<Map<String, Object>> raw = request.getSelectedEntries();
        if (raw == null || raw.isEmpty()) {
            throw new CommerceException("selectedEntries is required");
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            if (row == null || !StringUtils.hasText(text(row.get("offerId")))) {
                throw new CommerceException("selectedEntries.offerId is required");
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("offerId", text(row.get("offerId")));
            item.put("checkoutType", text(row.get("checkoutType")));
            item.put("pwpCode", text(row.get("pwpCode")));
            item.put("oddEntry", boolFlag(row.get("oddEntry")));
            item.put("staffExclusive", boolFlag(row.get("staffExclusive")));
            out.add(item);
        }
        return out;
    }

    private static boolean boolFlag(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        return value != null && "true".equalsIgnoreCase(String.valueOf(value).trim());
    }

    private String resolveCartId(CommerceRequest request, boolean createIfMissing) {
        String userId = user(request);
        String cartId = request != null && StringUtils.hasText(request.getCartId()) ? request.getCartId().trim() : null;
        if (client.anonymousUser(userId)) {
            if (StringUtils.hasText(cartId)) {
                return cartId;
            }
            if (!createIfMissing) {
                throw new CommerceException("cartId is required");
            }
            JsonNode created = client.createCart(target(request), token(request), userId);
            String createdId = client.cartIdForUser(created, userId);
            if (!StringUtils.hasText(createdId)) {
                throw new CommerceException("OCC create cart returned no cart id");
            }
            request.setCartId(createdId);
            return createdId;
        }
        if (StringUtils.hasText(cartId) && !"current".equalsIgnoreCase(cartId)) {
            return cartId;
        }
        JsonNode cart = restoreRegisteredCart(request, createIfMissing);
        String resolved = client.cartIdForUser(cart, userId);
        if (!StringUtils.hasText(resolved)) {
            resolved = "current";
        }
        request.setCartId(resolved);
        return resolved;
    }

    private JsonNode restoreRegisteredCart(CommerceRequest request, boolean createIfMissing) {
        try {
            return client.getCart(target(request), token(request), user(request), "current");
        } catch (CommerceException exception) {
            if (!client.isCartNotFound(exception) || !createIfMissing) {
                throw exception;
            }
            return client.createCart(target(request), token(request), user(request));
        }
    }

    private JsonNode cartPayload(CommerceRequest request, JsonNode cart) {
        String requested = request.getCartId();
        String cartId = StringUtils.hasText(requested) && !"current".equalsIgnoreCase(requested.trim())
                ? requested.trim()
                : client.cartIdForUser(cart, user(request));
        if (!StringUtils.hasText(cartId)) {
            cartId = requested;
        }
        return withBagCount(request, stampCartId(cart, cartId, cart));
    }

    private JsonNode withBagCount(CommerceRequest request, JsonNode cart) {
        if (!(cart instanceof ObjectNode node)) {
            return cart;
        }
        String cartId = node.path("cartId").asText("");
        if (!StringUtils.hasText(cartId)) {
            cartId = request.getCartId();
        }
        if (!StringUtils.hasText(cartId)) {
            return cart;
        }
        try {
            JsonNode counts = client.getAllTotalUnitCount(target(request), token(request), user(request), cartId);
            node.put("allTotalUnitCount", OccCartUnitCount.of(counts, cartId));
            node.set("multiCarts", multiCartsNode(counts));
        } catch (RuntimeException exception) {
            log.warn("OCC getAllTotalUnitCount failed: {}", exception.getMessage());
        }
        return cart;
    }

    private JsonNode multiCartsNode(JsonNode counts) {
        com.fasterxml.jackson.databind.node.ArrayNode array = objectMapper.createArrayNode();
        for (OccCartUnitCount.Bag bag : OccCartUnitCount.bags(counts)) {
            ObjectNode row = objectMapper.createObjectNode();
            row.put("type", bag.type() == null ? "" : bag.type());
            row.put("cartId", bag.cartId() == null ? "" : bag.cartId());
            row.put("count", bag.count());
            row.put("shopTogether", bag.shopTogether());
            row.put("travelMode", bag.travelMode());
            array.add(row);
        }
        return array;
    }

    private String cartIdForCheckout(CommerceRequest request) {
        String cartId = resolveCartId(request, true);
        String wanted = OccTravelMode.ofCheckout(request.getCheckoutType());
        if (!StringUtils.hasText(wanted)) {
            return cartId;
        }
        try {
            JsonNode counts = client.getAllTotalUnitCount(target(request), token(request), user(request), cartId);
            OccCartUnitCount.Bag match = OccCartUnitCount.bagForMode(counts, wanted, false);
            if (match != null && StringUtils.hasText(match.cartId())) {
                request.setCartId(match.cartId());
                return match.cartId();
            }
            JsonNode current = client.getCart(target(request), token(request), user(request), cartId);
            String currentMode = OccTravelMode.ofCart(current);
            if (!StringUtils.hasText(currentMode) || wanted.equals(currentMode)) {
                return cartId;
            }
            return openLinkedCart(request, cartId);
        } catch (RuntimeException exception) {
            log.warn("Could not resolve {} cart for add-to-cart: {}", wanted, exception.getMessage());
            return cartId;
        }
    }

    private String openLinkedCart(CommerceRequest request, String currentCartId) {
        // POST ?referenceGuid= is anonymous dual-cart link OR login merge of a guest cart.
        // Logged-in CIAM carts are not anonymous — passing their guid throws "Cart is not anonymous".
        String referenceGuid = null;
        if (client.anonymousUser(user(request))) {
            referenceGuid = currentCartId;
            try {
                JsonNode current = client.getCart(target(request), token(request), user(request), currentCartId);
                String fromCart = current.path("guid").asText("");
                if (StringUtils.hasText(fromCart)) {
                    referenceGuid = fromCart;
                }
            } catch (RuntimeException exception) {
                log.warn("Could not read cart guid before creating linked cart: {}", exception.getMessage());
            }
        }
        JsonNode created = client.createCart(target(request), token(request), user(request), referenceGuid);
        String createdId = client.cartIdForUser(created, user(request));
        if (!StringUtils.hasText(createdId)) {
            throw new CommerceException("OCC create cart returned no cart id for the other travel mode");
        }
        request.setCartId(createdId);
        return createdId;
    }

    private static boolean travelModeCartError(CommerceException exception) {
        String message = exception.getMessage();
        return message != null && (message.contains("TRAVELLER_CART_ERROR")
                || message.contains("NONTRAVELLER_CART_ERROR")
                || message.contains("CHANGICONNECT_CART_ERROR"));
    }

    private JsonNode stampCartId(JsonNode payload, String cartId, JsonNode cart) {
        ObjectNode node;
        if (payload instanceof ObjectNode objectNode) {
            node = objectNode;
        } else {
            node = objectMapper.createObjectNode();
            if (payload != null) {
                node.set("result", payload);
            }
        }
        if (StringUtils.hasText(cartId)) {
            node.put("cartId", cartId);
        }
        if (cart != null) {
            if (cart.hasNonNull("code")) {
                node.put("code", cart.path("code").asText());
            }
            if (cart.hasNonNull("guid")) {
                node.put("guid", cart.path("guid").asText());
            }
        } else if (StringUtils.hasText(cartId) && !node.hasNonNull("code")) {
            node.put("code", cartId);
        }
        return node;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> normalizeSaveDelivery(Map<String, Object> incoming, JsonNode liveOptions) {
        Map<String, Object> body = new LinkedHashMap<>();
        String addressId = text(incoming.get("addressId"));
        if (StringUtils.hasText(addressId)) {
            body.put("addressId", addressId);
        }
        List<Map<String, Object>> requested = new ArrayList<>();
        Object rawOptions = incoming.get("shippingOptions");
        if (rawOptions instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    requested.add(asMap(map));
                }
            }
        }
        List<Map<String, Object>> fromLive = shippingOptionsFrom(liveOptions);
        List<Map<String, Object>> matched = new ArrayList<>();
        for (Map<String, Object> req : requested) {
            Map<String, Object> option = matchShippingOption(req, liveOptions);
            if (option != null) {
                matched.add(option);
            }
        }
        List<Map<String, Object>> shipping = OccDeliveryPayloads.unionShippingOptions(matched, fromLive);
        if (shipping.isEmpty()) {
            throw new CommerceException("No OCC shipping option matched getDeliveryOptions. "
                    + "Need CagShippingMode.code plus nested deliveryDetail {code, deliveryDate} for every live shipping mode. Available="
                    + availableShippingSummary(liveOptions));
        }
        body.put("shippingOptions", shipping);
        return body;
    }

    private Map<String, Object> matchShippingOption(Map<String, Object> req, JsonNode liveOptions) {
        String reqCode = text(req.get("code"));
        Map<String, Object> reqDetail = asMap(req.get("deliveryDetail"));
        if (reqDetail.isEmpty()) {
            Object nested = req.get("deliveryDetails");
            if (nested instanceof List<?> details && !details.isEmpty() && details.get(0) instanceof Map<?, ?> first) {
                reqDetail = asMap(first);
            }
        }
        String detailCode = text(reqDetail.get("code"));
        String date = occDate(text(reqDetail.get("deliveryDate")));
        String slot = text(reqDetail.get("deliverySlot"));

        JsonNode list = liveOptions.path("shippingOptions");
        if (!list.isArray()) {
            return null;
        }
        JsonNode matchedOption = null;
        JsonNode matchedDetail = null;
        for (JsonNode option : list) {
            String optionCode = nodeCode(option.path("code"));
            boolean optionMatch = StringUtils.hasText(reqCode) && reqCode.equals(optionCode);
            JsonNode detail = null;
            for (JsonNode candidate : deliveryNodes(option)) {
                String candidateCode = nodeCode(candidate.path("code"));
                if (StringUtils.hasText(detailCode) && detailCode.equals(candidateCode)) {
                    detail = candidate;
                    break;
                }
                if (StringUtils.hasText(reqCode) && reqCode.equals(candidateCode)) {
                    detail = candidate;
                    break;
                }
            }
            if (detail == null && optionMatch) {
                List<JsonNode> nodes = deliveryNodes(option);
                for (JsonNode candidate : nodes) {
                    if (candidate.path("preselect").asBoolean(false)) {
                        detail = candidate;
                        break;
                    }
                }
                if (detail == null && !nodes.isEmpty()) {
                    detail = nodes.get(0);
                }
            }
            if (detail != null) {
                matchedOption = option;
                matchedDetail = detail;
                if (optionMatch || nodeCode(detail.path("code")).equals(detailCode)) {
                    break;
                }
            }
        }
        if (matchedOption == null || matchedDetail == null) {
            return null;
        }
        String shippingCode = nodeCode(matchedOption.path("code"));
        String modeCode = nodeCode(matchedDetail.path("code"));
        if (!StringUtils.hasText(slot)) {
            slot = firstActiveSlot(matchedDetail);
        }
        date = saveDeliveryDate(date, matchedDetail, StringUtils.hasText(slot));
        if (!StringUtils.hasText(shippingCode) || !StringUtils.hasText(modeCode) || !StringUtils.hasText(date)) {
            return null;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("code", modeCode);
        detail.put("deliveryDate", date);
        if (StringUtils.hasText(slot)) {
            detail.put("deliverySlot", slot);
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("code", shippingCode);
        row.put("deliveryDetail", detail);
        return row;
    }

    private String saveDeliveryDate(String incoming, JsonNode matchedDetail, boolean hasSlot) {
        String earliest = occDate(matchedDetail.path("earliestDeliveryDate").asText(null));
        String latest = occDate(matchedDetail.path("latestDeliveryDate").asText(null));
        if (!hasSlot) {
            if (StringUtils.hasText(earliest)) {
                return earliest;
            }
            if (StringUtils.hasText(incoming)) {
                return incoming;
            }
            return latest;
        }
        String date = StringUtils.hasText(incoming) ? incoming : earliest;
        if (!StringUtils.hasText(date)) {
            date = latest;
        }
        if (StringUtils.hasText(earliest) && StringUtils.hasText(date) && date.compareTo(earliest) < 0) {
            return earliest;
        }
        return date;
    }

    private List<JsonNode> deliveryNodes(JsonNode option) {
        List<JsonNode> nodes = new ArrayList<>();
        JsonNode list = option.path("deliveryDetails");
        if (list.isArray()) {
            list.forEach(nodes::add);
        }
        JsonNode one = option.path("deliveryDetail");
        if (!one.isMissingNode() && !one.isNull() && nodes.isEmpty()) {
            nodes.add(one);
        }
        return nodes;
    }

    private Map<String, Object> normalizeSaveLandside(Map<String, Object> incoming, JsonNode live, CommerceRequest request) {
        JsonNode details = live.path("collectionDetails");
        if (!details.isArray() || details.isEmpty()) {
            throw new CommerceException("getDeliveryOptions returned no collectionDetails for landside. "
                    + "Call GET .../carts/{cartId}/getDeliveryOptions first. Available=" + collectionSummary(live));
        }
        String wanted = text(incoming.get("code"));
        JsonNode point = matchCollectionPoint(details, wanted);
        String code = nodeCode(point.path("code"));
        if (!StringUtils.hasText(code)) {
            throw new CommerceException("collectionDetails entry has no code: " + point);
        }
        String liveDate = occDate(point.path("earliestCollectionDate").asText(null));
        String date = StringUtils.hasText(liveDate) ? liveDate : occDate(text(incoming.get("collectionDate")));
        if (!StringUtils.hasText(date)) {
            throw new CommerceException("No landside collectionDate on getDeliveryOptions collectionDetails");
        }
        String slot = matchCollectionSlot(point, text(incoming.get("collectionSlot")));
        if (!StringUtils.hasText(slot)) {
            throw new CommerceException("No availableCollectionSlots on " + code);
        }
        String phone = firstNonBlank(
                text(incoming.get("contactNumber")),
                request.getPhone(),
                "81212447");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("collectionDate", occDate(date));
        body.put("collectionSlot", slot);
        body.put("contactNumber", phone);
        return body;
    }

    private JsonNode matchCollectionPoint(JsonNode details, String wanted) {
        if (StringUtils.hasText(wanted)) {
            String needle = wanted.trim().toLowerCase();
            for (JsonNode point : details) {
                String code = nodeCode(point.path("code")).toLowerCase();
                String name = point.path("name").asText("").toLowerCase();
                if (code.equals(needle) || name.equals(needle) || code.contains(needle) || name.contains(needle)) {
                    return point;
                }
            }
        }
        return details.get(0);
    }

    private String matchCollectionSlot(JsonNode point, String wanted) {
        JsonNode slots = point.path("availableCollectionSlots");
        if (!slots.isArray() || slots.isEmpty()) {
            throw new CommerceException("No availableCollectionSlots on getDeliveryOptions for "
                    + nodeCode(point.path("code")));
        }
        if (StringUtils.hasText(wanted)) {
            String needle = wanted.trim().toLowerCase();
            for (JsonNode slot : slots) {
                if (!slot.path("active").asBoolean(true)) {
                    continue;
                }
                String code = nodeCode(slot.path("code"));
                String start = slot.path("slotStartTime").asText("").trim();
                String end = slot.path("slotEndTime").asText("").trim();
                String label = (start + " - " + end).trim().toLowerCase();
                String compact = (start + "-" + end).replace(" ", "").toLowerCase();
                if (needle.equalsIgnoreCase(code) || needle.equals(label) || needle.equals(compact)) {
                    return code;
                }
            }
        }
        for (JsonNode slot : slots) {
            if (slot.path("active").asBoolean(true) && StringUtils.hasText(nodeCode(slot.path("code")))) {
                return nodeCode(slot.path("code"));
            }
        }
        return nodeCode(slots.get(0).path("code"));
    }

    private String collectionSummary(JsonNode liveOptions) {
        List<String> rows = new ArrayList<>();
        JsonNode list = liveOptions.path("collectionDetails");
        if (list.isArray()) {
            for (JsonNode point : list) {
                List<String> slots = new ArrayList<>();
                JsonNode available = point.path("availableCollectionSlots");
                if (available.isArray()) {
                    available.forEach(slot -> slots.add(nodeCode(slot.path("code"))));
                }
                rows.add(nodeCode(point.path("code")) + " date=" + occDate(point.path("earliestCollectionDate").asText(null))
                        + " slots=" + slots);
            }
        }
        return rows.toString();
    }

    private String availableShippingSummary(JsonNode liveOptions) {
        List<String> rows = new ArrayList<>();
        JsonNode list = liveOptions.path("shippingOptions");
        if (list.isArray()) {
            for (JsonNode option : list) {
                List<String> details = new ArrayList<>();
                for (JsonNode detail : deliveryNodes(option)) {
                    details.add(nodeCode(detail.path("code")));
                }
                rows.add(nodeCode(option.path("code")) + "->" + details);
            }
        }
        return rows.toString();
    }

    private String nodeCode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isTextual() || node.isNumber() || node.isBoolean()) {
            return node.asText("").trim();
        }
        if (node.isObject()) {
            return nodeCode(node.get("code"));
        }
        return "";
    }

    private String occDate(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() >= 19 && trimmed.charAt(10) == 'T') {
            return trimmed.substring(0, 19);
        }
        if (trimmed.length() == 16 && trimmed.charAt(10) == 'T') {
            return trimmed + ":00";
        }
        if (trimmed.length() >= 10 && trimmed.charAt(4) == '-') {
            return trimmed.substring(0, 10) + "T00:00:00";
        }
        return trimmed.length() > 19 ? trimmed.substring(0, 19) : trimmed;
    }

    private String firstActiveSlot(JsonNode detail) {
        JsonNode slots = detail.path("availableDeliverySlots");
        if (!slots.isArray()) {
            return "";
        }
        for (JsonNode slot : slots) {
            if (slot.path("active").asBoolean(false) && StringUtils.hasText(slot.path("code").asText(null))) {
                return slot.path("code").asText();
            }
        }
        for (JsonNode slot : slots) {
            if (StringUtils.hasText(slot.path("code").asText(null))) {
                return slot.path("code").asText();
            }
        }
        return "";
    }

    private Map<String, Object> asMap(Object value) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nested) -> copy.put(String.valueOf(key), nested));
        }
        return copy;
    }

    private String text(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Map<?, ?> map) {
            Object code = map.get("code");
            if (code != null && !(code instanceof Map)) {
                return String.valueOf(code).trim();
            }
            Object iso = map.get("isocode");
            return iso == null ? "" : String.valueOf(iso).trim();
        }
        String text = String.valueOf(value).trim();
        return "null".equals(text) ? "" : text;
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

    private String blankTo(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }

    private void put(LinkedMultiValueMap<String, String> form, String key, String value) {
        if (StringUtils.hasText(value)) {
            form.add(key, value);
        }
    }
}
