/**
 * HAC Groovy. Commit mode OFF.
 * Dump live Hybris identity + numeric fields for up to 15 orders.
 * No tally, no computed refund math — table values only.
 */
import groovy.json.JsonOutput
import com.cag.core.enums.RefundSource
import de.hybris.platform.core.model.order.AbstractOrderEntryModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.returns.model.ReturnEntryModel
import de.hybris.platform.returns.model.ReturnRequestModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

import java.math.BigDecimal
import java.math.RoundingMode

@Field String ORDER_CODES = "__ORDER_CODES__"
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")
@Field def typeService
try {
    typeService = spring.getBean("typeService")
} catch (Throwable ignored) {
    typeService = null
}

@Field Set SKIP_ATTR = [
        "pk", "itemtype", "owner", "comments", "allPromotionResults", "entries", "consignments",
        "returnRequests", "paymentTransactions", "paymentInfo", "discountValues", "globalDiscountValues",
        "appliedCouponCodes", "unconsignedEntries", "originalVersion", "history", "children",
        "returnEntries", "consignmentEntries", "order", "orderEntry", "user", "deliveryAddress",
        "paymentAddress", "shippingAddress", "product", "offer", "shop", "warehouse", "status",
        "currency", "language", "site", "store", "unit", "deliveryMode", "deliverySlot", "paymentMode",
        "source", "reason", "consignment", "originalReturnRequest"
] as Set

@Field List FALLBACK_AMOUNTS = [
        "totalPrice", "totalPriceWithTax", "subtotal", "totalDiscounts", "totalTax", "deliveryCost",
        "paymentCost", "redemptionValue", "skyTraxVoucherAmount", "totalBcrsDeposit", "bcrsPaidViaCr",
        "bcrsPaidViaEvs", "appliedCRAmount", "appliedSkyTraxVoucherAmount", "tenantDiscount", "cagDiscount",
        "promoDiscountAmount", "promoDiscount", "basePrice", "quantity", "refundTotal", "refundAmount",
        "rewardsDiscountTotal", "skyTraxVoucherDiscountTotal", "skyTraxVoucherDiscountAmount",
        "bcrsDepositTotal", "bcrsDepositRefundAmount", "bcrsRefundAmount", "lostBcrsViaCr", "lostBcrsViaEvs",
        "lostBcrsViaAmount", "lostBcrsDepositViaCr", "lostBcrsDepositViaEvs", "lostBcrsDepositViaAmount",
        "amountPayedToCustomer", "unitBasePrice", "expectedQuantity", "receivedQuantity",
        "refundRedeemCRPoints", "refundRedeemCRAmount", "appliedPromotionDiscount", "consignmentTotalPrice",
        "shippingFeeByBuyer", "shippingFeeByBuyerForMerchant", "shippingFeeByMerchant", "shippingFeeToMerchant",
        "plannedAmount", "amount", "totalBcrsAmount", "bcrsAmount", "unpaidBcrsAmount", "finalPaidAmount",
        "finalPayedAmount", "finalPaidAmountIncludingBcrs", "productDiscount", "orderDiscounts",
        "gstAbsorbedAmount", "containerCount", "bcrsContainerCount"
]

@Field Map TABLES = [
        order        : [:],
        payment      : [:],
        promotion    : [:],
        consignment  : [:],
        entry        : [:],
        returnRequest: [:],
        returnEntry  : [:]
]

def printDump(payload) {
    println "###BEGIN_EXPORT###"
    println JsonOutput.toJson(payload)
    println "###END_EXPORT###"
}

def text(value) {
    return value == null ? "" : String.valueOf(value)
}

def codeOf(value) {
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

def raw(obj, prop) {
    if (obj == null) {
        return null
    }
    try {
        return obj.getProperty(prop)
    } catch (Throwable ignored) {
    }
    try {
        return obj."$prop"
    } catch (Throwable ignored) {
        return null
    }
}

def sourceCode(value) {
    return text(codeOf(value) ?: value).toUpperCase()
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

def num = { value ->
    if (value == null) {
        return null
    }
    if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
        return ((Number) value).longValue()
    }
    try {
        return new BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP).doubleValue()
    } catch (Throwable ignored) {
        return null
    }
}

def remember = { String table, Map amounts ->
    def bucket = TABLES[table]
    if (bucket == null) {
        return
    }
    amounts.each { key, ignored ->
        bucket[String.valueOf(key)] = true
    }
}

