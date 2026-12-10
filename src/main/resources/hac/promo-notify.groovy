import com.amazonaws.HttpMethod
import com.amazonaws.services.s3.AmazonS3
import com.amazonaws.services.s3.model.GeneratePresignedUrlRequest
import com.amazonaws.services.s3.model.ObjectListing
import com.amazonaws.services.s3.model.S3ObjectSummary
import com.born.integration.constants.BornintegrationsConstants
import com.born.integration.model.BatchFileIntegrationModel
import com.born.integration.service.IntegrationDataService
import com.cag.core.enums.CheckoutType
import com.cag.core.enums.RefundSource
import com.cag.core.helper.CagCoreHelper
import com.cag.core.invoice.report.service.CagInvoiceReportService
import com.cag.core.model.ShopTogetherModel
import com.cag.core.pdf.service.CagPdfPickListService
import com.cag.core.pdf.service.CagPdfService
import com.cag.core.shoptogether.event.FinalPriceEmailEvent
import com.cag.core.shoptogether.helper.ShopTogetherEmailPopulationHelper
import com.cag.core.utils.CagCoreUtils
import de.hybris.platform.amazon.media.services.S3StorageServiceFactory
import de.hybris.platform.commerceservices.model.process.PromotionCouponEmailProcessModel
import de.hybris.platform.core.model.c2l.LanguageModel
import de.hybris.platform.core.model.media.MediaFolderModel
import de.hybris.platform.core.model.media.MediaModel
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.core.model.user.UserModel
import de.hybris.platform.couponservices.model.AbstractCouponModel
import de.hybris.platform.couponservices.services.CouponService
import de.hybris.platform.orderprocessing.model.OrderProcessModel
import de.hybris.platform.ordersplitting.model.ConsignmentEntryModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.ordersplitting.model.ConsignmentProcessModel
import de.hybris.platform.processengine.BusinessProcessService
import de.hybris.platform.processengine.enums.ProcessState
import de.hybris.platform.processengine.model.BusinessProcessModel
import de.hybris.platform.returns.model.ReturnProcessModel
import de.hybris.platform.returns.model.ReturnRequestModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.event.EventService
import de.hybris.platform.servicelayer.i18n.CommonI18NService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import de.hybris.platform.servicelayer.session.SessionExecutionBody
import de.hybris.platform.servicelayer.session.SessionService
import de.hybris.platform.store.services.BaseStoreService
import groovy.transform.Field
import org.apache.commons.collections4.CollectionUtils
import org.apache.commons.lang3.BooleanUtils
import org.apache.commons.lang3.StringUtils

import java.text.SimpleDateFormat

/**
 * HAC Groovy: promo emails + ACK / individual pick PDFs.
 * Tester OVERRIDE_EMAIL is required for SEND. Order is optional — newest order
 * that can support every selected email/slip is used.
 */

// ======================== INPUT ========================
@Field boolean DRY_RUN = __DRY_RUN__
@Field boolean FORCE_ENABLE_EMAIL = __FORCE_ENABLE_EMAIL__
@Field boolean RESTORE_NON_PROD_AFTER_SEND = __RESTORE_NON_PROD_AFTER_SEND__
@Field boolean GENERATE_PDFS = __GENERATE_PDFS__
@Field boolean PRESIGN = __PRESIGN__
@Field List<String> LANGS = __LANGS__
@Field List<String> EMAILS = __EMAILS__
@Field List<String> DOCUMENTS = __DOCUMENTS__
@Field String ORDER_CODE = "__ORDER_CODE__"
@Field String OVERRIDE_EMAIL = "__OVERRIDE_EMAIL__"
@Field String ENV_FOLDER = "__ENV_FOLDER__"
@Field int WAIT_SECONDS = __WAIT_SECONDS__
@Field String BASE_STORE_UID = "__BASE_STORE_UID__"
@Field int ORDER_SCAN = __ORDER_SCAN__
// =======================================================

@Field List<String> ALL_EMAILS = [
        "ISC_TRAVELLER_ORDER_CONFIRMATION",
        "ST_TRAVELLER_ORDER_CONFIRMATION",
        "ISC_NON_TRAVELLER_ORDER_CONFIRMATION",
        "ST_NON_TRAVELLER_ORDER_CONFIRMATION",
        "ISC_NOT_COLLECTED_BY_CUSTOMER_LANDSIDE",
        "ST_BUYER_ORDER_CONFIRMATION_EMAIL",
        "ST_FINAL_PRICE_EMAIL",
        "ISC_PROMOTION_COUPON_EMAIL",
        "ISC_ORDER_REFUNDED"
] as List

@Field List<String> ALL_DOCS = ["ACK_SLIP", "INDIVIDUAL_PICK_SLIP"] as List

