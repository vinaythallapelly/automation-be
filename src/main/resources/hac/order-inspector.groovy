import groovy.json.JsonOutput
import de.hybris.platform.core.model.order.AbstractOrderEntryModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordersplitting.model.ConsignmentEntryModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.returns.model.ReturnEntryModel
import de.hybris.platform.returns.model.ReturnRequestModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

@Field String ORDER_CODE = "__ORDER_CODE__"
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")

def prop(obj, String name) {
    if (obj == null) {
        return null
    }
    try {
        return obj.getProperty(name)
    } catch (Exception ignored) {
    }
    try {
        return obj.getAttribute(name)
    } catch (Exception ignored) {
    }
    return null
}

def helperAmount(String method, obj) {
    if (obj == null || method == null || method.isEmpty()) {
        return null
    }
    try {
        def value = obj.invokeMethod(method)
        if (value instanceof Number) {
            return money(value)
        }
    } catch (Exception ignored) {
    }
    def beans = ["cagBcrsHelper", "bcrsHelper", "defaultBcrsHelper", "bcrsCalculationService"]
    for (beanName in beans) {
        try {
            def bean = spring.getBean(beanName)
            def value = bean.invokeMethod(method, obj)
            if (value instanceof Number) {
                return money(value)
            }
        } catch (Exception ignored) {
        }
    }
    return null
}

def money(v) {
    if (v == null) {
        return 0.0d
    }
    try {
        return Math.round(((Number) v).doubleValue() * 100d) / 100d
    } catch (ignored) {
        return 0.0d
    }
}

def firstNamedMoney(obj, List names) {
    for (name in names) {
        def value = prop(obj, name)
        if (value != null) {
            return money(value)
        }
    }
    return null
}

def firstHelper(obj, List methods) {
    for (method in methods) {
        def value = helperAmount(method, obj)
        if (value != null) {
            return value
        }
    }
    return null
}

def unpaidBcrs(double deposit, double paidCr, double paidEvs) {
    return money(Math.max(0d, deposit - paidCr - paidEvs))
}

def cashPayable(double product, double discounts, double bcrs, double cr, double evs, double delivery = 0d, double tax = 0d) {
    def net = money(Math.max(0d, product - discounts))
    return money(Math.max(0d, net + bcrs + delivery + tax - cr - evs))
}

def leftoverCover(double productBeforeCrevs, double cr, double evs, double bcrs) {
    def remaining = money(Math.max(0d, productBeforeCrevs))
    def crToProduct = money(Math.min(cr, remaining))
    remaining = money(Math.max(0d, remaining - crToProduct))
    def paidCr = money(Math.min(money(cr - crToProduct), bcrs))
    def remainingBcrs = money(Math.max(0d, bcrs - paidCr))
    def evsLeftover = money(Math.max(0d, evs - Math.min(evs, remaining)))
    def paidEvs = money(Math.min(evsLeftover, remainingBcrs))
    return [paidCr: paidCr, paidEvs: paidEvs, unpaid: unpaidBcrs(bcrs, paidCr, paidEvs)]
}

def text(v) {
    return v == null ? "" : String.valueOf(v)
}

def codeOf(v) {
    if (v == null) {
        return ""
    }
    def code = prop(v, "code")
    return code == null ? String.valueOf(v) : String.valueOf(code)
}

def fmt(date) {
    if (date == null) {
        return ""
    }
    try {
        if (date instanceof CharSequence) {
            return String.valueOf(date)
        }
        if (date instanceof java.util.Calendar) {
            date = date.getTime()
        }
        if (date instanceof java.util.Date) {
            return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format((java.util.Date) date)
        }
        if (date instanceof java.time.temporal.TemporalAccessor) {
            return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").format(date)
        }
        return String.valueOf(date)
    } catch (Exception ignored) {
        return String.valueOf(date)
    }
}

def airport(a) {
    if (a == null) {
        return ""
    }
    return text(prop(a, "portCode") ?: prop(a, "code") ?: prop(a, "name") ?: a)
}

def flight(f) {
    if (f == null) {
        return null
    }
    return [
        flightNumber : text(prop(f, "flightNumber")),
        scheduledTime: fmt(prop(f, "scheduledTime")),
        departure    : airport(prop(f, "departureAirport")),
        arrival      : airport(prop(f, "arrivalAirport")),
        dummy        : Boolean.TRUE.equals(prop(f, "dummyFlight"))
    ]
}