def attributeNames = { obj ->
    def names = [] as LinkedHashSet
    if (obj == null) {
        return names
    }
    if (typeService != null) {
        try {
            def composed = typeService.getComposedTypeForClass(obj.getClass())
            def descriptors
            try {
                descriptors = typeService.getAttributeDescriptorsForType(composed)
            } catch (Throwable ignored) {
                descriptors = []
                try {
                    descriptors.addAll(composed.declaredattributedescriptors ?: [])
                    descriptors.addAll(composed.inheritedattributedescriptors ?: [])
                } catch (Throwable ignored2) {
                }
            }
            descriptors.each { descriptor ->
                try {
                    def qualifier = descriptor.qualifier
                    if (!qualifier || SKIP_ATTR.contains(qualifier)) {
                        return
                    }
                    try {
                        if (Boolean.TRUE.equals(descriptor.localized)) {
                            return
                        }
                    } catch (Throwable ignored) {
                    }
                    names.add(String.valueOf(qualifier))
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }
    FALLBACK_AMOUNTS.each { names.add(it) }
    return names
}

def amountsOf = { obj, String table ->
    def amounts = [:] as LinkedHashMap
    if (obj == null) {
        return amounts
    }
    attributeNames(obj).each { qualifier ->
        try {
            def value = raw(obj, qualifier)
            if (!(value instanceof Number)) {
                return
            }
            amounts[qualifier] = num(value)
        } catch (Throwable ignored) {
        }
    }
    remember(table, amounts)
    return amounts
}

def productOf = { entry ->
    if (entry == null) {
        return [code: "", name: ""]
    }
    def product = raw(entry, "product")
    def code = text(raw(product, "code") ?: raw(entry, "productCode"))
    def name = text(raw(entry, "productName") ?: raw(product, "name"))
    return [code: code, name: name]
}

def catalogOf = {
    def tables = []
    [
            [id: "order", label: "Order"],
            [id: "payment", label: "Payment"],
            [id: "promotion", label: "Promotion / coupon"],
            [id: "consignment", label: "Consignment"],
            [id: "entry", label: "Order entry"],
            [id: "returnRequest", label: "Return request"],
            [id: "returnEntry", label: "Return entry"]
    ].each { table ->
        def keys = (TABLES[table.id] ?: [:]).keySet().sort()
        tables << [
                id    : table.id,
                label : table.label,
                fields: keys.collect { [key: it, label: it] }
        ]
    }
    return tables
}

def dumpPayment = { tx ->
    def info = [
            code    : text(raw(tx, "code") ?: raw(tx, "requestId") ?: raw(tx, "requestToken")),
            status  : text(codeOf(raw(tx, "status") ?: raw(tx, "transactionStatus"))),
            provider: text(raw(tx, "paymentProvider") ?: raw(tx, "requestId"))
    ]
    def amounts = amountsOf(tx, "payment")
    try {
        (raw(tx, "entries") ?: []).each { entry ->
            amountsOf(entry, "payment").each { key, value ->
                if (amounts[key] == null) {
                    amounts[key] = value
                }
            }
            if (!info.status) {
                info.status = text(codeOf(raw(entry, "transactionStatus") ?: raw(entry, "type")))
            }
        }
    } catch (Throwable ignored) {
    }
    remember("payment", amounts)
    return [info: info, amounts: amounts]
}

def dumpPromotion = { row ->
    def amounts = [:] as LinkedHashMap
    if (row.value != null) {
        amounts.value = num(row.value)
    }
    remember("promotion", amounts)
    return [
            info   : [code: text(row.code), name: text(row.name), type: text(row.type)],
            amounts: amounts
    ]
}

def promotionsOf = { order ->
    def rows = []
    try {
        (raw(order, "allPromotionResults") ?: []).each { result ->
            def promo = raw(result, "promotion")
            rows << dumpPromotion([
                    code : raw(promo, "code") ?: raw(result, "code"),
                    name : raw(promo, "name") ?: raw(promo, "title") ?: raw(promo, "code"),
                    type : raw(promo, "promotionType") ?: "promotion",
                    value: raw(result, "certainty")
            ])
        }
    } catch (Throwable ignored) {
    }
    ["discountValues", "globalDiscountValues"].each { field ->
        try {
            (raw(order, field) ?: []).each { discount ->
                rows << dumpPromotion([
                        code : raw(discount, "code"),
                        name : raw(discount, "code"),
                        type : field == "globalDiscountValues" ? "orderDiscount" : "discountValue",
                        value: raw(discount, "appliedValue") ?: raw(discount, "value")
                ])
            }
        } catch (Throwable ignored) {
        }
    }
    try {
        (raw(order, "appliedCouponCodes") ?: []).each { code ->
            rows << dumpPromotion([code: code, name: code, type: "coupon", value: null])
        }
    } catch (Throwable ignored) {
    }
    try {
        (order.entries ?: []).each { entry ->
            (raw(entry, "discountValues") ?: []).each { discount ->
                rows << dumpPromotion([
                        code : raw(discount, "code"),
                        name : raw(discount, "code"),
                        type : "entryDiscount",
                        value: raw(discount, "appliedValue") ?: raw(discount, "value")
                ])
            }
        }
    } catch (Throwable ignored) {
    }
    return rows
}

def dumpEntry = { AbstractOrderEntryModel entry ->
    def product = productOf(entry)
    def qty = raw(entry, "quantity")
    return [
            info   : [
                    code       : text(raw(entry, "entryNumber")),
                    productCode: product.code,
                    productName: product.name,
                    quantity   : qty == null ? null : ((Number) qty).longValue()
            ],
            amounts: amountsOf(entry, "entry")
    ]
}

def dumpConsignment = { ConsignmentModel consignment ->
    return [
            info   : [
                    code  : text(raw(consignment, "code")),
                    status: text(codeOf(raw(consignment, "status")))
            ],
            amounts: amountsOf(consignment, "consignment")
    ]
}

def dumpReturnEntry = { ReturnEntryModel entry ->
    def orderEntry = raw(entry, "orderEntry")
    def product = productOf(orderEntry)
    def qty = raw(entry, "receivedQuantity") ?: raw(entry, "expectedQuantity")
    return [
            info   : [
                    code       : text(raw(orderEntry, "entryNumber")),
                    productCode: product.code ?: text(raw(entry, "productCode")),
                    productName: product.name,
                    quantity   : qty == null ? null : ((Number) qty).longValue(),
                    status     : text(codeOf(raw(entry, "status")))
            ],
            amounts: amountsOf(entry, "returnEntry")
    ]
}

def dumpReturn = { ReturnRequestModel request ->
    def src = null
    try {
        src = request.getSource()
    } catch (Throwable ignored) {
        src = raw(request, "source")
    }
    def sourceRaw = sourceCode(src)
    if (RefundSource.MIRAKL.equals(src) || sourceRaw == "MIRAKL") {
        sourceRaw = "TREX"
    }
    def refundBcrs = raw(request, "refundBcrs")
    return [
            info   : [
                    code        : text(raw(request, "code")),
                    status      : text(codeOf(raw(request, "status"))),
                    returnSource: sourceLabel(sourceRaw) ?: sourceRaw,
                    sourceCode  : sourceRaw,
                    refundBcrs  : refundBcrs == null ? null : Boolean.TRUE.equals(refundBcrs)
            ],
            amounts: amountsOf(request, "returnRequest"),
            entries: (request.returnEntries ?: []).findAll { it != null }.collect { dumpReturnEntry(it as ReturnEntryModel) }
    ]
}

def dumpOrder = { OrderModel order ->
    def consignments = (order.consignments ?: []).findAll { it != null }.sort { a, b ->
        text(raw(a, "code")) <=> text(raw(b, "code"))
    }
    def payments = []
    try {
        (raw(order, "paymentTransactions") ?: []).each { tx ->
            payments << dumpPayment(tx)
        }
    } catch (Throwable ignored) {
    }
    if (!payments) {
        try {
            def info = raw(order, "paymentInfo")
            if (info != null) {
                payments << [
                        info   : [
                                code    : text(raw(info, "code") ?: raw(info, "ccOwner") ?: "paymentInfo"),
                                status  : text(codeOf(raw(info, "status"))),
                                provider: text(raw(info, "type") ?: raw(info, "paymentMode"))
                        ],
                        amounts: amountsOf(info, "payment")
                ]
            }
        } catch (Throwable ignored) {
        }
    }
    return [
            code            : text(order.code),
            info            : [
                    status          : text(codeOf(order.status)),
                    placed          : fmt(order.creationtime),
                    paymentMode     : text(codeOf(raw(order, "paymentMode") ?: raw(order, "paymentType"))),
                    currency        : text(codeOf(raw(order, "currency"))),
                    consignmentCodes: consignments.collect { text(raw(it, "code")) }.findAll { it }.join(", ")
            ],
            amounts         : amountsOf(order, "order"),
            payments        : payments,
            promotions      : promotionsOf(order),
            consignments    : consignments.collect { dumpConsignment(it as ConsignmentModel) },
            entries         : (order.entries ?: []).findAll { it != null }.sort { a, b ->
                (raw(a, "entryNumber") ?: 0) <=> (raw(b, "entryNumber") ?: 0)
            }.collect { dumpEntry(it as AbstractOrderEntryModel) },
            returns         : (order.returnRequests ?: []).findAll { it != null }.sort { a, b ->
                (a.creationtime ?: new Date(0)) <=> (b.creationtime ?: new Date(0))
            }.collect { dumpReturn(it as ReturnRequestModel) }
    ]
}

searchRestrictionService.disableSearchRestrictions()
try {
    def codes = (ORDER_CODES ?: "").split("[,;\\s]+").collect { it.trim() }.findAll { it }
    codes = codes.unique()
    if (!codes) {
        printDump([error: "ORDER_CODES is required"])
        return
    }
    if (codes.size() > 15) {
        printDump([error: "Maximum 15 order codes"])
        return
    }
    def orders = []
    codes.each { code ->
        try {
            def query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code}=?code")
            query.addQueryParameter("code", code)
            def found = flexibleSearchService.search(query).result
            if (!found) {
                orders << [code: code, error: "Order not found: ${code}"]
            } else {
                orders << dumpOrder(found.get(0) as OrderModel)
            }
        } catch (Throwable ex) {
            orders << [code: code, error: String.valueOf(ex.message ?: ex)]
        }
    }
    printDump([
            orderCount: orders.size(),
            tables    : catalogOf(),
            orders    : orders
    ])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