@Field List<Map> KIND_RULES = [
        [id: "ACK_SLIP", label: "ACK slip", tokens: ["customerack", "ackslip", "ack-slip", "ack_slip", "deliveryack", "customeracknowledgement"]],
        [id: "INDIVIDUAL_PICK_SLIP", label: "Individual pick slip", tokens: ["picklist", "pick-list", "pick_list", "individualpick"]]
]

@Field BusinessProcessService businessProcessService = spring.getBean("businessProcessService")
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field SessionService sessionService = spring.getBean("sessionService")
@Field BaseStoreService baseStoreService = spring.getBean("baseStoreService")
@Field CommonI18NService commonI18NService = spring.getBean("commonI18NService")
@Field EventService eventService = spring.getBean("eventService")
@Field ShopTogetherEmailPopulationHelper shopTogetherEmailPopulationHelper = spring.getBean("shopTogetherEmailPopulationHelper")
@Field CouponService couponService = spring.getBean("couponService")
@Field CagCoreHelper cagCoreHelper = spring.getBean("cagCoreHelper")
@Field CagInvoiceReportService cagInvoiceReportService = spring.getBean("cagInvoiceReportService")
@Field CagPdfPickListService cagPdfPickListService = spring.getBean("cagPdfPickListService")
@Field CagPdfService cagPdfService = spring.getBean("cagPdfService")
@Field S3StorageServiceFactory s3StorageServiceFactory = spring.getBean("s3StorageServiceFactory")
@Field IntegrationDataService integrationDataService = spring.getBean("integrationDataService")

@Field Set<String> seen = new LinkedHashSet<>()
@Field List<String> report = []
@Field List<String> wantedDocs = []
@Field boolean buyerEmailSent = false

sessionService.executeInLocalView(new SessionExecutionBody() {
    @Override
    Object execute() {
        searchRestrictionService.disableSearchRestrictions()
        runAll()
        return null
    }
})

void runAll() {
    def wantedEmails = EMAILS.contains("ALL") ? ALL_EMAILS : EMAILS.findAll { ALL_EMAILS.contains(it) }
    wantedDocs = DOCUMENTS.contains("ALL") ? ALL_DOCS : DOCUMENTS.findAll { ALL_DOCS.contains(it) }
    println "============================================================"
    println "Promo notify DRY_RUN=${DRY_RUN} GENERATE_PDFS=${GENERATE_PDFS}"
    println "EMAILS=${wantedEmails}"
    println "DOCS=${wantedDocs}"
    println "OVERRIDE_EMAIL=${OVERRIDE_EMAIL ?: "(empty)"}"
    println "============================================================"
    if (!DRY_RUN && StringUtils.isBlank(OVERRIDE_EMAIL)) {
        println "ERROR: OVERRIDE_EMAIL is required for Send. All mails go to the tester inbox, never the shopper."
        return
    }
    if (wantedEmails.isEmpty() && wantedDocs.isEmpty()) {
        println "ERROR: select at least one email or slip"
        return
    }

    def store = baseStoreService.getBaseStoreForUid(BASE_STORE_UID)
    if (store == null) {
        println "ERROR: BaseStore ${BASE_STORE_UID} not found"
        return
    }
    boolean originalNonProd = store.isNonProductionEnvironment()
    println "BaseStore.nonProductionEnvironment=${originalNonProd}"
    if (FORCE_ENABLE_EMAIL && !DRY_RUN && originalNonProd && !wantedEmails.isEmpty()) {
        store.setNonProductionEnvironment(false)
        modelService.save(store)
        println "SET nonProductionEnvironment=false so SendGrid is called"
    }

    try {
        OrderModel order = resolveOrder(wantedEmails, wantedDocs)
        if (order == null) {
            return
        }
        println "###ORDER_PICKED### code=${order.code} user=${order.user?.uid} weShop=${BooleanUtils.isTrue(order.weShop)}"
        withTesterRecipient(order) {
            wantedEmails.each { type ->
                println ""
                println "===== ${type} ====="
                try {
                    sendType(type, order)
                } catch (Exception e) {
                    println "FAILED ${type}: ${e.class.simpleName}: ${e.message}"
                    e.printStackTrace(System.out)
                }
            }
            if (!wantedDocs.isEmpty()) {
                println ""
                println "===== PDFS ${wantedDocs} ====="
                generatePdfs(order, wantedDocs)
                listPdfs(order, wantedDocs)
            }
        }
    } finally {
        if (FORCE_ENABLE_EMAIL && RESTORE_NON_PROD_AFTER_SEND && !DRY_RUN && originalNonProd && !wantedEmails.isEmpty()) {
            store.setNonProductionEnvironment(true)
            modelService.save(store)
            println ""
            println "RESTORED BaseStore.nonProductionEnvironment=true"
        }
    }
}

