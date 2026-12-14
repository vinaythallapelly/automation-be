package com.automationhub.commerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/commerce")
@RequiredArgsConstructor
public class CommerceController {

    private final CommerceOpsService commerceOpsService;
    private final CommerceCiamPlaywrightService commerceCiamPlaywrightService;
    private final ObjectMapper objectMapper;

    @GetMapping("/targets")
    public List<CommerceTargetResponse> targets() {
        return commerceOpsService.targets();
    }

    @PostMapping("/token")
    public Map<String, Object> token(@RequestBody(required = false) CommerceRequest request) {
        return commerceOpsService.appToken(request == null ? new CommerceRequest() : request);
    }

    @PostMapping("/ciam")
    public Map<String, Object> ciam(@RequestBody CommerceRequest request) {
        return commerceOpsService.ciam(request);
    }

    /** Place-order style: Playwright CIAM email/password → OCC user session. */
    @PostMapping("/ciam-playwright-login")
    public Map<String, Object> ciamPlaywrightLogin(@RequestBody CommerceCiamPlaywrightRequest request) {
        return commerceCiamPlaywrightService.login(request == null ? new CommerceCiamPlaywrightRequest() : request);
    }

    @PostMapping("/me")
    public Map<String, Object> me(@RequestBody CommerceRequest request) {
        return commerceOpsService.shopperProfile(request);
    }