def address(a) {
    if (a == null) {
        return null
    }
    return [
        name       : [text(prop(a, "firstname")), text(prop(a, "lastname"))].findAll { it }.join(" ").trim(),
        line1      : text(prop(a, "line1")),
        line2      : text(prop(a, "line2")),
        town       : text(prop(a, "town")),
        postalCode : text(prop(a, "postalcode")),
        country    : codeOf(prop(a, "country")),
        phone      : text(prop(a, "phone1") ?: prop(a, "phone2") ?: prop(a, "cellphone"))
    ]
}

def sourceCode(v) {
    return text(codeOf(v) ?: v).toUpperCase()
}

def sourceLabel(code) {
    def c = sourceCode(code)
    if (c == "SAP") {
        return "Storefront (customer)"
    }
    if (c == "SAP_CS") {
        return "CS / SAP Backoffice"
    }
    if (c == "FLUENT") {
        return "Middleware"
    }
    if (c == "MIRAKL") {
        return "TREX"
    }
    if (c.contains("TSF")) {
        return "TSF"
    }
    if (c.contains("WMS")) {
        return "WMS"
    }
    return c ? c : "Unknown"
}

def discountRows(values) {
    def rows = []
    try {
        (values ?: []).each { dv ->
            def amount = money(prop(dv, "appliedValue") ?: prop(dv, "value"))
            if (amount != 0d || text(prop(dv, "code"))) {
                rows << [
                    code  : text(prop(dv, "code")),
                    value : amount
                ]
            }
        }
    } catch (ignored) {
    }
    return rows
}

def promotionDump(order) {
    def rows = []
    try {
        (prop(order, "allPromotionResults") ?: []).each { pr ->
            def promo = prop(pr, "promotion")
            rows << [
                code : text(prop(promo, "code") ?: prop(pr, "code")),
                name : text(prop(promo, "name") ?: prop(promo, "title") ?: prop(promo, "code")),
                type : text(prop(promo, "promotionType") ?: "promotion")
            ]
        }
    } catch (ignored) {
    }
    discountRows(prop(order, "discountValues")).each { rows << (it + [type: "discountValue"]) }
    discountRows(prop(order, "globalDiscountValues")).each { rows << (it + [type: "orderDiscount"]) }
    try {
        (prop(order, "appliedCouponCodes") ?: []).each { code ->
            rows << [code: text(code), name: text(code), type: "coupon"]
        }
    } catch (ignored) {
    }
    return rows
}

def entryDump(AbstractOrderEntryModel e) {
    def product = prop(e, "product")
    def offer = prop(e, "offer")
    def shop = prop(offer, "shop")
    def bcrs = money(prop(e, "totalBcrsDeposit") ?: prop(e, "bcrsAmount"))
    def tenant = money(prop(e, "tenantDiscount"))
    def cag = money(prop(e, "cagDiscount"))
    def promo = money(prop(e, "promoDiscountAmount"))
    def line = money(prop(e, "totalPrice"))
    def cr = money(prop(e, "appliedCRAmount"))
    def evs = money(prop(e, "appliedSkyTraxVoucherAmount"))
    def paidCr = money(prop(e, "bcrsPaidViaCr"))
    def paidEvs = money(prop(e, "bcrsPaidViaEvs"))
    def unpaid = unpaidBcrs(bcrs, paidCr, paidEvs)
    def discounts = money(tenant + cag + promo)
    return [
        entryNumber     : prop(e, "entryNumber"),
        productCode     : text(prop(product, "code")),
        productName     : text(prop(e, "productName") ?: prop(product, "name")),
        brand           : text(prop(e, "brand")),
        offerId         : text(prop(offer, "id") ?: prop(offer, "code")),
        merchant        : text(prop(shop, "name")),
        checkoutType    : text(prop(e, "checkoutType")),
        quantity        : prop(e, "quantity") == null ? 0 : ((Number) prop(e, "quantity")).longValue(),
        basePrice       : money(prop(e, "basePrice")),
        totalPrice      : line,
        appliedCR       : cr,
        tenantDiscount  : tenant,
        cagDiscount     : cag,
        promoDiscount   : promo,
        discountTotal   : money(tenant + cag + promo),
        bcrs            : bcrs,
        bcrsPaidViaCr   : paidCr,
        bcrsPaidViaEvs  : paidEvs,
        unpaidBcrs      : unpaid,
        payable         : cashPayable(line, discounts, bcrs, cr, evs),
        bcrsEligible    : bcrs > 0d || Boolean.TRUE.equals(prop(offer, "eligibleForBcrs") ?: prop(e, "bcrsEntry")),
        evs             : evs,
        gstAbsorbed     : Boolean.TRUE.equals(prop(e, "gstAbsorbed")),
        gstExempt       : Boolean.TRUE.equals(prop(e, "gstExempt")),
        discounts       : discountRows(prop(e, "discountValues"))
    ]
}