OrderModel resolveOrder(List<String> emails, List<String> docs) {
    if (StringUtils.isNotBlank(ORDER_CODE)) {
        def order = findOrder(ORDER_CODE)
        if (order == null) {
            println "ERROR: Order not found: ${ORDER_CODE}"
            return null
        }
        def missing = missingReasons(order, emails, docs)
        if (!missing.isEmpty()) {
            println "WARN: order ${order.code} is missing: ${missing}. Sending/generating what it can."
        }
        return order
    }
    int scan = ORDER_SCAN < 20 ? 80 : Math.min(ORDER_SCAN, 300)
    println "No ORDER_CODE — scanning newest ${scan} orders for ALL selected types"
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} ORDER BY {creationtime} DESC")
    query.setCount(scan)
    def orders = flexibleSearchService.search(query).result ?: []
    for (OrderModel order : orders) {
        def missing = missingReasons(order, emails, docs)
        if (missing.isEmpty()) {
            println "Picked latest eligible order ${order.code} created=${order.creationtime}"
            return order
        }
    }
    println "ERROR: no recent order supports every selected email/slip. Uncheck ShopTogether / landside / refund types, or paste an ORDER_CODE."
    if (!orders.isEmpty()) {
        def sample = orders[0]
        println "Newest order ${sample.code} missing: ${missingReasons(sample, emails, docs)}"
    }
    return null
}

List<String> missingReasons(OrderModel order, List<String> emails, List<String> docs) {
    List<String> missing = []
    boolean weShop = isWeShop(order)
    emails.each { type ->
        switch (type) {
            case "ISC_TRAVELLER_ORDER_CONFIRMATION":
                if (weShop || !hasCheckout(order, true)) missing << type
                break
            case "ST_TRAVELLER_ORDER_CONFIRMATION":
                if (!weShop || !hasCheckout(order, true)) missing << type
                break
            case "ISC_NON_TRAVELLER_ORDER_CONFIRMATION":
                if (weShop || !hasCheckout(order, false)) missing << type
                break
            case "ST_NON_TRAVELLER_ORDER_CONFIRMATION":
                if (!weShop || !hasCheckout(order, false)) missing << type
                break
            case "ISC_NOT_COLLECTED_BY_CUSTOMER_LANDSIDE":
                if (landside(order) == null) missing << type
                break
            case "ST_BUYER_ORDER_CONFIRMATION_EMAIL":
                if (buyers(order).isEmpty()) missing << type
                break
            case "ST_FINAL_PRICE_EMAIL":
                if (order.shopTogether == null || buyersFromList(order.shopTogether).isEmpty()) missing << type
                break
            case "ISC_PROMOTION_COUPON_EMAIL":
                if (findCoupon(order) == null) missing << type
                break
            case "ISC_ORDER_REFUNDED":
                if (findReturn(order) == null) missing << type
                break
        }
    }
    docs.each { doc ->
        if (order.consignments == null || order.consignments.isEmpty()) {
            missing << doc
        } else if ("INDIVIDUAL_PICK_SLIP".equals(doc) && miraklIds(order).isEmpty()) {
            missing << doc
        }
    }
    return missing
}

void sendType(String type, OrderModel order) {
    boolean weShop = isWeShop(order)
    switch (type) {
        case "ISC_TRAVELLER_ORDER_CONFIRMATION":
            if (weShop) {
                println "SKIP: order is ShopTogether — use ST_TRAVELLER_ORDER_CONFIRMATION"
                return
            }
            sendTraveller(order)
            break
        case "ST_TRAVELLER_ORDER_CONFIRMATION":
            if (!weShop) {
                println "SKIP: order is not ShopTogether — use ISC_TRAVELLER_ORDER_CONFIRMATION"
                return
            }
            sendTraveller(order)
            buyerEmailSent = true
            break
        case "ISC_NON_TRAVELLER_ORDER_CONFIRMATION":
            if (weShop) {
                println "SKIP: order is ShopTogether — use ST_NON_TRAVELLER_ORDER_CONFIRMATION"
                return
            }
            sendNonTraveller(order)
            break
        case "ST_NON_TRAVELLER_ORDER_CONFIRMATION":
            if (!weShop) {
                println "SKIP: order is not ShopTogether — use ISC_NON_TRAVELLER_ORDER_CONFIRMATION"
                return
            }
            sendNonTraveller(order)
            buyerEmailSent = true
            break
        case "ISC_NOT_COLLECTED_BY_CUSTOMER_LANDSIDE":
            sendLandside(order)
            break
        case "ST_BUYER_ORDER_CONFIRMATION_EMAIL":
            sendBuyerConfirmation(order)
            break
        case "ST_FINAL_PRICE_EMAIL":
            sendFinalPrice(order)
            break
        case "ISC_PROMOTION_COUPON_EMAIL":
            sendPromoCoupon(order)
            break
        case "ISC_ORDER_REFUNDED":
            sendRefunded(order)
            break
        default:
            println "Unknown EMAIL key: ${type}"
    }
}