    @PostMapping("/profile")
    public Object profile(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopperOccProfile(request));
    }

    @PostMapping("/session-from-token")
    public Map<String, Object> sessionFromToken(@RequestBody CommerceRequest request) {
        return commerceOpsService.sessionFromUserToken(request);
    }

    @PostMapping("/search")
    public Object search(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.search(request));
    }

    @PostMapping("/deals")
    public Object deals(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.deals(request == null ? new CommerceRequest() : request));
    }

    @PostMapping("/products")
    public Object product(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.product(request));
    }

    @PostMapping("/carts")
    public Object createCart(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.createCart(request));
    }

    @PostMapping("/carts/get")
    public Object getCart(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.getCart(request));
    }

    @PostMapping("/carts/entries")
    public Object addEntry(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.addEntry(request));
    }

    @PostMapping("/carts/entries/qty")
    public Object patchQty(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.patchQty(request));
    }

    @PostMapping("/carts/entries/remove")
    public Object removeEntry(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeEntry(request));
    }

    @PostMapping("/carts/entries/check")
    public Object checkCartEntries(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.checkCartEntries(request));
    }

    @PostMapping("/carts/entries/uncheck")
    public Object uncheckCartEntries(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.uncheckCartEntries(request));
    }

    @PostMapping("/carts/entries/wishlist/remove")
    public Object removeWishlistEntries(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeWishlistEntries(request));
    }

    @PostMapping("/carts/entries/wishlist/qty")
    public Object updateWishlistQty(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.updateWishlistQty(request));
    }

    @PostMapping("/carts/voucherdeals")
    public Object voucherDeals(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.voucherDeals(request));
    }

    @PostMapping("/carts/vouchers")
    public Object voucher(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.applyVoucher(request));
    }

    @PostMapping("/carts/vouchers/remove")
    public Object deleteVoucher(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.deleteVoucher(request));
    }

    @PostMapping("/carts/rewards")
    public Object rewards(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.rewardDetails(request));
    }

    @PostMapping("/carts/rewards/cr")
    public Object applyCr(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.applyRewardPoints(request));
    }

    @PostMapping("/carts/rewards/cr/reset")
    public Object resetCr(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.resetRewardPoints(request));
    }

    @PostMapping("/carts/rewards/evs")
    public Object applyEvs(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.applySkyTrax(request));
    }

    @PostMapping("/carts/rewards/evs/reset")
    public Object resetEvs(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.resetSkyTrax(request));
    }

    @PostMapping("/carts/rewards/evs/redeem")
    public Object redeemEvs(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.redeemSkyTrax(request));
    }

    @PostMapping("/carts/delivery")
    public Object delivery(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.deliveryOptions(request));
    }

    @PostMapping("/carts/address")
    public Object createAddress(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.createDeliveryAddress(request));
    }

    @PostMapping("/carts/delivery/home")
    public Object saveHomeDelivery(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.saveHomeDelivery(request));
    }

    @PostMapping("/carts/validate")
    public Object validateCart(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.validateCart(request));
    }

    @PostMapping("/carts/delivery/save")
    public Object saveDelivery(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.saveDelivery(request));
    }

    @PostMapping("/carts/collection/save")
    public Object saveCollection(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.saveCollection(request));
    }

    @PostMapping("/flights/search")
    public Object searchFlights(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.searchFlights(request));
    }

    @PostMapping("/flights/save")
    public Object saveFlight(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.saveFlight(request));
    }

    @PostMapping("/addresses")
    public Object addresses(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.addresses(request));
    }

    @PostMapping("/payment/prepare")
    public Object preparePayment(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.preparePayment(request));
    }

    @PostMapping("/payment/saved-cards")
    public Object savedCards(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.savedCards(request));
    }

    @PostMapping("/payment/saved-cards/remove")
    public Object removeSavedCard(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeSavedCard(request));
    }

    @PostMapping("/payment/relay")
    public Object messageRelay(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.messageRelay(request));
    }

    @PostMapping("/orders/place")
    public Object placeOrder(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.placeOrder(request));
    }

    @PostMapping("/orders/backend")
    public Object backEndPlaceOrder(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.backEndPlaceOrder(request));
    }

    @PostMapping("/orders/validate")
    public Object frontEndValidate(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.frontEndValidate(request));
    }

    @PostMapping("/orders/check")
    public Object checkOrder(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.checkOrder(request));
    }

    @PostMapping({"/active-orders", "/orders/active"})
    public Object activeOrders(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.activeOrders(request));
    }

    @PostMapping("/orders")
    public Object orders(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.orders(request));
    }

    @PostMapping("/orders/detail")
    public Object order(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.order(request));
    }

    @PostMapping("/orders/cancel")
    public Object cancel(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.cancelOrder(request));
    }

    @PostMapping("/orders/middleware/cancel")
    public Object middlewareCancel(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.middlewareCancel(request));
    }

    @PostMapping("/orders/middleware/revise")
    public Object middlewareRevise(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.middlewareRevise(request));
    }

    /** OCC createmiraklorder uses trusted-client auth, not shopper CIAM. Login optional. */
    @PostMapping("/orders/middleware/createmirakl")
    public Object createMiraklOrder(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.createMiraklOrder(request));
    }

    @PostMapping("/weshop/enable")
    public Object shopTogetherEnable(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherEnable(request));
    }

    @PostMapping("/weshop/has")
    public Object shopTogetherHasList(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherHasList(request));
    }

    @PostMapping("/weshop/homepage")
    public Object shopTogetherHomepage(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherHomepage(request));
    }

    @PostMapping("/weshop/create")
    public Object createShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.createShopTogether(request));
    }

    @PostMapping("/weshop/edit")
    public Object shopTogetherEdit(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherEdit(request));
    }

    @PostMapping("/weshop/pre-landing")
    public Object shopTogetherPreLanding(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherPreLanding(request));
    }

    @PostMapping("/weshop/update")
    public Object updateShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.updateShopTogether(request));
    }

    @PostMapping("/weshop/delete")
    public Object deleteShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.deleteShopTogether(request));
    }

    @PostMapping("/weshop/join")
    public Object joinShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.joinShopTogether(request));
    }

    @PostMapping("/weshop/leave")
    public Object leaveShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.leaveShopTogether(request));
    }

    @PostMapping("/weshop/buyers/remove")
    public Object removeShopTogetherBuyers(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeShopTogetherBuyers(request));
    }

    @PostMapping("/weshop/cart")
    public Object shopTogetherCart(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherCart(request));
    }

    @PostMapping("/weshop/count")
    public Object shopTogetherCount(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shopTogetherCount(request));
    }

    @PostMapping("/weshop/entries")
    public Object addShopTogetherEntry(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.addShopTogetherEntry(request));
    }

    @PostMapping("/weshop/entries/remove")
    public Object removeShopTogetherEntry(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeShopTogetherEntry(request));
    }

    @PostMapping("/weshop/entries/qty")
    public Object updateShopTogetherEntry(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.updateShopTogetherEntry(request));
    }

    @PostMapping("/weshop/check")
    public Object checkShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.checkShopTogether(request));
    }

    @PostMapping("/weshop/uncheck")
    public Object uncheckShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.uncheckShopTogether(request));
    }

    @PostMapping("/weshop/lock")
    public Object lockShopTogether(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.lockShopTogether(request));
    }

    @PostMapping("/weshop/oos/remove")
    public Object removeShopTogetherOos(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.removeShopTogetherOos(request));
    }

    @PostMapping("/weshop/final-price")
    public Object shareShopTogetherFinalPrice(@RequestBody CommerceRequest request) {
        return json(commerceOpsService.shareShopTogetherFinalPrice(request));
    }

    @ExceptionHandler({CommerceException.class, RestClientException.class})
    public ResponseEntity<Map<String, String>> onCommerce(Exception exception) {
        String message = String.valueOf(exception.getMessage());
        if (message.contains("shoptogether.disabled")) {
            log.warn("commerce API skipped Shop Together because it is disabled");
        } else if (message.contains("localhost:9002") || message.contains("HTTP connect timed out")
                || message.contains("I/O error on POST request")) {
            log.warn("commerce API failed: {}", message);
        } else {
            log.error("commerce API failed: {}", message, exception);
        }
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", String.valueOf(exception.getMessage())));
    }

    /**
     * Spring Boot 4 HTTP uses Jackson 3. Returning a Jackson 2 {@link JsonNode} serializes
     * bean getters ({@code nodeType}, {@code object}, …) instead of OCC {@code products}.
     */
    private Object json(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, Object.class);
    }
}