def consignmentDump(ConsignmentModel c) {
    def entries = []
    double productTotal = 0d
    double bcrsTotal = 0d
    double crTotal = 0d
    double evsTotal = 0d
    double tenantTotal = 0d
    double cagTotal = 0d
    double promoTotal = 0d
    int bcrsLines = 0
    String checkoutType = ""
    (c.consignmentEntries ?: []).each { ConsignmentEntryModel ce ->
        def orderEntry = ce.orderEntry
        def row = orderEntry == null ? [:] : entryDump(orderEntry)
        row.shippedQuantity = ce.shippedQuantity == null ? 0 : ce.shippedQuantity.longValue()
        row.consignmentQuantity = ce.quantity == null ? 0 : ce.quantity.longValue()
        if (!checkoutType && row.checkoutType) {
            checkoutType = row.checkoutType
        }
        productTotal += (row.totalPrice ?: 0d)
        bcrsTotal += (row.bcrs ?: 0d)
        crTotal += (row.appliedCR ?: 0d)
        evsTotal += (row.evs ?: 0d)
        tenantTotal += (row.tenantDiscount ?: 0d)
        cagTotal += (row.cagDiscount ?: 0d)
        promoTotal += (row.promoDiscount ?: 0d)
        if ((row.bcrs ?: 0d) > 0d || row.bcrsEligible) {
            bcrsLines += 1
        }
        entries << row
    }
    def slot = prop(c, "deliverySlot")
    def paidCr = money(entries.sum { it.bcrsPaidViaCr ?: 0d } ?: 0d)
    def paidEvs = money(entries.sum { it.bcrsPaidViaEvs ?: 0d } ?: 0d)
    def unpaid = money(entries.sum { it.unpaidBcrs ?: 0d } ?: 0d)
    def cr = money(prop(c, "appliedCRAmount") ?: crTotal)
    def evs = money(evsTotal)
    def delivery = money(prop(c, "deliveryCost"))
    def hybrisTotal = money(prop(c, "consignmentTotalPrice"))
    def discounts = money(tenantTotal + cagTotal + promoTotal)
    return [
        code              : text(prop(c, "code")),
        status            : codeOf(prop(c, "status")),
        warehouse         : text(prop(prop(c, "warehouse"), "code")),
        checkoutType      : checkoutType,
        deliveryMode      : codeOf(prop(c, "shippingMode") ?: prop(c, "deliveryMode")),
        deliverySlot      : slot == null ? "" : text(prop(slot, "name") ?: prop(slot, "code")),
        deliveryCost      : delivery,
        consignmentTotal  : hybrisTotal,
        appliedCR         : cr,
        promoDiscount     : money(prop(c, "appliedPromotionDiscount") ?: promoTotal),
        tenantDiscount    : money(tenantTotal),
        cagDiscount       : money(cagTotal),
        discountTotal     : money(tenantTotal + cagTotal + promoTotal),
        productTotal      : money(productTotal),
        bcrs              : money(bcrsTotal),
        bcrsPaidViaCr     : paidCr,
        bcrsPaidViaEvs    : paidEvs,
        unpaidBcrs        : unpaid,
        payable           : cashPayable(productTotal, discounts, bcrsTotal, cr, evs, delivery),
        bcrsLines         : bcrsLines,
        evs               : evs,
        trackingId        : text(prop(c, "trackingID") ?: prop(c, "trackingId")),
        trackingUrl       : text(prop(c, "trackingUrl") ?: prop(c, "trackingURL")),
        middlewareID      : text(prop(c, "middlewareID") ?: prop(c, "middleWareID") ?: prop(c, "fluentEntityId") ?: prop(c, "fluentId")),
        shippingAddress   : address(prop(c, "shippingAddress")),
        entries           : entries
    ]
}