void sendTraveller(OrderModel order) {
    if (!hasCheckout(order, true) && order.consignments) {
        println "WARN: no traveller consignment; starting traveller confirmation anyway"
    }
    forEachLang(order) { iso, lang ->
        startOrderProcess(order, "travellerOrderConfirmationEmailProcess")
    }
}

void sendNonTraveller(OrderModel order) {
    if (!hasCheckout(order, false)) {
        println "SKIP: no non-traveller consignment"
        return
    }
    forEachLang(order) { iso, lang ->
        startOrderProcess(order, "nonTravellerOrderConfirmationEmailProcess")
    }
}

void sendLandside(OrderModel order) {
    def consignment = landside(order)
    if (consignment == null) {
        println "SKIP: no LANDSIDE consignment"
        return
    }
    println "Using consignment ${consignment.code}"
    forEachLang(order) { iso, lang ->
        startConsignmentProcess(consignment, "landSideUnCollectedOrdersEmailProcess")
    }
}

void sendBuyerConfirmation(OrderModel order) {
    if (buyers(order).isEmpty()) {
        println "SKIP: no ShopTogether buyers on ${order.code}"
        return
    }
    if (buyerEmailSent) {
        println "SKIP: buyer confirmation already fired from ST traveller/non-traveller action"
        return
    }
    forEachLang(order) { iso, lang ->
        if (DRY_RUN) {
            println "DRY_RUN: would send ST_BUYER_ORDER_CONFIRMATION_EMAIL for ${order.code} lang=${iso} to=${OVERRIDE_EMAIL ?: order.user?.uid}"
            return
        }
        shopTogetherEmailPopulationHelper.sendOrderConfirmationEmailToBuyers(order)
        println "SENT ST_BUYER_ORDER_CONFIRMATION_EMAIL lang=${iso}"
    }
}

void sendFinalPrice(OrderModel order) {
    def st = order.shopTogether
    if (st == null) {
        println "SKIP: order has no ShopTogether"
        return
    }
    def cart = findShopTogetherSessionCart(st)
    if (cart == null) {
        println "SKIP: no Cart linked to ShopTogether ${st.id}"
        return
    }
    def buyerUids = buyersFromList(st)
    if (buyerUids.isEmpty()) {
        println "SKIP: no buyers on list ${st.id}"
        return
    }
    if (StringUtils.isNotBlank(OVERRIDE_EMAIL)) {
        buyerUids = [OVERRIDE_EMAIL]
    }
    LANGS.each { iso ->
        def lang = resolveLang(iso)
        if (lang == null) {
            println "SKIP lang ${iso}"
            return
        }
        if (DRY_RUN) {
            println "DRY_RUN: would publish FinalPriceEmailEvent cart=${cart.code} buyers=${buyerUids} lang=${iso}"
            return
        }
        def cartConverter = spring.getBean("cartConverter")
        def cartData = cartConverter.convert(cart)
        eventService.publishEvent(new FinalPriceEmailEvent(cartData, buyerUids, cart.getUser().getName(), lang, cart.getCurrency(), st))
        println "PUBLISHED ST_FINAL_PRICE lang=${iso} to=${buyerUids}"
    }
}

void sendPromoCoupon(OrderModel order) {
    def coupon = findCoupon(order)
    if (coupon == null) {
        println "SKIP: no applied coupon on ${order.code}"
        return
    }
    println "Using coupon ${coupon.couponId}"
    forEachLang(order) { iso, lang ->
        startProcess("promotionCouponEmailProcess", { code, name ->
            PromotionCouponEmailProcessModel p = businessProcessService.createProcess(code, name)
            p.setOrder(order)
            p.setCoupon(coupon)
            return p
        })
    }
}

void sendRefunded(OrderModel order) {
    def request = findReturn(order)
    if (request == null) {
        println "SKIP: no ReturnRequest on ${order.code}"
        return
    }
    println "Using ReturnRequest ${request.code}"
    def action = spring.getBean("cagOrderRefundedEmailAction")
    forEachLang(order) { iso, lang ->
        if (DRY_RUN) {
            println "DRY_RUN: would execute cagOrderRefundedEmailAction for ${request.code} lang=${iso}"
            return
        }
        ReturnProcessModel rp = modelService.create(ReturnProcessModel.class)
        rp.setReturnRequest(request)
        def result = action.execute(rp)
        println "  cagOrderRefundedEmailAction execute=${result} lang=${iso}"
    }
}

