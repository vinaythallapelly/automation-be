/**
 * HAC Groovy. Commit mode OFF.
 * Same tally as the order-breakdown ledger: order totals, each return entry,
 * each return request, then each order line against its returns.
 */
import groovy.json.JsonOutput
import com.cag.core.enums.RefundSource
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

import java.math.BigDecimal
import java.math.RoundingMode

@Field String ORDER_CODE = "__ORDER_CODE__"
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")

final BigDecimal ZERO = new BigDecimal("0.00")
final BigDecimal CENT = new BigDecimal("0.01")
final List checks = []
final List failures = []
final List checkRecords = []

def money(value) {
    if (value == null) {
        return ZERO
    }
    return new BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP)
}
def txt(value) {
    return money(value).toPlainString()
}
def num(value) {
    return money(value).doubleValue()
}
def row(label, value) {
    return [label: label, value: num(value)]
}
def raw(obj, prop) {
    if (obj == null) {
        return null
    }
    try {
        return obj.getProperty(prop)
    } catch (Throwable ignored) {
    }
    try {
        return obj.getAttribute(prop)
    } catch (Throwable ignored) {
    }
    try {
        return obj."$prop"
    } catch (Throwable ignored) {
        return null
    }
}
def firstNamedMoney(obj, names) {
    for (name in names) {
        def value = raw(obj, name)
        if (value != null) {
            return money(value)
        }
    }
    return null
}
def share(value, qty, orderQty) {
    BigDecimal whole = money(value)
    long qtyLong = qty == null ? 0L : ((Number) qty).longValue()
    long orderLong = orderQty == null ? 0L : ((Number) orderQty).longValue()
    if (orderLong <= 0L || qtyLong <= 0L) {
        return ZERO
    }
    return whole.multiply(BigDecimal.valueOf(qtyLong)).divide(BigDecimal.valueOf(orderLong), 2, RoundingMode.HALF_UP)
}
def textOf(value) {
    if (value == null) {
        return ""
    }
    try {
        def code = value.code
        if (code != null) {
            return String.valueOf(code)
        }
    } catch (Throwable ignored) {
    }
    return String.valueOf(value)
}
def sourceCode(value) {
    return textOf(value).toUpperCase()
}
def sourceLabel(mapped) {
    if (!mapped) {
        return ""
    }
    if (mapped == "SAP") {
        return "Storefront"
    }
    if (mapped == "SAP_CS") {
        return "SAP CS"
    }
    if (mapped == "FLUENT") {
        return "Middleware"
    }
    if (mapped == "MIRAKL" || mapped == "TREX") {
        return "TREX"
    }
    if (String.valueOf(mapped).contains("TSF")) {
        return "TSF"
    }
    if (String.valueOf(mapped).contains("WMS")) {
        return "WMS"
    }
    return String.valueOf(mapped)
}
def returnSource(request) {
    def src = null
    try {
        src = request.getSource()
    } catch (Throwable ignored) {
        src = raw(request, "source")
    }
    def mapped = sourceCode(src)
    if (RefundSource.MIRAKL.equals(src) || mapped == "MIRAKL") {
        mapped = "TREX"
    }
    return [code: mapped, label: sourceLabel(mapped) ?: mapped]
}
def origQtyOf(entry) {
    if (entry?.quantity == null) {
        return 0L
    }
    return entry.quantity.longValue()
}
def promoOnReturn(ret, entry, qty) {
    long origQty = origQtyOf(entry)
    def tenantAmt = firstNamedMoney(ret, ["tenantDiscount"])
    if (tenantAmt == null) {
        tenantAmt = share(raw(entry, "tenantDiscount"), qty, origQty)
    }
    def cagAmt = firstNamedMoney(ret, ["cagDiscount"])
    if (cagAmt == null) {
        cagAmt = share(raw(entry, "cagDiscount"), qty, origQty)
    }
    def promoAmt = firstNamedMoney(ret, ["promoDiscountAmount", "promoDiscount"])
    if (promoAmt == null) {
        promoAmt = share(raw(entry, "promoDiscountAmount") ?: raw(entry, "promoDiscount"), qty, origQty)
    }
    return [
            tenant: tenantAmt,
            cag   : cagAmt,
            promo : promoAmt,
            total : tenantAmt.add(cagAmt).add(promoAmt).setScale(2, RoundingMode.HALF_UP)
    ]
}
def crOnReturn(ret, request, single) {
    def amount = firstNamedMoney(ret, ["appliedCRAmount", "refundRedeemCRAmount"]) ?: ZERO
    if (amount.compareTo(ZERO) == 0 && single) {
        amount = firstNamedMoney(request, ["rewardsDiscountTotal", "appliedCRAmount"]) ?: ZERO
    }
    return amount
}
def evsOnReturn(ret, request, single) {
    def amount = firstNamedMoney(ret, ["appliedSkyTraxVoucherAmount", "skyTraxVoucherDiscountAmount", "evsAmount"]) ?: ZERO
    if (amount.compareTo(ZERO) == 0 && single) {
        amount = firstNamedMoney(request, ["skyTraxVoucherDiscountTotal", "appliedSkyTraxVoucherAmount"]) ?: ZERO
    }
    return amount
}
def record(ok, message) {
    checks << ok
    checkRecords << [ok: ok, message: message]
    if (!ok) {
        failures << message
    }
    return ok
}
def sliceChecks(start) {
    return checkRecords.subList(start, checkRecords.size()).collect { [ok: it.ok, message: it.message] }
}
def returnedQty(ret) {
    Long received = raw(ret, "receivedQuantity") as Long
    if (received != null && received > 0L) {
        return received
    }
    Long expected = raw(ret, "expectedQuantity") as Long
    return expected != null ? expected : 0L
}
def printDump(payload) {
    println "###BEGIN_BREAKDOWN###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_BREAKDOWN###"
}
def fmt(value) {
    if (value == null) {
        return ""
    }
    try {
        return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(value)
    } catch (Throwable ignored) {
        return String.valueOf(value)
    }
}
def productNameOf(entry) {
    if (entry == null) {
        return ""
    }
    def named = raw(entry, "productName")
    if (named) {
        return String.valueOf(named)
    }
    try {
        return textOf(entry.product?.name) ?: textOf(entry.product?.code)
    } catch (Throwable ignored) {
        return textOf(entry.product?.code)
    }
}