def lostBcrsCrNames() {
    return ["lostBcrsDepositViaCr", "lostBcrsDepositViaCR", "lostBcrsViaCr", "lostBcrsPaidViaCr", "lostBCRSDepositViaCR"]
}

def lostBcrsEvsNames() {
    return ["lostBcrsDepositViaEvs", "lostBcrsDepositViaEVS", "lostBcrsViaEvs", "lostBcrsPaidViaEvs", "lostBCRSDepositViaEVS"]
}

def lostBcrsCashNames() {
    return ["lostBcrsDepositViaAmount", "lostBcrsViaAmount", "lostBcrsDepositAmount", "unpaidBcrsAmount", "lostBCRSDepositViaAmount"]
}

def bcrsRefundNames() {
    return ["bcrsDepositRefundAmount", "bcrsRefundAmount", "refundBcrsAmount", "bcrsDepositRefund"]
}

def namedOrHelper(obj, List names, List helpers) {
    def value = firstNamedMoney(obj, names)
    if (value != null) {
        return value
    }
    return firstHelper(obj, helpers)
}

def returnDump(ReturnRequestModel r) {
    def source = prop(r, "source")
    def sourceRaw = sourceCode(source)
    def headerLostCr = namedOrHelper(r, lostBcrsCrNames(), ["getLostBcrsDepositViaCr", "getLostBcrsPaidViaCrRefundAmount"])
    def headerLostEvs = namedOrHelper(r, lostBcrsEvsNames(), ["getLostBcrsDepositViaEvs", "getLostBcrsPaidViaEvsRefundAmount"])
    def headerLostCash = namedOrHelper(r, lostBcrsCashNames(), ["getLostBcrsDepositViaAmount", "getLostBcrsDepositViaAmountRefundAmount"])
    def headerBcrsRefund = firstNamedMoney(r, bcrsRefundNames())
    def headerRefundBcrs = prop(r, "refundBcrs")
    def entries = []
    double entryRefund = 0d
    double entryBcrs = 0d
    double entryPaid = 0d
    (r.returnEntries ?: []).each { ReturnEntryModel re ->
        def oe = re.orderEntry
        def origDump = oe == null ? [:] : entryDump(oe)
        def qty = re.expectedQuantity == null ? 0 : re.expectedQuantity.longValue()
        def origQty = origDump.quantity ?: 0
        def ratio = (origQty > 0) ? (qty / (origQty as double)) : 1d
        def unit = money(prop(re, "unitBasePrice") ?: origDump.basePrice)
        def productRefund = money(prop(re, "refundAmount") ?: (unit * qty))
        def originalBcrs = money((origDump.bcrs ?: 0d) * ratio)
        def bcrsRefundRaw = prop(re, "bcrsDepositRefundAmount")
        if (bcrsRefundRaw == null && headerBcrsRefund != null && money(headerBcrsRefund) < 0.009d) {
            bcrsRefundRaw = headerBcrsRefund
        }
        def bcrsRefunded = bcrsRefundRaw != null ? money(bcrsRefundRaw) : originalBcrs
        def refundBcrsFlag = prop(re, "refundBcrs")
        if (refundBcrsFlag == null) {
            refundBcrsFlag = headerRefundBcrs
        }
        def lostCr = namedOrHelper(re, lostBcrsCrNames(), ["getLostBcrsDepositViaCr", "getLostBcrsPaidViaCrRefundAmount"])
        def lostEvs = namedOrHelper(re, lostBcrsEvsNames(), ["getLostBcrsDepositViaEvs", "getLostBcrsPaidViaEvsRefundAmount"])
        def lostCash = namedOrHelper(re, lostBcrsCashNames(), ["getLostBcrsDepositViaAmount", "getLostBcrsDepositViaAmountRefundAmount"])
        def headerLostTotal = money((headerLostCr ?: 0d) + (headerLostEvs ?: 0d) + (headerLostCash ?: 0d))
        def lostTotal = money((lostCr ?: 0d) + (lostEvs ?: 0d) + (lostCash ?: 0d))
        def bcrsSkipped = Boolean.FALSE.equals(refundBcrsFlag)
        def paid = money(prop(re, "amountPayedToCustomer"))
        def crOriginal = money((origDump.appliedCR ?: 0d) * ratio)
        def crRefunded = firstNamedMoney(re, ["appliedCRAmount", "rewardsDiscountTotal", "refundRedeemCRAmount"])
        def cr = crRefunded != null ? crRefunded : crOriginal
        def evsOriginal = money((origDump.evs ?: 0d) * ratio)
        def evsRefunded = firstNamedMoney(re, ["skyTraxVoucherDiscountAmount", "skyTraxVoucherDiscountTotal", "appliedSkyTraxVoucherAmount", "evsAmount"])
        def evs = evsRefunded != null ? evsRefunded : evsOriginal
        def paidCr = helperAmount("getBcrsPaidViaCrRefundAmount", re)
        def paidEvs = helperAmount("getBcrsPaidViaEvsRefundAmount", re)
        if (paidCr == null) {
            paidCr = money((origDump.bcrsPaidViaCr ?: 0d) * ratio)
        }
        if (paidEvs == null) {
            paidEvs = money((origDump.bcrsPaidViaEvs ?: 0d) * ratio)
        }
        if (paidCr == null) {
            paidCr = 0.0d
        }
        if (paidEvs == null) {
            paidEvs = 0.0d
        }
        def unpaid = helperAmount("getUnpaidBcrsRefundAmount", re)
        if (unpaid == null) {
            unpaid = bcrsSkipped ? 0.0d : unpaidBcrs(bcrsRefunded, paidCr, paidEvs)
        }
        if (bcrsSkipped) {
            unpaid = 0.0d
        }
        def linePayable = paid
        if (!bcrsSkipped && paid < 0.009d && unpaid > 0.009d) {
            linePayable = unpaid
        }
        entryRefund += productRefund
        entryBcrs += originalBcrs
        entryPaid += paid
        entries << [
            productCode         : text(origDump.productCode ?: oe?.product?.code),
            productName         : text(origDump.productName ?: oe?.productName),
            offerId             : text(origDump.offerId),
            entryNumber         : origDump.entryNumber ?: oe?.entryNumber,
            originalQuantity    : origQty,
            expectedQuantity    : qty,
            receivedQuantity    : re.receivedQuantity == null ? 0 : re.receivedQuantity.longValue(),
            refundAmount        : productRefund,
            unitBasePrice       : unit,
            bcrs                : originalBcrs,
            bcrsRefunded        : bcrsRefunded,
            bcrsOriginal        : originalBcrs,
            refundBcrs          : refundBcrsFlag == null ? null : Boolean.TRUE.equals(refundBcrsFlag),
            bcrsSkipped         : bcrsSkipped,
            lostBcrsViaCr       : lostCr == null ? 0.0d : lostCr,
            lostBcrsViaEvs      : lostEvs == null ? 0.0d : lostEvs,
            lostBcrsViaAmount   : lostCash == null ? 0.0d : lostCash,
            bcrsPaidViaCr       : paidCr,
            bcrsPaidViaEvs      : paidEvs,
            unpaidBcrs          : unpaid,
            payable             : linePayable,
            bcrsEligible        : originalBcrs > 0d || origDump.bcrsEligible,
            paidToCustomer      : paid,
            appliedCR           : cr,
            appliedCROriginal   : crOriginal,
            appliedCRPersisted  : crRefunded,
            refundedCrPoints    : prop(re, "refundRedeemCRPoints") == null ? null : ((Number) prop(re, "refundRedeemCRPoints")).longValue(),
            evs                 : evs,
            evsOriginal         : evsOriginal,
            evsRefunded         : evsRefunded,
            tenantDiscount      : money(prop(re, "tenantDiscount") ?: ((origDump.tenantDiscount ?: 0d) * ratio)),
            cagDiscount         : money((origDump.cagDiscount ?: 0d) * ratio),
            promoDiscount       : money((origDump.promoDiscount ?: 0d) * ratio),
            gstAbsorbed         : origDump.gstAbsorbed,
            gstExempt           : origDump.gstExempt,
            status              : codeOf(prop(re, "status")),
            cancellationReason  : text(prop(re, "cancellationReason"))
        ]
    }
    def refundTotal = money(prop(r, "refundTotal"))
    def delivery = money(prop(r, "deliveryCost"))
    def cr = money(prop(r, "rewardsDiscountTotal"))
    def evs = money(prop(r, "skyTraxVoucherDiscountTotal"))
    def bcrs = money(prop(r, "bcrsDepositTotal") ?: entryBcrs)
    def skipped = entries.any { Boolean.TRUE.equals(it.bcrsSkipped) }
    def entryLostTotal = money(entries.sum { (it.lostBcrsViaCr ?: 0d) + (it.lostBcrsViaEvs ?: 0d) + (it.lostBcrsViaAmount ?: 0d) } ?: 0d)
    def headerLostTotal = money((headerLostCr ?: 0d) + (headerLostEvs ?: 0d) + (headerLostCash ?: 0d))
    if (entryLostTotal < 0.009d && headerLostTotal > 0.009d && entries) {
        def denom = money(entries.sum { it.bcrsOriginal ?: 0d } ?: 0d)
        entries.each { row ->
            def share = denom > 0.009d ? ((row.bcrsOriginal ?: 0d) / denom) : (1d / entries.size())
            row.lostBcrsViaCr = money((headerLostCr ?: 0d) * share)
            row.lostBcrsViaEvs = money((headerLostEvs ?: 0d) * share)
            row.lostBcrsViaAmount = money((headerLostCash ?: 0d) * share)
        }
        skipped = entries.any { Boolean.TRUE.equals(it.bcrsSkipped) }
    }
    def paidCr = helperAmount("getBcrsPaidViaCrRefundAmount", r)
    def paidEvs = helperAmount("getBcrsPaidViaEvsRefundAmount", r)
    def unpaid = helperAmount("getUnpaidBcrsRefundAmount", r)
    if (paidCr == null) {
        paidCr = money(entries.sum { it.bcrsPaidViaCr ?: 0d } ?: 0d)
    }
    if (paidEvs == null) {
        paidEvs = money(entries.sum { it.bcrsPaidViaEvs ?: 0d } ?: 0d)
    }
    if (unpaid == null) {
        unpaid = money(entries.sum { it.unpaidBcrs ?: 0d } ?: 0d)
        if (!skipped && unpaid == 0d && bcrs > 0d) {
            unpaid = unpaidBcrs(bcrs, paidCr, paidEvs)
        }
    }
    def payable = refundTotal
    if (!skipped && refundTotal < 0.009d && unpaid > 0.009d) {
        payable = unpaid
    }
    return [
        code              : text(prop(r, "code")),
        status            : codeOf(prop(r, "status")),
        consignmentCode   : text(prop(prop(r, "consignment"), "code")),
        fullCancellation  : Boolean.TRUE.equals(prop(r, "fullCancellation")),
        source            : sourceRaw == "MIRAKL" ? "TREX" : sourceRaw,
        sourceLabel       : sourceLabel(sourceRaw),
        reason            : text(prop(r, "reason")),
        comment           : text(prop(r, "comment")),
        refundTotal       : refundTotal,
        deliveryCost      : delivery,
        appliedCR         : cr,
        skytrax           : evs,
        bcrs              : bcrs,
        bcrsRefunded      : headerBcrsRefund != null ? money(headerBcrsRefund) : money(entries.sum { it.bcrsRefunded ?: 0d } ?: 0d),
        refundBcrs        : headerRefundBcrs == null ? null : Boolean.TRUE.equals(headerRefundBcrs),
        bcrsSkipped       : skipped,
        lostBcrsViaCr     : money((headerLostCr ?: 0d) ?: (entries.sum { it.lostBcrsViaCr ?: 0d } ?: 0d)),
        lostBcrsViaEvs    : money((headerLostEvs ?: 0d) ?: (entries.sum { it.lostBcrsViaEvs ?: 0d } ?: 0d)),
        lostBcrsViaAmount : money((headerLostCash ?: 0d) ?: (entries.sum { it.lostBcrsViaAmount ?: 0d } ?: 0d)),
        bcrsPaidViaCr     : paidCr,
        bcrsPaidViaEvs    : paidEvs,
        unpaidBcrs        : unpaid,
        payable           : payable,
        refundedCrPoints  : prop(r, "refundRedeemCRPoints") == null ? 0 : ((Number) prop(r, "refundRedeemCRPoints")).longValue(),
        tenantDiscount    : money(entries.sum { it.tenantDiscount ?: 0d } ?: 0d),
        cagDiscount       : money(entries.sum { it.cagDiscount ?: 0d } ?: 0d),
        promoDiscount     : money(entries.sum { it.promoDiscount ?: 0d } ?: 0d),
        entryCrTotal      : money(entries.sum { it.appliedCR ?: 0d } ?: 0d),
        entryEvsTotal     : money(entries.sum { it.evs ?: 0d } ?: 0d),
        entryRefundTotal  : money(entryRefund),
        entryBcrsTotal    : money(entryBcrs),
        entryPaidTotal    : money(entryPaid),
        created           : fmt(r.creationtime),
        entries           : entries
    ]
}