void generatePdfs(OrderModel order, List<String> docs) {
    if (!GENERATE_PDFS || DRY_RUN) {
        println "DRY_RUN/skip generate: listing existing S3 PDFs only"
        return
    }
    Map loc = cagCoreHelper.getS3BucketFileLocation(order.code, "")
    println "S3 export folder=${loc?.get("S3_BUCKET_FOLDER_NAME") ?: loc?.S3_BUCKET_FOLDER_NAME} bucket=${loc?.get("S3_BUCKET_NAME") ?: loc?.S3_BUCKET_NAME}"
    if (docs.contains("ACK_SLIP")) {
        order.consignments?.each { ConsignmentModel consignment ->
            try {
                println "Generating ACK slip for consignment ${consignment.code}"
                cagInvoiceReportService.generateInvoiceReportPdf(consignment, consignment.code, order.store, loc)
                println "ACK generated ${consignment.code}"
            } catch (Exception e) {
                println "ACK generate failed ${consignment.code}: ${e.message}"
                e.printStackTrace(System.out)
            }
        }
    }
    if (docs.contains("INDIVIDUAL_PICK_SLIP")) {
        def ids = miraklIds(order)
        if (ids.isEmpty()) {
            println "SKIP pick slip: no miraklOrderId on consignment entries"
        } else {
            try {
                String joined = ids.join(",")
                println "Generating individual pick slip for mirakl ${joined}"
                File pdf = cagPdfPickListService.generateTenantPickListPDF(joined)
                if (pdf != null) {
                    String folder = loc?.get("S3_BUCKET_FOLDER_NAME") ?: loc?.S3_BUCKET_FOLDER_NAME
                    if (StringUtils.isNotBlank(folder)) {
                        cagPdfService.exportPDFToS3Bucket(pdf, folder)
                    }
                    println "Pick slip file=${pdf.name} path=${pdf.absolutePath}"
                    println "INDIVIDUAL_PICK_SLIP: ${pdf.absolutePath}"
                } else {
                    println "Pick slip generator returned null"
                }
            } catch (Exception e) {
                println "Pick slip generate failed: ${e.message}"
                e.printStackTrace(System.out)
            }
        }
    }
}

void listPdfs(OrderModel order, List<String> docs) {
    String prefix = orderPrefix(order)
    println "S3 prefix: ${prefix}"
    searchIntegrationS3(prefix)
    searchMediaFolderS3(prefix)
    order.consignments?.each { ConsignmentModel consignment ->
        collectItemMedia("consignment ${consignment.code}", consignment)
    }
    println "Emitted ${seen.size()} PDF location(s)"
}

void withTesterRecipient(OrderModel order, Closure body) {
    if (DRY_RUN || StringUtils.isBlank(OVERRIDE_EMAIL)) {
        body.call()
        return
    }
    List swaps = []
    collectUsers(order).each { UserModel user ->
        if (user == null || OVERRIDE_EMAIL.equalsIgnoreCase(user.uid)) {
            return
        }
        String original = user.uid
        try {
            user.setUid(OVERRIDE_EMAIL)
            modelService.save(user)
            swaps << [user: user, uid: original]
            println "RETARGET uid ${original} -> ${OVERRIDE_EMAIL}"
        } catch (Exception e) {
            println "WARN: could not retarget ${original}: ${e.message}"
            try {
                user.setUid(original)
                modelService.save(user)
            } catch (Exception ignored) {
            }
        }
    }
    try {
        body.call()
    } finally {
        swaps.reverseEach { Map row ->
            try {
                UserModel user = row.user as UserModel
                user.setUid(row.uid as String)
                modelService.save(user)
                println "RESTORED uid ${row.uid}"
            } catch (Exception e) {
                println "ERROR restoring uid ${row.uid}: ${e.message}"
            }
        }
    }
}

List collectUsers(OrderModel order) {
    LinkedHashMap<String, UserModel> users = new LinkedHashMap<>()
    if (order.user instanceof UserModel) {
        users.put(order.user.pk.toString(), order.user)
    }
    order.weShopOrders?.each { wo ->
        if (wo.customer != null) {
            users.put(wo.customer.pk.toString(), wo.customer)
        }
    }
    order.shopTogether?.weShopCarts?.each { wsc ->
        if (wsc.customer != null) {
            users.put(wsc.customer.pk.toString(), wsc.customer)
        }
    }
    return new ArrayList(users.values())
}