searchRestrictionService.disableSearchRestrictions()
try {
    if (!ORDER_CODE?.trim()) {
        printDump([error: "ORDER_CODE is required"])
        return
    }
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code}=?code")
    query.addQueryParameter("code", ORDER_CODE.trim())
    def orders = flexibleSearchService.search(query).result
    if (!orders) {
        printDump([error: "Order not found: ${ORDER_CODE.trim()}"])
        return
    }
    OrderModel order = orders.get(0)

    def requests = (order.returnRequests ?: []).findAll { it != null }.sort { a, b ->
        Long at = a.creationtime != null ? a.creationtime.time : 0L
        Long bt = b.creationtime != null ? b.creationtime.time : 0L
        at <=> bt
    }
    def orderEntries = (order.entries ?: []).findAll { it != null }.sort { a, b ->
        (a.entryNumber ?: 0) <=> (b.entryNumber ?: 0)
    }

    BigDecimal subtotal = money(order.subtotal)
    BigDecimal delivery = money(order.deliveryCost)
    BigDecimal payment = money(order.paymentCost)
    BigDecimal discounts = money(order.totalDiscounts)
    BigDecimal orderDeposit = money(raw(order, "totalBcrsDeposit"))
    BigDecimal orderDepositCr = money(raw(order, "bcrsPaidViaCr"))
    BigDecimal orderDepositEvs = money(raw(order, "bcrsPaidViaEvs"))
    BigDecimal depositPaidByRewards = orderDepositCr.add(orderDepositEvs)
    BigDecimal unpaidDeposit = orderDeposit.subtract(depositPaidByRewards)
    if (unpaidDeposit.compareTo(ZERO) < 0) {
        unpaidDeposit = ZERO
    }
    unpaidDeposit = unpaidDeposit.setScale(2, RoundingMode.HALF_UP)
    BigDecimal afterDiscounts = subtotal.add(delivery).add(payment).subtract(discounts).setScale(2, RoundingMode.HALF_UP)
    BigDecimal builtTotalPrice = afterDiscounts.add(depositPaidByRewards).setScale(2, RoundingMode.HALF_UP)
    BigDecimal builtTotalWithDeposit = builtTotalPrice.add(unpaidDeposit).setScale(2, RoundingMode.HALF_UP)

    int orderCheckStart = checkRecords.size()
    record(builtTotalPrice.compareTo(money(order.totalPrice)) == 0,
            "Built order total ${txt(builtTotalPrice)} = stored totalPrice ${txt(order.totalPrice)}")
    record(builtTotalWithDeposit.compareTo(money(raw(order, "totalPriceIncludingBcrs"))) == 0,
            "Built total with deposit ${txt(builtTotalWithDeposit)} = stored totalPriceIncludingBcrs ${txt(raw(order, "totalPriceIncludingBcrs"))}")
    record(money(order.totalPrice).add(unpaidDeposit).compareTo(money(raw(order, "totalPriceIncludingBcrs"))) == 0,
            "totalPrice ${txt(order.totalPrice)} + card deposit ${txt(unpaidDeposit)} = totalPriceIncludingBcrs ${txt(raw(order, "totalPriceIncludingBcrs"))}")
    def orderBuiltChecks = sliceChecks(orderCheckStart)

    BigDecimal sumLineDeposit = ZERO
    BigDecimal sumLineDepositCr = ZERO
    BigDecimal sumLineDepositEvs = ZERO
    BigDecimal sumLineProduct = ZERO
    BigDecimal sumLineCr = ZERO
    BigDecimal sumLineEvs = ZERO
    def lineReports = []

    orderEntries.eachWithIndex { entry, index ->
        BigDecimal lineDeposit = money(raw(entry, "totalBcrsDeposit"))
        BigDecimal lineDepositCr = money(raw(entry, "bcrsPaidViaCr"))
        BigDecimal lineDepositEvs = money(raw(entry, "bcrsPaidViaEvs"))
        BigDecimal cardOnDeposit = lineDeposit.subtract(lineDepositCr).subtract(lineDepositEvs)
        if (cardOnDeposit.compareTo(ZERO) < 0) {
            cardOnDeposit = ZERO
        }
        cardOnDeposit = cardOnDeposit.setScale(2, RoundingMode.HALF_UP)
        BigDecimal lineProduct = money(entry.totalPrice)
        BigDecimal lineCr = money(raw(entry, "appliedCRAmount"))
        BigDecimal lineEvs = money(raw(entry, "appliedSkyTraxVoucherAmount"))
        def cashIncluding = raw(entry, "finalPaidAmountIncludingBcrs") != null ? raw(entry, "finalPaidAmountIncludingBcrs") : raw(entry, "finalPayedAmount")
        BigDecimal lineCash = money(cashIncluding)
        sumLineDeposit = sumLineDeposit.add(lineDeposit)
        sumLineDepositCr = sumLineDepositCr.add(lineDepositCr)
        sumLineDepositEvs = sumLineDepositEvs.add(lineDepositEvs)
        sumLineProduct = sumLineProduct.add(lineProduct)
        sumLineCr = sumLineCr.add(lineCr)
        sumLineEvs = sumLineEvs.add(lineEvs)

        boolean rewardsInsideDeposit = lineDepositCr.add(lineDepositEvs).compareTo(lineDeposit) <= 0
        int lineStart = checkRecords.size()
        record(rewardsInsideDeposit,
                "entry ${entry.entryNumber}: CR + SkyTrax on deposit ${txt(lineDepositCr.add(lineDepositEvs))} is within deposit ${txt(lineDeposit)}")
        lineReports << [
                index       : index + 1,
                total       : orderEntries.size(),
                entryNumber : entry.entryNumber,
                productCode : textOf(entry.product?.code),
                productName : productNameOf(entry),
                quantity    : entry.quantity == null ? 0L : entry.quantity.longValue(),
                bcrs        : Boolean.TRUE.equals(raw(entry, "bcrsEntry")),
                containers  : raw(entry, "totalBcrsContainers") == null ? 0 : ((Number) raw(entry, "totalBcrsContainers")).longValue(),
                unitPrice   : num(raw(entry, "adjustedBasePrice") != null ? raw(entry, "adjustedBasePrice") : entry.basePrice),
                productTotal: num(lineProduct),
                deposit     : num(lineDeposit),
                depositCr   : num(lineDepositCr),
                depositEvs  : num(lineDepositEvs),
                depositCard : num(cardOnDeposit),
                cr          : num(lineCr),
                evs         : num(lineEvs),
                cash        : num(lineCash),
                rows        : [
                        row("Unit price (basePrice)", entry.basePrice),
                        row("Adjusted unit price", raw(entry, "adjustedBasePrice")),
                        row("Line product total", lineProduct),
                        row("BCRS deposit", lineDeposit),
                        row("Deposit paid by CR", lineDepositCr),
                        row("Deposit paid by SkyTrax", lineDepositEvs),
                        row("Deposit paid by card", cardOnDeposit),
                        row("Product cash (finalPayedAmount)", raw(entry, "finalPayedAmount")),
                        row("Cash including deposit card", lineCash),
                        row("CR on this line", lineCr),
                        row("SkyTrax on this line", lineEvs)
                ],
                checks      : sliceChecks(lineStart),
                ok          : sliceChecks(lineStart).every { it.ok }
        ]
    }

    int lineTotalStart = checkRecords.size()
    record(sumLineDeposit.compareTo(orderDeposit) == 0,
            "Line deposits ${txt(sumLineDeposit)} = order deposit ${txt(orderDeposit)}")
    record(sumLineDepositCr.compareTo(orderDepositCr) == 0,
            "Line deposit CR ${txt(sumLineDepositCr)} = order deposit CR ${txt(orderDepositCr)}")
    record(sumLineDepositEvs.compareTo(orderDepositEvs) == 0,
            "Line deposit SkyTrax ${txt(sumLineDepositEvs)} = order deposit SkyTrax ${txt(orderDepositEvs)}")
    record(sumLineProduct.compareTo(subtotal) == 0,
            "Line product totals ${txt(sumLineProduct)} = order subtotal ${txt(subtotal)}")
    def lineTotalChecks = sliceChecks(lineTotalStart)
    boolean orderOk = sliceChecks(orderCheckStart).every { it.ok }

    def returnsOnLine = { entry ->
        def found = []
        requests.each { request ->
            (request.returnEntries ?: []).findAll { it != null && it.orderEntry != null && it.orderEntry.equals(entry) }.each { ret ->
                found << [request: request, ret: ret]
            }
        }
        return found
    }

    def expectedDeposit = { entry, long qty, long previousQty, BigDecimal previousAllocated ->
        if (!Boolean.TRUE.equals(raw(entry, "bcrsEntry"))) {
            return ZERO
        }
        BigDecimal deposit = money(raw(entry, "totalBcrsDeposit"))
        long orderQty = entry.quantity != null ? entry.quantity : 0L
        if (deposit.compareTo(ZERO) <= 0 || orderQty <= 0L || qty <= 0L) {
            return ZERO
        }
        BigDecimal remaining = deposit.subtract(previousAllocated)
        if (remaining.compareTo(ZERO) < 0) {
            remaining = ZERO
        }
        remaining = remaining.setScale(2, RoundingMode.HALF_UP)
        if (previousQty + qty >= orderQty) {
            return remaining
        }
        BigDecimal prorated = deposit.multiply(BigDecimal.valueOf(qty)).divide(BigDecimal.valueOf(orderQty), 2, RoundingMode.HALF_UP)
        return prorated.min(remaining)
    }

    def requestIndex = []
    requests.eachWithIndex { request, index ->
        int entryCount = (request.returnEntries ?: []).findAll { it != null }.size()
        requestIndex << [
                index  : index + 1,
                total  : requests.size(),
                code   : textOf(request.code),
                entries: entryCount,
                source : returnSource(request).code,
                status : textOf(request.status)
        ]
    }
    int totalReturnEntries = requests.sum(0) { (it.returnEntries ?: []).findAll { ret -> ret != null }.size() } as int

    def requestReports = []
    def requestVerdicts = []

    requests.eachWithIndex { request, requestIndexNo ->
        def returnEntries = (request.returnEntries ?: []).findAll { it != null }
        BigDecimal sumCash = ZERO
        BigDecimal sumCr = ZERO
        BigDecimal sumEvs = ZERO
        BigDecimal sumDepositRefund = ZERO
        BigDecimal sumLost = ZERO
        BigDecimal sumProductRefund = ZERO
        int entryPass = 0
        def entryReports = []

        returnEntries.eachWithIndex { ret, entryIndex ->
            def entry = ret.orderEntry
            long qty = returnedQty(ret)
            BigDecimal productRefund = money(raw(ret, "refundAmount"))
            BigDecimal cash = money(raw(ret, "amountPayedToCustomer"))
            boolean singleEntry = returnEntries.size() == 1
            BigDecimal cr = crOnReturn(ret, request, singleEntry)
            BigDecimal evs = evsOnReturn(ret, request, singleEntry)
            def promoShare = promoOnReturn(ret, entry, qty)
            BigDecimal depositRefund = money(raw(ret, "bcrsDepositRefundAmount"))
            BigDecimal lostCr = money(raw(ret, "lostBcrsViaCr") ?: raw(ret, "lostBcrsDepositViaCr"))
            BigDecimal lostEvs = money(raw(ret, "lostBcrsViaEvs") ?: raw(ret, "lostBcrsDepositViaEvs"))
            BigDecimal lostCard = money(raw(ret, "lostBcrsViaAmount") ?: raw(ret, "lostBcrsDepositViaAmount"))
            BigDecimal lost = lostCr.add(lostEvs).add(lostCard).setScale(2, RoundingMode.HALF_UP)
            BigDecimal givenBack = cash.add(cr).add(evs).add(promoShare.total).setScale(2, RoundingMode.HALF_UP)
            BigDecimal shouldGiveBack = productRefund.add(depositRefund).setScale(2, RoundingMode.HALF_UP)

            long previousQty = 0L
            BigDecimal previousAllocated = ZERO
            if (entry != null) {
                returnsOnLine(entry).each { earlier ->
                    if (earlier.ret.equals(ret)) {
                        return
                    }
                    Long earlierTime = earlier.request.creationtime != null ? earlier.request.creationtime.time : 0L
                    Long thisTime = request.creationtime != null ? request.creationtime.time : 0L
                    int earlierPos = returnEntries.indexOf(earlier.ret)
                    int thisPos = returnEntries.indexOf(ret)
                    boolean earlierRequest = earlierTime < thisTime
                    boolean earlierInThisRequest = earlier.request.equals(request) && earlierPos >= 0 && thisPos >= 0 && earlierPos < thisPos
                    if (earlierRequest || earlierInThisRequest) {
                        previousQty += returnedQty(earlier.ret)
                        previousAllocated = previousAllocated
                                .add(money(raw(earlier.ret, "bcrsDepositRefundAmount")))
                                .add(money(raw(earlier.ret, "lostBcrsViaCr")))
                                .add(money(raw(earlier.ret, "lostBcrsViaEvs")))
                                .add(money(raw(earlier.ret, "lostBcrsViaAmount")))
                    }
                }
            }
            BigDecimal depositForQty = entry != null ? expectedDeposit(entry, qty, previousQty, previousAllocated) : ZERO
            BigDecimal depositAccounted = depositRefund.add(lost).setScale(2, RoundingMode.HALF_UP)
            def unitPrice = entry != null ? (raw(entry, "adjustedBasePrice") != null ? raw(entry, "adjustedBasePrice") : entry.basePrice) : null
            BigDecimal expectedProduct = unitPrice != null ? money(new BigDecimal(unitPrice.toString()).multiply(BigDecimal.valueOf(qty))) : ZERO

            sumCash = sumCash.add(cash)
            sumCr = sumCr.add(cr)
            sumEvs = sumEvs.add(evs)
            sumDepositRefund = sumDepositRefund.add(depositRefund)
            sumLost = sumLost.add(lost)
            sumProductRefund = sumProductRefund.add(productRefund)

            def rows = [
                    row("Product refund (refundAmount)", productRefund),
                    row("Expected product refund (unit price x qty)", expectedProduct),
                    row("Cash to customer (amountPayedToCustomer)", cash),
                    row("CR refunded", cr),
                    row("SkyTrax refunded", evs),
                    row("Promotions / discounts on this return", promoShare.total),
                    row("BCRS deposit refunded", depositRefund),
                    row("Lost deposit via CR", lostCr),
                    row("Lost deposit via SkyTrax", lostEvs),
                    row("Lost deposit via card", lostCard),
                    row("Lost deposit total", lost)
            ]

            int entryCheckStart = checkRecords.size()
            record(productRefund.subtract(expectedProduct).abs().compareTo(CENT) <= 0,
                    "${request.code} line ${entry?.entryNumber}: product refund ${txt(productRefund)} = unit price x qty ${txt(expectedProduct)}")
            record(givenBack.subtract(shouldGiveBack).abs().compareTo(CENT) <= 0,
                    "${request.code} line ${entry?.entryNumber}: cash + CR + SkyTrax + discounts ${txt(givenBack)} = product refund + deposit refunded ${txt(shouldGiveBack)}")
            record(depositAccounted.subtract(depositForQty).abs().compareTo(CENT) <= 0,
                    "${request.code} line ${entry?.entryNumber}: deposit refunded + lost ${txt(depositAccounted)} = deposit for qty ${qty} (${txt(depositForQty)})")
            boolean entryOk = sliceChecks(entryCheckStart).every { it.ok }
            if (entryOk) {
                entryPass++
            }
            entryReports << [
                    index            : entryIndex + 1,
                    total            : returnEntries.size(),
                    productCode      : textOf(entry?.product?.code),
                    productName      : productNameOf(entry),
                    entryNumber      : entry?.entryNumber,
                    quantity         : qty,
                    unitPrice        : num(unitPrice),
                    expectedProduct  : num(expectedProduct),
                    rows             : rows,
                    givenBack        : num(givenBack),
                    shouldGiveBack   : num(shouldGiveBack),
                    cash             : num(cash),
                    cr               : num(cr),
                    evs              : num(evs),
                    tenantDiscount   : num(promoShare.tenant),
                    cagDiscount      : num(promoShare.cag),
                    promoDiscount    : num(promoShare.promo),
                    discounts        : num(promoShare.total),
                    productRefund    : num(productRefund),
                    depositRefund    : num(depositRefund),
                    depositForQty    : num(depositForQty),
                    depositAccounted : num(depositAccounted),
                    lostCr           : num(lostCr),
                    lostEvs          : num(lostEvs),
                    lostCard         : num(lostCard),
                    lost             : num(lost),
                    checks           : sliceChecks(entryCheckStart),
                    ok               : entryOk
            ]
        }

        BigDecimal requestDelivery = money(raw(request, "deliveryCost"))
        BigDecimal cashPlusDelivery = sumCash.add(requestDelivery).setScale(2, RoundingMode.HALF_UP)
        int requestCheckStart = checkRecords.size()
        record(sumDepositRefund.subtract(money(raw(request, "bcrsDepositTotal"))).abs().compareTo(CENT) <= 0,
                "${request.code}: deposit on entries ${txt(sumDepositRefund)} = request deposit ${txt(raw(request, "bcrsDepositTotal"))}")
        record(sumCr.subtract(money(raw(request, "rewardsDiscountTotal"))).abs().compareTo(CENT) <= 0,
                "${request.code}: CR on entries ${txt(sumCr)} = request CR ${txt(raw(request, "rewardsDiscountTotal"))}")
        record(sumEvs.subtract(money(raw(request, "skyTraxVoucherDiscountTotal"))).abs().compareTo(CENT) <= 0,
                "${request.code}: SkyTrax on entries ${txt(sumEvs)} = request SkyTrax ${txt(raw(request, "skyTraxVoucherDiscountTotal"))}")
        record(cashPlusDelivery.subtract(money(raw(request, "refundTotal"))).abs().compareTo(CENT) <= 0,
                "${request.code}: cash ${txt(sumCash)} + delivery ${txt(requestDelivery)} = refund total ${txt(raw(request, "refundTotal"))}")
        boolean headerOk = sliceChecks(requestCheckStart).every { it.ok }
        boolean requestOk = entryPass == returnEntries.size() && headerOk
        def source = returnSource(request)
        def refundBcrsFlag = raw(request, "refundBcrs")
        requestVerdicts << [code: textOf(request.code), entries: returnEntries.size(), ok: requestOk]
        requestReports << [
                index            : requestIndexNo + 1,
                total            : requests.size(),
                code             : textOf(request.code),
                status           : textOf(request.status),
                source           : source.code,
                sourceLabel      : source.label,
                created          : fmt(request.creationtime),
                fullCancellation : Boolean.TRUE.equals(raw(request, "fullCancellation")),
                refundBcrs       : refundBcrsFlag == null ? null : Boolean.TRUE.equals(refundBcrsFlag),
                headerOk         : headerOk,
                entryCount       : returnEntries.size(),
                entryPass        : entryPass,
                refundTotal      : num(raw(request, "refundTotal")),
                delivery         : num(requestDelivery),
                cash             : num(sumCash),
                cr               : num(sumCr),
                evs              : num(sumEvs),
                bcrs             : num(sumDepositRefund),
                lost             : num(sumLost),
                productRefund    : num(sumProductRefund),
                amounts          : [
                        row("Refund total", raw(request, "refundTotal")),
                        row("Delivery on this return", requestDelivery),
                        row("CR refunded (rewardsDiscountTotal)", raw(request, "rewardsDiscountTotal")),
                        row("SkyTrax refunded (skyTraxVoucherDiscountTotal)", raw(request, "skyTraxVoucherDiscountTotal")),
                        row("BCRS deposit refunded (bcrsDepositTotal)", raw(request, "bcrsDepositTotal"))
                ],
                entries          : entryReports,
                breakdown        : [
                        row("Sum of product refunds", sumProductRefund),
                        row("Sum of cash to customer", sumCash),
                        row("Delivery on this return", requestDelivery),
                        row("Cash + delivery", cashPlusDelivery),
                        row("Sum of CR refunded", sumCr),
                        row("Sum of SkyTrax refunded", sumEvs),
                        row("Sum of deposit refunded", sumDepositRefund),
                        row("Sum of lost deposit (not in the refund total)", sumLost)
                ],
                checks           : sliceChecks(requestCheckStart),
                ok               : requestOk
        ]
    }

    def lineVerdicts = []
    def lineVsReturns = []
    orderEntries.each { entry ->
        def lineReturns = returnsOnLine(entry)
        long orderQty = entry.quantity != null ? entry.quantity : 0L
        long qtyBack = lineReturns.sum(0L) { returnedQty(it.ret) } as long
        boolean singleLineReturn = lineReturns.size() == 1
        BigDecimal productBack = lineReturns.sum(ZERO) {
            money(raw(it.ret, "refundAmount")).subtract(promoOnReturn(it.ret, entry, returnedQty(it.ret)).total).setScale(2, RoundingMode.HALF_UP)
        }
        BigDecimal crBack = lineReturns.sum(ZERO) {
            crOnReturn(it.ret, it.request, singleLineReturn).add(money(raw(it.ret, "lostBcrsViaCr") ?: raw(it.ret, "lostBcrsDepositViaCr")))
        }
        BigDecimal evsBack = lineReturns.sum(ZERO) {
            evsOnReturn(it.ret, it.request, singleLineReturn).add(money(raw(it.ret, "lostBcrsViaEvs") ?: raw(it.ret, "lostBcrsDepositViaEvs")))
        }
        BigDecimal cashBack = lineReturns.sum(ZERO) { money(raw(it.ret, "amountPayedToCustomer")).add(money(raw(it.ret, "lostBcrsViaAmount"))) }
        BigDecimal depositBack = lineReturns.sum(ZERO) {
            money(raw(it.ret, "bcrsDepositRefundAmount"))
                    .add(money(raw(it.ret, "lostBcrsViaCr")))
                    .add(money(raw(it.ret, "lostBcrsViaEvs")))
                    .add(money(raw(it.ret, "lostBcrsViaAmount")))
        }
        BigDecimal depositRefundedOnly = lineReturns.sum(ZERO) { money(raw(it.ret, "bcrsDepositRefundAmount")) }
        BigDecimal lostOnly = depositBack.subtract(depositRefundedOnly)
        BigDecimal lineProduct = money(entry.totalPrice)
        BigDecimal lineCr = money(raw(entry, "appliedCRAmount"))
        BigDecimal lineEvs = money(raw(entry, "appliedSkyTraxVoucherAmount"))
        def cashIncluding = raw(entry, "finalPaidAmountIncludingBcrs") != null ? raw(entry, "finalPaidAmountIncludingBcrs") : raw(entry, "finalPayedAmount")
        BigDecimal lineCash = money(cashIncluding)
        BigDecimal lineDeposit = money(raw(entry, "totalBcrsDeposit"))
        boolean full = orderQty > 0L && qtyBack == orderQty

        if (lineReturns.isEmpty()) {
            lineVerdicts << [entry: entry.entryNumber, product: textOf(entry.product?.code), ok: true, note: "nothing returned"]
            lineVsReturns << [
                    entryNumber  : entry.entryNumber,
                    productCode  : textOf(entry.product?.code),
                    productName  : productNameOf(entry),
                    ordered      : orderQty,
                    returned     : 0L,
                    returnEntries: 0,
                    note         : "No return entry for this line.",
                    empty        : true,
                    lifecycle    : "Nothing returned",
                    rows         : [],
                    checks       : [],
                    ok           : true
            ]
            return
        }

        int lineCheckStart = checkRecords.size()
        record(qtyBack <= orderQty,
                "entry ${entry.entryNumber}: returned qty ${qtyBack} does not exceed ordered qty ${orderQty}")
        if (full) {
            record(productBack.subtract(lineProduct).abs().compareTo(CENT) <= 0,
                    "entry ${entry.entryNumber}: product refunded ${txt(productBack)} = line product ${txt(lineProduct)}")
            record(crBack.subtract(lineCr).abs().compareTo(CENT) <= 0,
                    "entry ${entry.entryNumber}: CR refunded + lost CR ${txt(crBack)} = CR on the line ${txt(lineCr)}")
            record(evsBack.subtract(lineEvs).abs().compareTo(CENT) <= 0,
                    "entry ${entry.entryNumber}: SkyTrax refunded + lost SkyTrax ${txt(evsBack)} = SkyTrax on the line ${txt(lineEvs)}")
            record(cashBack.subtract(lineCash).abs().compareTo(CENT) <= 0,
                    "entry ${entry.entryNumber}: cash refunded + lost card ${txt(cashBack)} = cash on the line ${txt(lineCash)}")
            record(depositBack.subtract(lineDeposit).abs().compareTo(CENT) <= 0,
                    "entry ${entry.entryNumber}: deposit refunded + lost ${txt(depositBack)} = line deposit ${txt(lineDeposit)}")
        } else {
            record(productBack.compareTo(lineProduct.add(CENT)) <= 0,
                    "entry ${entry.entryNumber}: product refunded ${txt(productBack)} does not exceed line product ${txt(lineProduct)}")
            record(crBack.compareTo(lineCr.add(CENT)) <= 0,
                    "entry ${entry.entryNumber}: CR refunded + lost CR ${txt(crBack)} does not exceed CR on the line ${txt(lineCr)}")
            record(evsBack.compareTo(lineEvs.add(CENT)) <= 0,
                    "entry ${entry.entryNumber}: SkyTrax refunded + lost SkyTrax ${txt(evsBack)} does not exceed SkyTrax on the line ${txt(lineEvs)}")
            record(cashBack.compareTo(lineCash.add(CENT)) <= 0,
                    "entry ${entry.entryNumber}: cash refunded + lost card ${txt(cashBack)} does not exceed cash on the line ${txt(lineCash)}")
            record(depositBack.compareTo(lineDeposit.add(CENT)) <= 0,
                    "entry ${entry.entryNumber}: deposit refunded + lost ${txt(depositBack)} does not exceed line deposit ${txt(lineDeposit)}")
        }
        boolean lineOk = sliceChecks(lineCheckStart).every { it.ok }
        String note = full ? "fully returned" : "partly returned"
        lineVerdicts << [entry: entry.entryNumber, product: textOf(entry.product?.code), ok: lineOk, note: note]
        lineVsReturns << [
                entryNumber  : entry.entryNumber,
                productCode  : textOf(entry.product?.code),
                productName  : productNameOf(entry),
                ordered      : orderQty,
                returned     : qtyBack,
                returnEntries: lineReturns.size(),
                note         : full ? "This line is fully returned." : "This line is partly returned. ${orderQty - qtyBack} still not returned.",
                empty        : false,
                full         : full,
                remaining    : full ? 0L : (orderQty - qtyBack),
                lifecycle    : full ? "Fully returned" : "Partly returned",
                productBack  : num(productBack),
                lineProduct  : num(lineProduct),
                crBack       : num(crBack),
                lineCr       : num(lineCr),
                evsBack      : num(evsBack),
                lineEvs      : num(lineEvs),
                cashBack     : num(cashBack),
                lineCash     : num(lineCash),
                depositRefunded: num(depositRefundedOnly),
                lost         : num(lostOnly),
                depositBack  : num(depositBack),
                lineDeposit  : num(lineDeposit),
                rows         : [
                        row("Product refunded", productBack),
                        row("Line product total", lineProduct),
                        row("CR refunded + lost CR", crBack),
                        row("CR on the line", lineCr),
                        row("SkyTrax refunded + lost SkyTrax", evsBack),
                        row("SkyTrax on the line", lineEvs),
                        row("Cash refunded + lost card", cashBack),
                        row("Cash on the line including deposit card", lineCash),
                        row("Deposit refunded", depositRefundedOnly),
                        row("Deposit lost", lostOnly),
                        row("Deposit refunded + lost", depositBack),
                        row("Deposit on the line", lineDeposit)
                ],
                checks       : sliceChecks(lineCheckStart),
                ok           : lineOk
        ]
    }

    boolean overall = checks.every { it }
    lineReports.each { line ->
        def vs = lineVsReturns.find { it.entryNumber == line.entryNumber }
        line.lifecycle = vs?.lifecycle ?: "Nothing returned"
        line.returned = vs?.returned ?: 0
    }
    long containerTotal = lineReports.sum(0L) { it.containers ?: 0L } as long
    def summaryRequests = []
    requestVerdicts.eachWithIndex { item, index ->
        summaryRequests << [
                index  : index + 1,
                total  : requestVerdicts.size(),
                code   : item.code,
                entries: item.entries,
                ok     : item.ok
        ]
    }
    printDump([
            code               : textOf(order.code),
            status             : textOf(order.status),
            placed             : fmt(order.date ?: order.creationtime),
            figures            : [
                    subtotal               : num(subtotal),
                    delivery               : num(delivery),
                    payment                : num(payment),
                    discounts              : num(discounts),
                    tax                    : num(order.totalTax),
                    cr                     : num(raw(order, "redemptionValue")),
                    evs                    : num(raw(order, "skyTraxVoucherAmount")),
                    deposit                : num(orderDeposit),
                    depositCr              : num(orderDepositCr),
                    depositEvs             : num(orderDepositEvs),
                    unpaidDeposit          : num(unpaidDeposit),
                    afterDiscounts         : num(afterDiscounts),
                    builtTotalPrice        : num(builtTotalPrice),
                    builtTotalWithDeposit  : num(builtTotalWithDeposit),
                    totalPrice             : num(order.totalPrice),
                    totalPriceIncludingBcrs: num(raw(order, "totalPriceIncludingBcrs")),
                    containers             : containerTotal
            ],
            order              : [
                    rows  : [
                            row("Product subtotal", order.subtotal),
                            row("Delivery", order.deliveryCost),
                            row("Payment cost", order.paymentCost),
                            row("Discounts", order.totalDiscounts),
                            row("Tax", order.totalTax),
                            row("CR redeemed (redemptionValue)", raw(order, "redemptionValue")),
                            row("SkyTrax redeemed (skyTraxVoucherAmount)", raw(order, "skyTraxVoucherAmount")),
                            row("BCRS deposit (totalBcrsDeposit)", orderDeposit),
                            row("Deposit paid by CR (bcrsPaidViaCr)", orderDepositCr),
                            row("Deposit paid by SkyTrax (bcrsPaidViaEvs)", orderDepositEvs),
                            row("Order total (totalPrice)", order.totalPrice),
                            row("Order total with deposit (totalPriceIncludingBcrs)", raw(order, "totalPriceIncludingBcrs"))
                    ],
                    built : [
                            row("Subtotal + delivery + payment - discounts", afterDiscounts),
                            row("Deposit paid by CR and SkyTrax", depositPaidByRewards),
                            row("Built order total", builtTotalPrice),
                            row("Deposit left on card", unpaidDeposit),
                            row("Built order total with deposit", builtTotalWithDeposit)
                    ],
                    checks: orderBuiltChecks,
                    ok    : orderOk
            ],
            lines              : lineReports,
            lineTotals         : [
                    rows  : [
                            row("Line deposits", sumLineDeposit),
                            row("Line deposit paid by CR", sumLineDepositCr),
                            row("Line deposit paid by SkyTrax", sumLineDepositEvs),
                            row("Line product totals", sumLineProduct),
                            row("Line CR", sumLineCr),
                            row("Line SkyTrax", sumLineEvs)
                    ],
                    checks: lineTotalChecks,
                    ok    : lineTotalChecks.every { it.ok }
            ],
            orderOk            : orderOk,
            returnIndex        : requestIndex,
            totalReturnEntries : totalReturnEntries,
            requests           : requestReports,
            lineVsReturns      : lineVsReturns,
            summary            : [
                    orderOk  : orderOk,
                    requests : summaryRequests,
                    lines    : lineVerdicts,
                    checks   : checks.size(),
                    failed   : checks.count { !it },
                    failures : failures,
                    overall  : overall
            ]
    ])
} catch (Exception ex) {
    printDump([error: "${ex.class.simpleName}: ${ex.message}"])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
