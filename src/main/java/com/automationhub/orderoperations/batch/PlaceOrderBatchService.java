package com.automationhub.orderoperations.batch;

import com.automationhub.commerce.CagCommerceClient;
import com.automationhub.commerce.CommerceException;
import com.automationhub.commerce.CommerceProperties;
import com.automationhub.config.UatProperties;
import com.automationhub.commerce.CommerceRequest;
import com.automationhub.commerce.CommerceOpsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlaceOrderBatchService {

    /** Distinct CIAM users that may run Playwright at the same time. Extra users wait in series. */
    private static final int MAX_PARALLEL_USERS = 20;

    private final CommerceOpsService commerce;
    private final CagCommerceClient client;
    private final CommerceProperties commerceProperties;
    private final UatProperties uatProperties;
    private final PlaceOrderPlaywrightBridge playwright;
    private final PlaceOrderEvidenceStore evidenceStore;
    private final PlaceOrderUserStore userStore;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<String, PlaceOrderModels.BatchStatus> jobs = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "place-order-batch");
        thread.setDaemon(true);
        return thread;
    });

    public PlaceOrderModels.BatchStatus start(PlaceOrderModels.BatchRequest request) {
        ensureHubToken(request);
        validate(request);
        PlaceOrderModels.BatchStatus job = new PlaceOrderModels.BatchStatus();
        job.setJobId("po-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        job.setStatus("running");
        job.setEnv(request.getEnv());
        job.setHeadless(request.isHeadless());
        job.setStartedAt(Instant.now().toString());
        job.setMaxWorkers(MAX_PARALLEL_USERS);
        Counts counts = counts(request);
        job.setOrderCount(counts.orders);
        job.setConsignmentCount(counts.consignments);
        job.setProductCount(counts.products);
        job.setRecipe(PlaceOrderRecipe.sanitize(objectMapper, request));
        jobs.put(job.getJobId(), job);
        evidenceStore.write(job);
        pool.submit(() -> runJob(job, request));
        return snapshot(job);
    }

    public List<PlaceOrderModels.JobSummary> history() {
        Map<String, PlaceOrderModels.JobSummary> byId = new LinkedHashMap<>();
        for (PlaceOrderModels.JobSummary row : evidenceStore.list()) {
            if (row != null && StringUtils.hasText(row.getJobId())) {
                byId.put(row.getJobId(), row);
            }
        }
        for (PlaceOrderModels.BatchStatus job : jobs.values()) {
            byId.put(job.getJobId(), PlaceOrderEvidenceStore.summarize(job));
        }
        for (PlaceOrderModels.JobSummary row : new ArrayList<>(byId.values())) {
            if (liveStatus(row.getStatus()) && !jobs.containsKey(row.getJobId())) {
                evidenceStore.load(row.getJobId()).ifPresent(stale -> {
                    PlaceOrderModels.BatchStatus closed = abandon(stale, "interrupted",
                            "This run is no longer active. Use Rerun to place again.");
                    byId.put(closed.getJobId(), PlaceOrderEvidenceStore.summarize(closed));
                });
            }
        }
        List<PlaceOrderModels.JobSummary> rows = new ArrayList<>(byId.values());
        rows.sort((left, right) -> String.valueOf(right.getStartedAt()).compareTo(String.valueOf(left.getStartedAt())));
        return rows;
    }

    public PlaceOrderModels.BatchStatus get(String jobId) {
        PlaceOrderModels.BatchStatus job = jobs.get(jobId);
        if (job != null) {
            return snapshot(job);
        }
        PlaceOrderModels.BatchStatus archived = evidenceStore.load(jobId)
                .orElseThrow(() -> new CommerceException("Place-order job not found: " + jobId));
        if (liveStatus(archived.getStatus())) {
            return abandon(archived, "interrupted", "This run is no longer active. Use Rerun to place again.");
        }
        return archived;
    }

    public PlaceOrderModels.BatchStatus cancel(String jobId) {
        PlaceOrderModels.BatchStatus job = jobs.get(jobId);
        if (job != null) {
            job.getCancelled().set(true);
            job.setStatus("cancelling");
            job.setMessage("Stop requested — closing Playwright and skipping queued orders.");
            markOpenSessions(job, "cancelled", "Stopped");
            playwright.abort(jobId);
            evidenceStore.write(job);
            return snapshot(job);
        }
        PlaceOrderModels.BatchStatus archived = evidenceStore.load(jobId)
                .orElseThrow(() -> new CommerceException("Place-order job not found: " + jobId));
        return abandon(archived, "cancelled", "Stopped.");
    }

    public PlaceOrderModels.BatchStatus rerun(String jobId) {
        PlaceOrderModels.BatchRequest recipe = evidenceStore.loadRecipe(jobId)
                .or(() -> evidenceStore.load(jobId).map(PlaceOrderModels.BatchStatus::getRecipe).filter(PlaceOrderRecipe::canRerun))
                .orElseThrow(() -> new CommerceException(
                        "This run has no saved recipe to rerun. Place once more from the form; later history rows can rerun."));
        return start(recipe);
    }

    public Map<String, Object> delete(String jobId) {
        PlaceOrderModels.BatchStatus live = jobs.get(jobId);
        if (live != null && liveStatus(live.getStatus())) {
            cancel(jobId);
        }
        jobs.remove(jobId);
        evidenceStore.delete(jobId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "ok");
        result.put("jobId", jobId == null ? "" : jobId);
        return result;
    }

    public Map<String, Object> clearHistory() {
        List<String> ids = new ArrayList<>(jobs.keySet());
        for (String jobId : ids) {
            PlaceOrderModels.BatchStatus live = jobs.get(jobId);
            if (live != null && liveStatus(live.getStatus())) {
                cancel(jobId);
            }
            jobs.remove(jobId);
            evidenceStore.delete(jobId);
        }
        int removed = evidenceStore.clear();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "ok");
        result.put("removed", Math.max(removed, ids.size()));
        return result;
    }

    private void runJob(PlaceOrderModels.BatchStatus job, PlaceOrderModels.BatchRequest request) {
        List<Work> work = expand(request);
        for (Work item : work) {
            sessionOf(job, item);
        }
        Map<String, List<Work>> groups = new LinkedHashMap<>();
        for (Work item : work) {
            groups.computeIfAbsent(userKey(request, item.spec), key -> new ArrayList<>()).add(item);
        }
        int workerCount = Math.min(MAX_PARALLEL_USERS, Math.max(1, groups.size()));
        job.setWorkerCount(workerCount);
        job.setMessage(workerCount + " parallel Playwright session(s) (cap " + MAX_PARALLEL_USERS
                + "). Same customer stays serial with no copy limit.");
        Semaphore slots = new Semaphore(workerCount);
        CountDownLatch done = new CountDownLatch(groups.size());
        int workerId = 0;
        for (Map.Entry<String, List<Work>> entry : groups.entrySet()) {
            int id = ++workerId;
            pool.submit(() -> {
                try {
                    slots.acquireUninterruptibly();
                    runGroup(job, request, id, entry.getKey(), entry.getValue());
                } finally {
                    slots.release();
                    done.countDown();
                }
            });
        }
        try {
            done.await(45, TimeUnit.MINUTES);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        job.setStatus(job.getCancelled().get() ? "cancelled" : (job.getFailed() > 0 && job.getCompleted() == 0 ? "failed" : "done"));
        job.setFinishedAt(Instant.now().toString());
        if (!StringUtils.hasText(job.getMessage()) || job.getStatus().equals("done")) {
            job.setMessage(job.getCompleted() + " placed, " + job.getFailed() + " failed.");
        }
        evidenceStore.write(job);
    }

    private void runGroup(PlaceOrderModels.BatchStatus job, PlaceOrderModels.BatchRequest request, int workerId,
                          String userKey, List<Work> items) {
        PlaceOrderPlaywrightBridge.SessionBrowser browser = null;
        String token = request.getToken();
        String userId = request.getUserId();
        String email = request.getEmail();
        try {
            OccTraffic.bind(call -> recordCall(job, null, call));
            PlaceOrderModels.OrderSpec creds = credentials(request, items);
            browser = playwright.open(job.getJobId(), workerId, request.isHeadless(), uatProperties.getPlaywrightSlowMo());
            if (creds == null) {
                throw new CommerceException("Each order needs a CIAM email plus password or a pasted OCC user token.");
            }
            PlaceOrderModels.SessionStatus loginSession = sessionOf(job, items.get(0));
            loginSession.setWorkerId("W" + workerId);
            loginSession.setEmail(creds.getEmail());
            OccTraffic.bind(call -> recordCall(job, loginSession, call));
            if (StringUtils.hasText(creds.getAccessToken())) {
                phase(job, loginSession, "ciam", "Using pasted OCC user token for " + creds.getEmail());
                CommerceRequest pasted = new CommerceRequest();
                pasted.setEnv(request.getEnv());
                pasted.setChannel(request.getChannel());
                pasted.setToken(creds.getAccessToken().trim());
                Map<String, Object> session = commerce.sessionFromUserToken(pasted);
                token = String.valueOf(session.get("token"));
                userId = String.valueOf(session.get("userId"));
                email = String.valueOf(session.getOrDefault("email", creds.getEmail()));
                phase(job, loginSession, "ciam", "Token session " + email);
                loginSession.setEmail(email);
                evidenceStore.write(job);
            } else if (StringUtils.hasText(creds.getPassword())) {
                phase(job, loginSession, "ciam", "Playwright CIAM login for " + creds.getEmail());
                String loginUrl = commerceProperties.require(request.getEnv()).getCiamLoginUrl();
                String code = playwright.loginCiam(browser, loginUrl, creds.getEmail(), creds.getPassword(), loginSession);
                CommerceRequest ciam = new CommerceRequest();
                ciam.setEnv(request.getEnv());
                ciam.setChannel(request.getChannel());
                ciam.setCode(code);
                Map<String, Object> session = commerce.ciam(ciam);
                if (Boolean.TRUE.equals(session.get("reauth"))) {
                    throw new CommerceException("CIAM reauth required: " + session.get("error"));
                }
                token = String.valueOf(session.get("token"));
                userId = String.valueOf(session.get("userId"));
                email = String.valueOf(session.getOrDefault("email", creds.getEmail()));
                phase(job, loginSession, "ciam", "Logged in as " + email);
                loginSession.setEmail(email);
                evidenceStore.write(job);
            } else {
                throw new CommerceException("CIAM email+password or a pasted OCC user token is required to place.");
            }
            for (Work item : items) {
                if (job.getCancelled().get()) {
                    PlaceOrderModels.SessionStatus session = sessionOf(job, item);
                    session.setStatus("cancelled");
                    session.setPhase("cancelled");
                    session.setDetail("Stopped");
                    continue;
                }
                runOne(job, request, browser, item, token, userId, email, workerId);
            }
        } catch (Exception ex) {
            log.warn("Place-order worker {} failed: {}", workerId, ex.getMessage());
            boolean stopped = job.getCancelled().get();
            for (Work item : items) {
                PlaceOrderModels.SessionStatus session = sessionOf(job, item);
                if ("ok".equals(session.getStatus()) || "failed".equals(session.getStatus()) || "cancelled".equals(session.getStatus())) {
                    continue;
                }
                if (stopped) {
                    session.setStatus("cancelled");
                    session.setPhase("cancelled");
                    session.setDetail("Stopped");
                } else {
                    fail(job, session, ex.getMessage());
                }
            }
        } finally {
            OccTraffic.unbind();
            if (browser != null) {
                browser.close();
            }
        }
    }

    private void runOne(PlaceOrderModels.BatchStatus job, PlaceOrderModels.BatchRequest request,
                        PlaceOrderPlaywrightBridge.SessionBrowser browser, Work item, String token, String userId,
                        String email, int workerId) {
        PlaceOrderModels.SessionStatus session = sessionOf(job, item);
        session.setWorkerId("W" + workerId);
        session.setEmail(email);
        session.setUserKey(userKey(request, item.spec));
        OccTraffic.bind(call -> recordCall(job, session, call));
        if (job.getCancelled().get()) {
            session.setStatus("cancelled");
            session.setPhase("cancelled");
            session.setDetail("Stopped");
            return;
        }
        try {
            phase(job, session, "cart", "Create cart");
            CommerceRequest occ = base(request, token, userId, null);
            JsonNode created = commerce.createCart(occ);
            String cartId = client.cartIdForUser(created, userId);
            if (!StringUtils.hasText(cartId)) {
                throw new CommerceException("OCC create cart returned no cart id");
            }
            occ.setCartId(cartId);
            session.setCartId(cartId);

            for (PlaceOrderModels.ConsignmentSpec consignment : item.spec.getConsignments()) {
                String type = consignment.getCheckoutType();
                phase(job, session, "add", "Add " + type + " products");
                for (PlaceOrderModels.ProductSpec product : consignment.getProducts()) {
                    if (product == null || (!StringUtils.hasText(product.getOfferCode()) && !StringUtils.hasText(product.getCode()))) {
                        continue;
                    }
                    String offer = StringUtils.hasText(product.getOfferCode())
                            ? product.getOfferCode().trim()
                            : resolveOffer(occ, product.getCode(), type);
                    occ.setProductCode(offer);
                    occ.setQuantity((long) Math.max(1, product.getQty() == null ? 1 : product.getQty()));
                    occ.setCheckoutType(type);
                    commerce.addEntry(occ);
                }
            }

            JsonNode cart = commerce.getCart(occ);
            saveCheckoutDetails(occ, item.spec.getConsignments(), job, session);
            cart = commerce.getCart(occ);

            applyRewards(occ, item.spec, job, session);
            if (request.isValidateCart()) {
                phase(job, session, "validate", "validateCart");
                JsonNode validated = commerce.validateCart(occ);
                String status = validated.path("status").asText("").toUpperCase();
                if (StringUtils.hasText(status) && !"SUCCESS".equals(status) && !"OK".equals(status)) {
                    throw new CommerceException("validateCart " + status);
                }
            }

            cart = commerce.getCart(occ);
            double payable = cart.has("totalPriceWithTax")
                    ? money(cart.path("totalPriceWithTax"))
                    : money(cart.path("totalPrice"));
            String paymentType = firstNonBlank(item.spec.getPaymentType(), request.getPaymentType(), "ATOME");
            String fallback = firstNonBlank(item.spec.getFallbackPaymentType(), request.getFallbackPaymentType(), "creditcard");
            session.setPaymentType(paymentType);

            String orderCode = "";
            if (payable <= 0.009) {
                phase(job, session, "pay", "Payable is 0 — OCC placeOrder (no 2C2P)");
                if (skyTraxApplied(cart)) {
                    phase(job, session, "pay", "redeemSkyTraxVoucher");
                    commerce.redeemSkyTrax(occ);
                }
                JsonNode placed = commerce.placeOrder(occ);
                orderCode = orderCode(placed);
            } else {
                pay(job, request, browser, occ, session, paymentType, fallback);
            }

            if (!StringUtils.hasText(orderCode)) {
                JsonNode checked = null;
                try {
                    checked = commerce.checkOrder(occ);
                } catch (Exception ignored) {
                    checked = null;
                }
                orderCode = orderCode(checked);
            }
            if (!StringUtils.hasText(orderCode)) {
                try {
                    JsonNode orders = commerce.recentOrders(occ);
                    orderCode = firstOrderCode(orders);
                } catch (Exception ignored) {
                    orderCode = "";
                }
            }
            if (!StringUtils.hasText(orderCode)) {
                throw new CommerceException("Payment finished but no order code yet");
            }
            session.setOrderCode(orderCode);
            session.setStatus("ok");
            session.setPhase("done");
            session.setDetail("Order " + orderCode);
            job.setCompleted(job.getCompleted() + 1);
            job.getScreenshots().addAll(session.getScreenshots());
            evidenceStore.write(job);
        } catch (Exception ex) {
            if (job.getCancelled().get()) {
                session.setStatus("cancelled");
                session.setPhase("cancelled");
                session.setDetail("Stopped");
            } else {
                fail(job, session, ex.getMessage());
            }
            evidenceStore.write(job);
        } finally {
            OccTraffic.bind(call -> recordCall(job, null, call));
        }
    }

    private void pay(PlaceOrderModels.BatchStatus job, PlaceOrderModels.BatchRequest request,
                     PlaceOrderPlaywrightBridge.SessionBrowser browser, CommerceRequest occ,
                     PlaceOrderModels.SessionStatus session, String paymentType, String fallback) {
        try {
            prepareAndHosted(job, request, browser, occ, session, paymentType);
        } catch (Exception first) {
            if (job.getCancelled().get() || paymentAlreadyTaken(first) || browserClosed(first)
                    || !StringUtils.hasText(fallback) || fallback.equalsIgnoreCase(paymentType)) {
                throw first instanceof RuntimeException runtime ? runtime : new CommerceException(first.getMessage());
            }
            phase(job, session, "pay", paymentType + " failed (" + first.getMessage() + ") — trying " + fallback);
            session.setPaymentType(fallback);
            prepareAndHosted(job, request, browser, occ, session, fallback);
        }
    }

    private void prepareAndHosted(PlaceOrderModels.BatchStatus job, PlaceOrderModels.BatchRequest request,
                                  PlaceOrderPlaywrightBridge.SessionBrowser browser, CommerceRequest occ,
                                  PlaceOrderModels.SessionStatus session, String paymentType) {
        phase(job, session, "pay", "preparePaymentRequest " + paymentType);
        if ("creditcard".equalsIgnoreCase(paymentType)) {
            Map<String, String> encrypted = playwright.encryptCard(
                    browser,
                    request.getHubOrigin(),
                    StringUtils.hasText(request.getTestCard()) ? request.getTestCard() : "4111111111111111",
                    session);
            occ.setEncryptedValue(encrypted.get("encryptedValue"));
            occ.setMaskedCardNumber(encrypted.get("maskedCardNumber"));
            occ.setExpMonthCardInfo(encrypted.get("expMonthCardInfo"));
            occ.setExpYearCardInfo(encrypted.get("expYearCardInfo"));
            occ.setCardHolderName("John Doe Devfs");
        } else {
            occ.setEncryptedValue(null);
        }
        occ.setPaymentType(paymentType);
        occ.setStoreCard("creditcard".equalsIgnoreCase(paymentType) ? "Y" : "N");
        occ.setStoreCardUniqueID(null);
        if ("creditcard".equalsIgnoreCase(paymentType)) {
            reuseSavedCard(job, occ, request, session);
        }
        occ.setIsIPP("N");
        occ.setLang("en");
        occ.setV3n6h1l5("false");
        JsonNode cartBeforePay = commerce.getCart(occ);
        if (skyTraxApplied(cartBeforePay)) {
            phase(job, session, "pay", "redeemSkyTraxVoucher");
            commerce.redeemSkyTrax(occ);
        }
        JsonNode prepared = commerce.preparePayment(occ);
        String resp = prepared.path("respCode").asText("");
        String url = prepared.path("data").asText("");
        String desc = prepared.path("respDesc").asText("");
        if ("2000".equals(resp) || desc.toLowerCase().contains("transaction is completed")) {
            phase(job, session, "pay", "2C2P says this cart is already paid — confirming order");
            String invoice = firstNonBlank(prepared.path("invoiceNo").asText(null), occ.getInvoiceId());
            finishPaidOrder(occ, "{\"invoiceNo\":\"" + invoice + "\"}");
            return;
        }
        if ("0000".equals(resp) && !url.startsWith("http")) {
            return;
        }
        if (!url.startsWith("http")) {
            throw new CommerceException("preparePaymentRequest " + resp + " " + desc);
        }
        phase(job, session, "hosted", "Playwright hosted payment " + paymentType);
        String paymentResponse = playwright.completeHostedPayment(browser, url, session, paymentType, request.getHubOrigin());
        finishPaidOrder(occ, paymentResponse);
    }

    /**
     * Next credit-card payment reuses the customer's saved 2C2P token when the
     * masked last four digits match the test card being charged.
     */
    private void reuseSavedCard(PlaceOrderModels.BatchStatus job, CommerceRequest occ,
                                PlaceOrderModels.BatchRequest request, PlaceOrderModels.SessionStatus session) {
        String cardNumber = StringUtils.hasText(request.getTestCard()) ? request.getTestCard() : "4111111111111111";
        try {
            JsonNode saved = commerce.savedCards(occ);
            List<Map<String, Object>> cards = new ArrayList<>();
            if (saved.path("savedCards").isArray()) {
                for (JsonNode card : saved.path("savedCards")) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> row = objectMapper.convertValue(card, Map.class);
                    cards.add(row);
                }
            }
            String token = com.automationhub.commerce.SavedCardSupport.reusableToken(cards, cardNumber);
            if (StringUtils.hasText(token)) {
                occ.setStoreCardUniqueID(token);
                occ.setStoreCard("N");
                phase(job, session, "pay", "reusing saved card ending " + cardNumber.substring(Math.max(0, cardNumber.length() - 4)));
            }
        } catch (CommerceException ex) {
            log.warn("Saved card lookup skipped before preparePayment: {}", ex.getMessage());
        }
    }

    private void finishPaidOrder(CommerceRequest occ, String paymentResponse) {
        String invoice = invoiceNo(paymentResponse);
        occ.setInvoiceId(invoice);
        JsonNode relay = commerce.messageRelay(occ);
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = objectMapper.convertValue(relay, Map.class);
        occ.setPayload(payload);
        JsonNode backend = commerce.backEndPlaceOrder(occ);
        String backendText = String.valueOf(backend);
        String backendStatus = backend.path("status").asText("");
        if (backendText.contains("CART_NOT_FOUND")) {
            return;
        }
        if ("FAILURE".equalsIgnoreCase(backendStatus)) {
            log.warn("backEndPlaceOrder FAILURE after paid invoice {} — confirming via checkOrder/orders, not retrying payment", invoice);
        } else {
            try {
                occ.setPaymentResponse(paymentResponse);
                commerce.frontEndValidate(occ);
            } catch (Exception ex) {
                log.warn("frontEndValidate skipped after Atome/2C2P relay: {}", ex.getMessage());
            }
        }
    }

    /**
     * Mixed cart: save each needed flight once, then one saveDeliveryDetails with every
     * getDeliveryOptions shippingOptions row (same as Checkout 1). Landside is a separate
     * saveLandsideDeliveryInfo call.
     */
    private void saveCheckoutDetails(CommerceRequest occ, List<PlaceOrderModels.ConsignmentSpec> consignments,
                                     PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session) {
        boolean departure = false;
        boolean arrival = false;
        boolean home = false;
        boolean landside = false;
        PlaceOrderModels.ConsignmentSpec flightSource = null;
        PlaceOrderModels.ConsignmentSpec homeSource = null;
        PlaceOrderModels.ConsignmentSpec landsideSource = null;
        for (PlaceOrderModels.ConsignmentSpec consignment : consignments) {
            String type = consignment.getCheckoutType() == null ? "" : consignment.getCheckoutType().trim();
            if ("DEPARTURE".equalsIgnoreCase(type)) {
                departure = true;
                if (flightSource == null) {
                    flightSource = consignment;
                }
            }
            if ("ARRIVAL".equalsIgnoreCase(type) || "HOMEDELIVERYTRAVELLER".equalsIgnoreCase(type)) {
                arrival = true;
                if (flightSource == null) {
                    flightSource = consignment;
                }
            }
            if (type.toUpperCase().startsWith("HOMEDELIVERY")) {
                home = true;
                if (homeSource == null) {
                    homeSource = consignment;
                }
            }
            if ("LANDSIDE".equalsIgnoreCase(type)) {
                landside = true;
                landsideSource = consignment;
            }
        }
        if (departure) {
            saveFlight(occ, "DEPARTURE", flightSource, job, session);
        }
        if (arrival) {
            saveFlight(occ, "ARRIVAL", flightSource, job, session);
        }
        if (home) {
            phase(job, session, "collection",
                    "getDeliveryOptions + attach cart address + saveDeliveryDetails (all shippingOptions)");
            occ.setFirstName(firstNonBlank(homeSource == null ? null : homeSource.getFirstName(), "Vinay"));
            occ.setLastName(firstNonBlank(homeSource == null ? null : homeSource.getLastName(), "Hub"));
            occ.setLine1(firstNonBlank(homeSource == null ? null : homeSource.getLine1(), "59 Tuas South Ave 1, 637401, Singapore"));
            occ.setPostalCode(firstNonBlank(homeSource == null ? null : homeSource.getPostalCode(), "637401"));
            occ.setPhone(firstNonBlank(homeSource == null ? null : homeSource.getPhone(), "62988967"));
            occ.setTown("Singapore");
            JsonNode saved = commerce.saveHomeDelivery(occ);
            if (occFailed(saved)) {
                throw new CommerceException("saveDeliveryDetails failed: " + saved);
            }
        }
        if (landside) {
            phase(job, session, "collection",
                    "Get landside collectionDetails from getDeliveryOptions, then saveLandsideDeliveryInfo");
            Map<String, Object> collection = new LinkedHashMap<>();
            if (landsideSource != null && StringUtils.hasText(landsideSource.getCollectionCode())) {
                collection.put("code", landsideSource.getCollectionCode().trim());
            }
            if (landsideSource != null && StringUtils.hasText(landsideSource.getCollectionDate())) {
                String day = landsideSource.getCollectionDate().trim();
                collection.put("collectionDate", day.length() > 10 ? day : day + "T00:00:00");
            }
            if (landsideSource != null && StringUtils.hasText(landsideSource.getCollectionSlot())) {
                collection.put("collectionSlot", landsideSource.getCollectionSlot().trim());
            }
            String phone = firstNonBlank(
                    landsideSource == null ? null : landsideSource.getContactNumber(),
                    landsideSource == null ? null : landsideSource.getPhone(),
                    "81212447");
            collection.put("contactNumber", phone);
            occ.setPhone(phone);
            occ.setCollection(collection);
            JsonNode saved = commerce.saveCollection(occ);
            if (occFailed(saved)) {
                throw new CommerceException("saveLandsideDeliveryInfo failed: " + saved);
            }
        }
    }

    private void saveFlight(CommerceRequest occ, String flightType, PlaceOrderModels.ConsignmentSpec source,
                            PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session) {
        phase(job, session, "collection", "Save " + flightType + " flight");
        occ.setFlightType(flightType);
        occ.setFlightNumber(firstNonBlank(source == null ? null : source.getFlightNumber(), "SQ"));
        String day = firstNonBlank(source == null ? null : source.getFlightDate(), LocalDate.now().plusDays(5).toString());
        occ.setFormattedDate(day);
        occ.setScheduledTime(day + "T00:00:00");
        commerce.saveFlight(occ);
    }

    private void applyRewards(CommerceRequest occ, PlaceOrderModels.OrderSpec spec,
                              PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session) {
        if (StringUtils.hasText(spec.getVoucherCodes())) {
            for (String code : spec.getVoucherCodes().split("[,\\s]+")) {
                if (!StringUtils.hasText(code)) {
                    continue;
                }
                phase(job, session, "rewards", "Apply voucher " + code);
                occ.setVoucherId(code.trim());
                commerce.applyVoucher(occ);
            }
        }
        JsonNode rewards = null;
        if (!"off".equalsIgnoreCase(spec.getCrMode())) {
            rewards = commerce.rewardDetails(occ);
            double amount = "max".equalsIgnoreCase(spec.getCrMode())
                    ? rewards.path("crPoints").path("maximumRedemptionAmount").asDouble(0)
                    : (spec.getCrAmount() == null ? 0 : spec.getCrAmount());
            amount = Math.floor(amount);
            if (amount >= 5) {
                phase(job, session, "rewards", "Redeem CR S$" + (int) amount);
                occ.setRedemptionValue(amount);
                occ.setRedemptionCycle("CURRENT");
                commerce.applyRewardPoints(occ);
            } else {
                phase(job, session, "rewards", "CR skipped — OCC needs integer ≥ S$5 (requested " + amount + ")");
            }
        }
        if (!"off".equalsIgnoreCase(spec.getEvsMode())) {
            if (rewards == null) {
                rewards = commerce.rewardDetails(occ);
            }
            double amount = "max".equalsIgnoreCase(spec.getEvsMode())
                    ? rewards.path("skyTrax").path("maximumRedemptionAmount").asDouble(
                    rewards.path("skyTrax").path("totalVoucherValue").asDouble(0))
                    : (spec.getEvsAmount() == null ? 0 : spec.getEvsAmount());
            amount = Math.floor(amount / 5.0) * 5.0;
            if (amount >= 5) {
                phase(job, session, "rewards", "Redeem Skytrax S$" + amount);
                occ.setRedemptionValue(amount);
                commerce.applySkyTrax(occ);
            } else {
                phase(job, session, "rewards", "e-vouchers skipped — Skytrax needs S$5 steps (requested " + amount + ")");
            }
        }
    }

    private String resolveOffer(CommerceRequest occ, String raw, String checkoutType) {
        String value = raw.trim();
        if (value.toLowerCase().startsWith("offer_")) {
            return value;
        }
        JsonNode product = null;
        try {
            occ.setProductCode(value);
            product = commerce.product(occ);
        } catch (Exception ignored) {
            product = null;
        }
        if (product == null || !StringUtils.hasText(product.path("code").asText(null))) {
            occ.setQuery(value);
            occ.setPageSize(8);
            occ.setCurrentPage(0);
            JsonNode search = commerce.search(occ);
            JsonNode products = search.path("products");
            if (products.isArray() && products.size() > 0) {
                product = products.get(0);
            }
        }
        String offer = firstOffer(product, checkoutType);
        if (!StringUtils.hasText(offer)) {
            throw new CommerceException("No offer on " + value + " for " + checkoutType);
        }
        return offer;
    }

    private String firstOffer(JsonNode product, String checkoutType) {
        if (product == null) {
            return "";
        }
        List<JsonNode> offers = new ArrayList<>();
        collectOffers(product.path("offers"), offers);
        JsonNode variants = product.path("variantOptions");
        if (variants.isArray()) {
            for (JsonNode variant : variants) {
                collectOffers(variant.path("offers"), offers);
                JsonNode nested = variant.path("variant");
                if (nested.isArray()) {
                    for (JsonNode inner : nested) {
                        collectOffers(inner.path("offers"), offers);
                    }
                }
            }
        }
        String wanted = checkoutType == null ? "" : checkoutType.trim();
        for (JsonNode offer : offers) {
            JsonNode prices = offer.path("channelPrices");
            if (prices.isArray()) {
                for (JsonNode price : prices) {
                    if (wanted.equalsIgnoreCase(price.path("channelCode").asText(""))) {
                        return offer.path("code").asText("");
                    }
                }
            }
        }
        return offers.isEmpty() ? "" : offers.get(0).path("code").asText("");
    }

    private void collectOffers(JsonNode list, List<JsonNode> into) {
        if (list != null && list.isArray()) {
            for (JsonNode offer : list) {
                if (StringUtils.hasText(offer.path("code").asText(null))) {
                    into.add(offer);
                }
            }
        }
    }

    private boolean paymentAlreadyTaken(Throwable error) {
        String text = error == null ? "" : String.valueOf(error.getMessage());
        String lower = text.toLowerCase();
        return lower.contains("backendplaceorder")
                || lower.contains("transaction is completed")
                || lower.contains("preparepaymentrequest 2000")
                || text.contains("\"status\":\"FAILURE\"");
    }

    private boolean occFailed(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return false;
        }
        String message = node.path("message").asText("");
        if (message.toLowerCase().contains("internal server error") || node.has("errors")) {
            return true;
        }
        String status = node.path("status").asText("");
        return "FAILURE".equalsIgnoreCase(status) || "ERROR".equalsIgnoreCase(status);
    }

    private static boolean isNonTraveller(String type) {
        String value = type == null ? "" : type.trim().toUpperCase();
        return "LANDSIDE".equals(value) || "HOMEDELIVERYNONTRAVELLER".equals(value);
    }

    private boolean browserClosed(Throwable error) {
        String text = error == null ? "" : String.valueOf(error.getMessage());
        return text.contains("TargetClosed") || text.contains("has been closed") || text.contains("Browser has been closed");
    }

    private String invoiceNo(String paymentResponse) {
        try {
            String plain = paymentResponse == null ? "" : paymentResponse.trim();
            Matcher matcher = java.util.regex.Pattern.compile("invoiceNo['\"\\s:=]+['\"]?(\\d{10,})").matcher(plain);
            if (matcher.find()) {
                return matcher.group(1);
            }
            if (plain.matches("\\d{10,}")) {
                return plain;
            }
            JsonNode node;
            try {
                node = objectMapper.readTree(Base64.getDecoder().decode(plain));
            } catch (Exception ignored) {
                node = objectMapper.readTree(plain);
            }
            String invoice = firstNonBlank(node.path("invoiceNo").asText(null), node.path("invoiceID").asText(null), node.path("invoiceId").asText(null));
            if (!StringUtils.hasText(invoice)) {
                throw new CommerceException("invoiceNo missing in paymentResponse");
            }
            return invoice;
        } catch (CommerceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CommerceException("paymentResponse is not base64 JSON: " + ex.getMessage());
        }
    }

    private String orderCode(JsonNode node) {
        if (node == null) {
            return "";
        }
        return firstNonBlank(node.path("code").asText(null), node.path("orderCode").asText(null), node.path("order").path("code").asText(null));
    }

    private String firstOrderCode(JsonNode orders) {
        JsonNode list = orders.path("orders");
        if (!list.isArray() && orders.isArray()) {
            list = orders;
        }
        if (list.isArray() && list.size() > 0) {
            return orderCode(list.get(0));
        }
        return "";
    }

    private double money(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return 0;
        }
        if (node.isNumber()) {
            return node.asDouble();
        }
        return node.path("value").asDouble(0);
    }

    private CommerceRequest base(PlaceOrderModels.BatchRequest request, String token, String userId, String cartId) {
        CommerceRequest occ = new CommerceRequest();
        occ.setEnv(request.getEnv());
        occ.setToken(token);
        occ.setUserId(userId);
        occ.setCartId(cartId);
        occ.setChannel(request.getChannel());
        occ.setFields("FULL");
        return occ;
    }

    private void ensureHubToken(PlaceOrderModels.BatchRequest request) {
        if (request != null && StringUtils.hasText(request.getToken())) {
            return;
        }
        if (request == null || !StringUtils.hasText(request.getEnv())) {
            throw new CommerceException("OCC env is required (header env: local/uat/sit)");
        }
        CommerceRequest occ = new CommerceRequest();
        occ.setEnv(request.getEnv());
        occ.setChannel(request.getChannel());
        Map<String, Object> guest = commerce.appToken(occ);
        Object token = guest.get("token");
        if (token == null || !StringUtils.hasText(String.valueOf(token))) {
            throw new CommerceException("OCC guest token could not be minted — check env");
        }
        request.setToken(String.valueOf(token));
        if (!StringUtils.hasText(request.getUserId())) {
            request.setUserId("anonymous");
        }
    }

    private void validate(PlaceOrderModels.BatchRequest request) {
        if (request == null || request.getOrders() == null || request.getOrders().isEmpty()) {
            throw new CommerceException("Add at least one order block");
        }
        if (!StringUtils.hasText(request.getEnv())) {
            throw new CommerceException("OCC env is required (header env: local/uat/sit)");
        }
        if (!StringUtils.hasText(request.getToken())) {
            throw new CommerceException("OCC guest token could not be minted — check env");
        }
        for (PlaceOrderModels.OrderSpec order : request.getOrders()) {
            if (order.getConsignments() == null || order.getConsignments().isEmpty()) {
                throw new CommerceException("Each order needs at least one consignment");
            }
            if (!hasPlaceCredentials(order) && credentials(request, List.of(new Work(0, order))) == null) {
                throw new CommerceException("Each order needs CIAM email plus password, or a pasted OCC user token");
            }
            boolean traveller = false;
            boolean nonTraveller = false;
            for (PlaceOrderModels.ConsignmentSpec consignment : order.getConsignments()) {
                if (consignment.getProducts() == null || consignment.getProducts().isEmpty()) {
                    throw new CommerceException("Each consignment needs at least one product");
                }
                String type = consignment.getCheckoutType();
                if (!StringUtils.hasText(type)) {
                    throw new CommerceException("Each product line needs a checkoutType");
                }
                if (isNonTraveller(type)) {
                    nonTraveller = true;
                } else {
                    traveller = true;
                }
            }
            if (traveller && nonTraveller) {
                throw new CommerceException("One order cannot mix traveller and non-traveller products");
            }
        }
    }

    private static int copiesOf(PlaceOrderModels.OrderSpec spec) {
        return spec == null ? 1 : Math.max(1, spec.getCopies());
    }

    private List<Work> expand(PlaceOrderModels.BatchRequest request) {
        List<Work> work = new ArrayList<>();
        int index = 1;
        for (PlaceOrderModels.OrderSpec spec : request.getOrders()) {
            int copies = copiesOf(spec);
            for (int i = 0; i < copies; i++) {
                work.add(new Work(index++, spec));
            }
        }
        return work;
    }

    private Counts counts(PlaceOrderModels.BatchRequest request) {
        int orders = 0;
        int consignments = 0;
        int products = 0;
        for (PlaceOrderModels.OrderSpec spec : request.getOrders()) {
            int copies = copiesOf(spec);
            orders += copies;
            int cons = spec.getConsignments() == null ? 0 : spec.getConsignments().size();
            consignments += cons * copies;
            for (PlaceOrderModels.ConsignmentSpec consignment : spec.getConsignments()) {
                products += (consignment.getProducts() == null ? 0 : consignment.getProducts().size()) * copies;
            }
        }
        return new Counts(orders, consignments, products);
    }

    private boolean hasPlaceCredentials(PlaceOrderModels.OrderSpec spec) {
        if (spec == null || !StringUtils.hasText(spec.getEmail())) {
            return false;
        }
        if (StringUtils.hasText(spec.getPassword()) || StringUtils.hasText(spec.getAccessToken())) {
            return true;
        }
        return userStore.find(spec.getEmail())
                .filter(user -> StringUtils.hasText(user.getPassword()) || StringUtils.hasText(user.getAccessToken()))
                .isPresent();
    }

    private PlaceOrderModels.OrderSpec credentials(PlaceOrderModels.BatchRequest request, List<Work> items) {
        return PlaceOrderCredentials.resolve(items.get(0).spec, request, userStore);
    }

    private String userKey(PlaceOrderModels.BatchRequest request, PlaceOrderModels.OrderSpec spec) {
        PlaceOrderModels.OrderSpec creds = credentials(request, List.of(new Work(0, spec)));
        if (creds != null && StringUtils.hasText(creds.getEmail())) {
            return creds.getEmail().trim().toLowerCase();
        }
        if (StringUtils.hasText(spec.getEmail()) && StringUtils.hasText(spec.getPassword())) {
            return spec.getEmail().trim().toLowerCase();
        }
        return "current:" + request.getUserId();
    }

    private PlaceOrderModels.SessionStatus sessionOf(PlaceOrderModels.BatchStatus job, Work item) {
        for (PlaceOrderModels.SessionStatus existing : job.getSessions()) {
            if (existing.getIndex() == item.index) {
                return existing;
            }
        }
        PlaceOrderModels.SessionStatus session = new PlaceOrderModels.SessionStatus();
        session.setIndex(item.index);
        session.setOrderId(item.spec.getId());
        session.setStatus("queued");
        session.setPhase("queued");
        job.getSessions().add(session);
        return session;
    }

    private void phase(PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session, String phase, String detail) {
        session.setStatus("running");
        session.setPhase(phase);
        session.setDetail(detail);
        session.getSteps().add(detail);
        job.setMessage("Session " + session.getIndex() + " · " + detail);
    }

    private void fail(PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session, String message) {
        session.setStatus("failed");
        session.setPhase("failed");
        session.setDetail(message);
        session.getSteps().add("FAILED " + message);
        job.setFailed(job.getFailed() + 1);
    }

    private void recordCall(PlaceOrderModels.BatchStatus job, PlaceOrderModels.SessionStatus session, OccTraffic.OccCall call) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("at", call.getAt());
        row.put("method", call.getMethod());
        row.put("url", call.getUrl());
        row.put("request", call.getRequest());
        row.put("response", call.getResponse());
        row.put("status", call.getStatus());
        row.put("durationMs", call.getDurationMs());
        row.put("error", call.getError());
        row.put("session", session == null ? 0 : session.getIndex());
        job.getEvidence().add(row);
        if (session != null) {
            session.getCalls().add(row);
        }
    }

    private PlaceOrderModels.BatchStatus snapshot(PlaceOrderModels.BatchStatus job) {
        return job;
    }

    private static boolean liveStatus(String status) {
        return "running".equalsIgnoreCase(status) || "queued".equalsIgnoreCase(status) || "cancelling".equalsIgnoreCase(status);
    }

    private PlaceOrderModels.BatchStatus abandon(PlaceOrderModels.BatchStatus job, String status, String message) {
        job.setStatus(status);
        job.setFinishedAt(Instant.now().toString());
        job.setMessage(message);
        markOpenSessions(job, "cancelled", message);
        evidenceStore.write(job);
        return job;
    }

    private void markOpenSessions(PlaceOrderModels.BatchStatus job, String status, String detail) {
        if (job.getSessions() == null) {
            return;
        }
        for (PlaceOrderModels.SessionStatus session : job.getSessions()) {
            if ("ok".equals(session.getStatus()) || "failed".equals(session.getStatus()) || "cancelled".equals(session.getStatus())) {
                continue;
            }
            session.setStatus(status);
            session.setPhase(status);
            session.setDetail(detail);
        }
    }

    private static boolean skyTraxApplied(JsonNode cart) {
        if (cart == null || cart.isNull() || cart.isMissingNode()) {
            return false;
        }
        JsonNode value = cart.path("appliedSkyTraxVoucherValue");
        if (value.isNumber()) {
            return value.asDouble() > 0.009;
        }
        return value.path("value").asDouble(0) > 0.009;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value) && !"null".equals(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private record Work(int index, PlaceOrderModels.OrderSpec spec) {
    }

    private record Counts(int orders, int consignments, int products) {
    }
}