void forEachLang(def item, Closure body) {
    def original = item.getLanguage()
    LANGS.each { iso ->
        def lang = resolveLang(iso)
        if (lang == null) {
            println "SKIP lang ${iso}: LanguageModel not found"
            return
        }
        println "-- lang ${iso} (${lang.isocode}) --"
        if (!DRY_RUN) {
            item.setLanguage(lang)
            modelService.save(item)
            modelService.refresh(item)
        }
        try {
            body.call(iso, lang)
        } finally {
            if (!DRY_RUN && original != null) {
                item.setLanguage(original)
                modelService.save(item)
            }
        }
    }
}

LanguageModel resolveLang(String iso) {
    def tried = [iso]
    if ("zh".equalsIgnoreCase(iso)) {
        tried.add("zh_CN")
        tried.add("zh_TW")
    }
    for (String code : tried) {
        try {
            return commonI18NService.getLanguage(code)
        } catch (Exception ignored) {
        }
    }
    return null
}

void startOrderProcess(OrderModel order, String processName) {
    startProcess(processName, { code, name ->
        OrderProcessModel p = businessProcessService.createProcess(code, name)
        p.setOrder(order)
        return p
    })
}

void startConsignmentProcess(ConsignmentModel consignment, String processName) {
    startProcess(processName, { code, name ->
        ConsignmentProcessModel p = businessProcessService.createProcess(code, name)
        p.setConsignment(consignment)
        return p
    })
}

void startProcess(String processName, Closure factory) {
    def processCode = processName + "-" + System.currentTimeMillis()
    if (DRY_RUN) {
        println "DRY_RUN: would start ${processName} as ${processCode} to=${OVERRIDE_EMAIL ?: "shopper uid"}"
        return
    }
    def process = factory.call(processCode, processName)
    modelService.save(process)
    businessProcessService.startProcess(process)
    println "STARTED ${processCode}"
    waitForProcess(processCode)
}

void waitForProcess(String processCode) {
    int waited = 0
    while (waited < WAIT_SECONDS) {
        Thread.sleep(1000)
        waited++
        def query = new FlexibleSearchQuery("SELECT {pk} FROM {BusinessProcess} WHERE {code}=?code")
        query.addQueryParameter("code", processCode)
        query.setCount(1)
        def result = flexibleSearchService.search(query)
        if (result.getResult().isEmpty()) {
            continue
        }
        BusinessProcessModel process = result.getResult().get(0)
        modelService.refresh(process)
        def state = process.getState()
        println "  state=${state} (${waited}s)"
        if (state == ProcessState.SUCCEEDED || state == ProcessState.ERROR || state == ProcessState.FAILED) {
            return
        }
    }
    println "  still running after ${WAIT_SECONDS}s — check ${processCode} in HAC"
}

boolean isWeShop(OrderModel order) {
    return BooleanUtils.isTrue(order.weShop) || CollectionUtils.isNotEmpty(order.weShopOrders)
}

boolean hasCheckout(OrderModel order, boolean traveller) {
    def consignments = order.getConsignments()
    if (consignments == null) {
        return false
    }
    return consignments.any { c ->
        if (c.getCheckoutType() == null) {
            return false
        }
        def code = c.getCheckoutType().getCode()
        return traveller ? CagCoreUtils.hasTravellerCheckoutType(code) : CagCoreUtils.hasNonTravellerCheckoutType(code)
    }
}

ConsignmentModel landside(OrderModel order) {
    return order.consignments?.find { it.checkoutType == CheckoutType.LANDSIDE }
}

List buyers(OrderModel order) {
    return order.weShopOrders?.findAll { !it.isShopper() } ?: []
}

List buyersFromList(ShopTogetherModel st) {
    return st?.weShopCarts?.findAll { !it.isShopper() }?.collect { it.customer?.uid }?.findAll { it } ?: []
}

AbstractCouponModel findCoupon(OrderModel order) {
    def codes = order.appliedCouponCodes
    if (codes == null || codes.isEmpty()) {
        return null
    }
    for (String code : codes) {
        try {
            def opt = couponService.getCouponForCode(code)
            if (opt != null && opt.isPresent()) {
                return opt.get()
            }
        } catch (Exception ignored) {
        }
    }
    return null
}

ReturnRequestModel findReturn(OrderModel order) {
    def requests = order.returnRequests
    if (requests == null || requests.isEmpty()) {
        return null
    }
    return requests.sort { a, b -> b.modifiedtime <=> a.modifiedtime }.first()
}

List miraklIds(OrderModel order) {
    LinkedHashSet<String> ids = new LinkedHashSet<>()
    order.consignments?.each { ConsignmentModel c ->
        c.consignmentEntries?.each { ConsignmentEntryModel e ->
            if (StringUtils.isNotBlank(e.miraklOrderId)) {
                ids.add(e.miraklOrderId)
            }
        }
    }
    return new ArrayList(ids)
}