def printDump(payload) {
    println "###BEGIN_INSPECTOR###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_INSPECTOR###"
}

searchRestrictionService.disableSearchRestrictions()
try {
    if (!ORDER_CODE?.trim()) {
        printDump([error: "ORDER_CODE is required"])
        return
    }
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code}=?code")
    query.addQueryParameter("code", ORDER_CODE.trim())
    def result = flexibleSearchService.search(query)
    if (result.result.isEmpty()) {
        printDump([error: "Order not found: ${ORDER_CODE.trim()}"])
        return
    }
    OrderModel order = result.result.get(0) as OrderModel
    def consignments = (order.consignments ?: []).collect { consignmentDump(it as ConsignmentModel) }
        .sort { a, b -> String.valueOf(a.code) <=> String.valueOf(b.code) }
    def returns = (order.returnRequests ?: []).collect { returnDump(it as ReturnRequestModel) }
    double tenantSum = consignments.sum { it.tenantDiscount ?: 0d } ?: 0d
    double cagSum = consignments.sum { it.cagDiscount ?: 0d } ?: 0d
    double promoSum = consignments.sum { it.promoDiscount ?: 0d } ?: 0d
    int bcrsLines = consignments.sum { it.bcrsLines ?: 0 } ?: 0
    def bcrs = money(prop(order, "totalBcrsDeposit"))
    def cr = money(prop(order, "redemptionValue"))
    def evs = money(prop(order, "skyTraxVoucherAmount"))
    def paidCr = money(prop(order, "bcrsPaidViaCr"))
    def paidEvs = money(prop(order, "bcrsPaidViaEvs"))
    def unpaid = helperAmount("getUnpaidBcrsDeposit", order)
    if (unpaid == null) {
        if (paidCr > 0.009d || paidEvs > 0.009d) {
            unpaid = unpaidBcrs(bcrs, paidCr, paidEvs)
        } else {
            def productBefore = money(Math.max(0d, money(order.subtotal) + money(order.paymentCost)
                    - Math.max(0d, money(order.totalDiscounts) - cr - evs)))
            def cover = leftoverCover(productBefore, cr, evs, bcrs)
            paidCr = cover.paidCr
            paidEvs = cover.paidEvs
            unpaid = cover.unpaid
        }
    }
    def derivedPayable = cashPayable(money(order.subtotal), tenantSum + cagSum + promoSum, bcrs, cr, evs, money(order.deliveryCost), money(order.totalTax))
    def payable = derivedPayable
    printDump([
        code            : text(order.code),
        guid            : text(order.guid),
        status          : codeOf(order.status),
        user            : text(order.user?.uid),
        placed          : fmt(order.date ?: order.creationtime),
        paymentMode     : text(prop(order.paymentMode, "code") ?: order.paymentMode),
        deliveryMode    : codeOf(order.deliveryMode),
        currency        : codeOf(order.currency),
        subtotal        : money(order.subtotal),
        totalDiscounts  : money(order.totalDiscounts),
        tenantDiscount  : money(tenantSum),
        cagDiscount     : money(cagSum),
        promoDiscount   : money(promoSum),
        productDiscount : money(tenantSum + cagSum + promoSum),
        deliveryCost    : money(order.deliveryCost),
        totalTax        : money(order.totalTax),
        totalPrice      : money(order.totalPrice),
        payable         : payable,
        bcrs            : bcrs,
        bcrsPaidViaCr   : paidCr,
        bcrsPaidViaEvs  : paidEvs,
        unpaidBcrs      : unpaid,
        bcrsLines       : bcrsLines,
        crEarn          : prop(order, "crPoints") == null ? 0 : ((Number) prop(order, "crPoints")).longValue(),
        redeemedCR      : cr,
        skytrax         : evs,
        gstExempt       : Boolean.TRUE.equals(prop(order, "gstExempt")),
        promotions      : promotionDump(order),
        arrivalFlight   : flight(prop(order, "arrivalFlight")),
        departureFlight : flight(prop(order, "departureFlight")),
        homeDeliveryDate: fmt(prop(order, "homeDeliveryDate")),
        consignments    : consignments,
        returns         : returns
    ])
} catch (Exception ex) {
    printDump([error: "${ex.class.simpleName}: ${ex.message}"])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