CartModel findShopTogetherSessionCart(ShopTogetherModel st) {
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {Cart} WHERE {shopTogether}=?st ORDER BY {modifiedtime} DESC")
    query.addQueryParameter("st", st)
    query.setCount(1)
    def result = flexibleSearchService.search(query)
    return result.getResult().isEmpty() ? null : result.getResult().get(0)
}

OrderModel findOrder(String orderCode) {
    FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code} = ?code ORDER BY {creationtime} DESC")
    query.addQueryParameter("code", orderCode)
    List<OrderModel> result = flexibleSearchService.search(query).result
    return CollectionUtils.isEmpty(result) ? null : result.get(0)
}

String orderPrefix(OrderModel order) {
    Date created = order.creationtime ?: new Date()
    SimpleDateFormat year = new SimpleDateFormat("yyyy", Locale.ENGLISH)
    SimpleDateFormat month = new SimpleDateFormat("MMMM", Locale.ENGLISH)
    SimpleDateFormat day = new SimpleDateFormat("dd", Locale.ENGLISH)
    return "${ENV_FOLDER}/${year.format(created)}/${month.format(created)}/${day.format(created)}/${order.code}/"
}

void searchIntegrationS3(String prefix) {
    try {
        FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {BatchFileIntegration}")
        query.setCount(40)
        Set seenBuckets = new HashSet()
        flexibleSearchService.search(query).result.each { BatchFileIntegrationModel integration ->
            Map loc = integrationLocation(integration)
            if (StringUtils.isBlank(loc.bucket) || !seenBuckets.add(loc.bucket as String)) {
                return
            }
            println "S3 integration ${integration.integrationCode}: bucket=${loc.bucket}"
            listPrefix(loc, prefix)
        }
    } catch (Exception e) {
        println "Integration S3 scan skipped: ${e.message}"
    }
}

void searchMediaFolderS3(String prefix) {
    try {
        FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {MediaFolder}")
        query.setCount(30)
        flexibleSearchService.search(query).result.each { MediaFolderModel folder ->
            Map loc = folderLocation(folder)
            if (StringUtils.isBlank(loc.bucket) && loc.folderClient == null) {
                return
            }
            println "S3 media folder ${folder.qualifier}: bucket=${loc.bucket}"
            listPrefix(loc, prefix)
        }
    } catch (Exception e) {
        println "MediaFolder S3 scan skipped: ${e.message}"
    }
}

void listPrefix(Map base, String prefix) {
    AmazonS3 client = s3Client(base)
    if (client == null || StringUtils.isBlank(base.bucket)) {
        return
    }
    String bucket = base.bucket as String
    try {
        ObjectListing listing = client.listObjects(bucket, prefix)
        int page = 0
        while (listing != null && page < 5) {
            listing.objectSummaries.each { S3ObjectSummary summary ->
                String key = summary.key
                if (key.endsWith("/")) {
                    return
                }
                String name = key.contains("/") ? key.substring(key.lastIndexOf("/") + 1) : key
                String kind = classify(name)
                if (!wantedDocs.contains(kind) && !"OTHER".equals(kind)) {
                    return
                }
                if (!looksLikePdf(name, "")) {
                    return
                }
                Map hit = new HashMap(base)
                hit.key = key
                hit.fileName = name
                hit.existsOnS3 = true
                hit.size = summary.size
                emitHit(kind == "OTHER" ? "PDF" : kind, hit)
            }
            if (!listing.truncated) {
                break
            }
            listing = client.listNextBatchOfObjects(listing)
            page++
        }
    } catch (Exception e) {
        println "S3 list failed ${bucket}/${prefix}: ${e.message}"
    }
}

void collectItemMedia(String source, def item) {
    ["customerAckSlip", "ackSlip", "deliveryAckSlip", "pickList", "pickSlip"].each { String attr ->
        try {
            def media = item.invokeMethod("get" + attr.capitalize(), null)
            if (media instanceof MediaModel) {
                emitHit(classify(media.realFileName ?: media.code), locationFromMedia(media, source))
            }
        } catch (Exception ignored) {
        }
    }
}

Map locationFromMedia(MediaModel media, String source) {
    Map loc = [
            fileName : media.realFileName ?: media.code,
            key      : media.location,
            mediaUrl : media.URL,
            mediaCode: media.code,
            mime     : media.mime,
            source   : source,
            existsOnS3: false
    ]
    if (media.folder != null) {
        loc.putAll(folderLocation(media.folder).findAll { k, v -> v != null && StringUtils.isNotBlank(v.toString()) })
    }
    return loc
}

Map folderLocation(MediaFolderModel folder) {
    Map loc = [:]
    if (folder == null) {
        return loc
    }
    try {
        loc.folderClient = s3StorageServiceFactory.getS3ServiceForFolder(folder)
    } catch (Exception ignored) {
    }
    ["getS3BucketIdForFolder", "getBucketIdForFolder", "getS3BucketForFolder"].each { String method ->
        try {
            def bucket = s3StorageServiceFactory.invokeMethod(method, folder)
            if (bucket) {
                loc.bucket = bucket.toString()
            }
        } catch (Exception ignored) {
        }
    }
    return loc
}

Map integrationLocation(BatchFileIntegrationModel integration) {
    Map<String, String> cfg = integration.customConfiguration ?: [:]
    return [
            accessKey: cfg.get(BornintegrationsConstants.S3Bucket.ACCESS_KEY_NAME),
            secretKey: cfg.get(BornintegrationsConstants.S3Bucket.SECRET_ACCESS_KEY_NAME),
            endpoint : cfg.get(BornintegrationsConstants.S3Bucket.ENDPOINT_NAME),
            bucket   : cfg.get(BornintegrationsConstants.S3Bucket.BUCKET_NAME)
    ]
}

void emitHit(String kind, Map loc) {
    String key = loc.key ?: loc.fileName ?: ""
    String s3 = StringUtils.isNotBlank(loc.bucket) ? "s3://${loc.bucket}/${key}" : (loc.mediaUrl ?: key)
    String unique = kind + "|" + s3
    if (!seen.add(unique) || StringUtils.isBlank(s3)) {
        return
    }
    String url = presign(loc)
    if (!url) {
        url = loc.mediaUrl ?: ""
    }
    String body = [
            url ? "url=${url}" : null,
            loc.mediaCode ? "mediaCode=${loc.mediaCode}" : null,
            loc.source ? "source=${loc.source}" : null
    ].findAll { it }.join("\n")
    String safeKind = (kind ?: "PDF").replaceAll("\\s+", "_")
    String rawName = (loc.fileName ?: "")
    println "${safeKind}: ${s3}"
    println "###BEGIN_FILE### kind=${safeKind} name=${token(rawName ?: s3)} s3=${token(s3)} ${s3Attrs(loc, s3)} truncated=false bytes=${(body ?: "").length()}"
    println body
    println "###END_FILE###"
    println "###S3_LOCATION### kind=${safeKind} s3=${token(s3)} ${s3Attrs(loc, s3)}"
}

String presign(Map loc) {
    if (!PRESIGN || StringUtils.isBlank(loc.bucket) || StringUtils.isBlank(loc.key)) {
        return ""
    }
    try {
        AmazonS3 client = s3Client(loc)
        if (client == null) {
            return ""
        }
        Date expiry = new Date(System.currentTimeMillis() + 15L * 60L * 1000L)
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(loc.bucket as String, loc.key as String)
                .withMethod(HttpMethod.GET)
                .withExpiration(expiry)
        return client.generatePresignedUrl(request).toString()
    } catch (Exception e) {
        println "Presign failed ${loc.key}: ${e.message}"
        return ""
    }
}

AmazonS3 s3Client(Map loc) {
    if (loc.folderClient instanceof AmazonS3) {
        return (AmazonS3) loc.folderClient
    }
    if (StringUtils.isBlank(loc.accessKey) || StringUtils.isBlank(loc.secretKey) || StringUtils.isBlank(loc.endpoint)) {
        return null
    }
    return s3StorageServiceFactory.getS3Service(loc.accessKey as String, loc.secretKey as String, loc.endpoint as String)
}

String classify(String name) {
    String n = (name ?: "").toLowerCase()
    for (Map rule : KIND_RULES) {
        if ((rule.tokens as List).any { n.contains(it as String) }) {
            return rule.id as String
        }
    }
    return "OTHER"
}

boolean looksLikePdf(String name, String mime) {
    String n = (name ?: "").toLowerCase()
    String m = (mime ?: "").toLowerCase()
    return n.contains(".pdf") || m.contains("pdf")
}

String s3Attrs(Map loc, String s3) {
    String bucket = loc?.bucket ?: ""
    String folder = loc?.folder ?: ""
    String key = loc?.key ?: ""
    String endpoint = loc?.endpoint ?: ""
    if (!bucket && s3?.startsWith("s3://")) {
        String path = s3.substring(5)
        int slash = path.indexOf("/")
        bucket = slash < 0 ? path : path.substring(0, slash)
        key = slash < 0 ? key : path.substring(slash + 1)
    }
    if (!folder && key && key.contains("/")) {
        folder = key.substring(0, key.lastIndexOf("/"))
    }
    return "bucket=${token(bucket)} folder=${token(folder)} key=${token(key)} endpoint=${token(endpoint)} file=${token(loc?.fileName)}"
}

String token(Object value) {
    String text = value == null ? "" : value.toString().trim().replace("\r", "").replace("\n", "")
    return text.replace("%", "%25").replace(" ", "%20")
}
