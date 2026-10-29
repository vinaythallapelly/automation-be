import com.born.integration.model.BatchFileIntegrationModel
import com.born.integration.model.IntegrationModel
import com.born.integration.service.IntegrationDataService
import com.born.integration.service.commands.Response
import com.cag.core.enums.CheckoutType
import com.cag.core.enums.RefundSource
import com.cag.core.integrations.command.CagLMSSalesCommand
import com.cag.core.integrations.command.CagLMSSalesCommandMissedEntries
import com.cag.core.integrations.command.LmsSalesRefundXmlCommand
import com.cag.core.model.CagReportTypeModel
import com.cag.core.report.service.CagReportService
import com.cag.core.utils.CagOrderUtils
import com.cag.facades.data.report.ReportData
import com.cag.report.config.MasterSalesColumnConfig
import com.cag.report.config.MasterSalesReportConfigHolder
import com.cag.report.constants.ExcelConstants
import com.cag.report.excel.ColumnDefinition
import com.cag.report.excel.utils.CagReportUtils
import com.cag.report.populator.CagRefundReportShippingPopulator
import com.cag.report.populator.CagSalesReportShippingPopulator
import com.mirakl.hybris.core.model.OfferModel
import com.mirakl.hybris.core.model.ShopModel
import de.hybris.platform.core.model.c2l.CurrencyModel
import de.hybris.platform.core.model.order.AbstractOrderEntryModel
import de.hybris.platform.core.model.order.OrderEntryModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.core.model.order.payment.CreditCardPaymentInfoModel
import de.hybris.platform.core.model.product.ProductModel
import de.hybris.platform.core.model.user.UserModel
import de.hybris.platform.ordersplitting.model.ConsignmentEntryModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.returns.model.ReturnEntryModel
import de.hybris.platform.returns.model.ReturnRequestModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.dto.converter.Converter
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import de.hybris.platform.servicelayer.user.UserService
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import groovy.transform.Field
import org.apache.commons.collections4.CollectionUtils
import org.apache.commons.lang3.StringUtils
import org.apache.commons.lang3.math.NumberUtils
import org.springframework.beans.BeanUtils

import java.nio.charset.StandardCharsets
import java.time.LocalDateTime

/**
 * HAC Groovy: Simulator. Calls real LMS XML/TXT and report converters.
 * commit=false. Does not write S3 / FileWriter. Body is printed back to the hub only.
 */

@Field String SIM_JSON_B64 = "__SIM_JSON_B64__"
@Field int MAX_PRINT_CHARS = 200000

@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field UserService userService = spring.getBean("userService")
@Field def modelService = spring.getBean("modelService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")
@Field IntegrationDataService integrationDataService = spring.getBean("integrationDataService")
@Field CagLMSSalesCommand cagLMSSales = spring.getBean("cagLMSSales")
@Field CagLMSSalesCommandMissedEntries cagLMSSalesMissedEntries = spring.getBean("cagLMSSalesMissedEntries")
@Field CagReportService cagReportService = spring.getBean("cagReportService")
@Field Converter salesReportDataConverter = spring.getBean("salesReportDataConverter")
@Field Converter returnReportDataConverter = spring.getBean("returnReportDataConverter")
@Field CagSalesReportShippingPopulator cagSalesReportShippingPopulator = spring.getBean("cagSalesReportShippingPopulator")
@Field CagRefundReportShippingPopulator cagRefundReportShippingPopulator = spring.getBean("cagRefundReportShippingPopulator")
@Field List<String> report = []
@Field List<Map> breakdown = []
@Field Map input = [:]
@Field boolean DUMMY = true

def logLine(String msg) {
    println msg
    report.add(msg)
}

searchRestrictionService.disableSearchRestrictions()
try {
    runSim()
} catch (Exception e) {
    logLine("ERROR: ${e.class.simpleName}: ${e.message}")
    e.printStackTrace(System.out)
} finally {
    searchRestrictionService.enableSearchRestrictions()
}

println ""
println "###BEGIN_BREAKDOWN###"
println JsonOutput.toJson(breakdown)
println "###END_BREAKDOWN###"
println ""
println "==================== SUMMARY ===================="
report.each { println it }

void runSim() {
    input = new JsonSlurper().parseText(new String(SIM_JSON_B64.decodeBase64(), StandardCharsets.UTF_8)) as Map
    List wanted = (input.outputs ?: []) as List
    logLine("Simulator outputs=${wanted} payment=${input.paymentType ?: 'creditcard'}")
    logLine("SIDE EFFECTS: none. FileWriter / S3 export is not called. commit=false.")
    OrderModel order
    if (StringUtils.isNotBlank(input.orderCode as String)) {
        DUMMY = false
        order = findOrder(input.orderCode as String)
        if (order == null) {
            throw new IllegalArgumentException("Order not found: " + input.orderCode)
        }
        logLine("MODE=real-order ${order.code} user=${order.user?.uid}")
    } else {
        DUMMY = true
        order = buildDummyOrder(input)
        logLine("MODE=dummy-unsaved code=${order.code} user=${order.user?.uid}")
    }
    List<ReturnRequestModel> simulatedReturns = applyCancellations(order, input.cancellations as List ?: [])
    wanted.each { raw ->
        String type = raw.toString().toUpperCase()
        logLine("")
        logLine("===== ${type} =====")
        try {
            emitOutput(type, order, simulatedReturns)
        } catch (Exception e) {
            logLine("FAILED ${type}: ${e.class.simpleName}: ${e.message}")
            e.printStackTrace(System.out)
        }
    }
    emitRecon()
}

OrderModel buildDummyOrder(Map json) {
    String uid = json.userUid?.toString()?.trim()
    UserModel user = userService.getUserForUID(uid)
    if (user == null) {
        throw new IllegalArgumentException("User not found for uid: " + uid)
    }
    row("Customer", user.uid, "source value", "USER_UID", "UserService.getUserForUID")
    OrderModel order = modelService.create(OrderModel.class)
    order.code = "SIM" + System.currentTimeMillis()
    order.user = user
    order.date = new Date()
    order.currency = resolveCurrency(json.currency as String)
    try {
        order.store = spring.getBean("baseStoreService").getBaseStoreForUid("cag")
    } catch (Exception ignored) {
    }
    try {
        order.language = spring.getBean("commonI18NService").currentLanguage
    } catch (Exception ignored) {
    }
    order.entries = []
    order.consignments = [] as Set
    int entryNo = 0
    int consignmentNo = 0
    (json.consignments ?: []).each { Map cJson ->
        consignmentNo++
        CheckoutType checkout = CheckoutType.valueOf(cJson.checkoutType.toString().trim())
        ConsignmentModel consignment = modelService.create(ConsignmentModel.class)
        consignment.code = order.code + "-" + checkout.code + "-" + consignmentNo
        consignment.order = order
        consignment.checkoutType = checkout
        consignment.consignmentEntries = [] as Set
        try {
            consignment.shippingDate = new Date()
        } catch (Exception ignored) {
        }
        (cJson.products ?: []).each { Map pJson ->
            entryNo++
            ProductModel product = findProduct(pJson.code as String)
            if (product == null) {
                throw new IllegalArgumentException("Product not found: " + pJson.code)
            }
            OrderEntryModel entry = modelService.create(OrderEntryModel.class)
            entry.order = order
            entry.entryNumber = entryNo
            entry.product = product
            entry.quantity = (pJson.qty ?: 1) as Long
            Double unit = parsePrice(pJson.price) ?: unitPrice(product)
            if (unit != null) {
                entry.basePrice = unit
                entry.totalPrice = unit * entry.quantity
            }
            bindOffer(entry, pJson.offerCode as String, product)
            order.entries.add(entry)
            ConsignmentEntryModel ce = modelService.create(ConsignmentEntryModel.class)
            ce.consignment = consignment
            ce.orderEntry = entry
            ce.quantity = entry.quantity
            consignment.consignmentEntries.add(ce)
            row("Line ${entryNo} ${product.code} qty", String.valueOf(entry.quantity),
                    "input", "Simulator product.qty", "ConsignmentEntry.quantity")
            row("Line ${entryNo} unit price", String.valueOf(entry.basePrice),
                    unit != null ? "Product/OCC price copied onto unsaved OrderEntry" : "missing",
                    "OrderEntry.basePrice", "buildDummyOrder")
        }
        order.consignments.add(consignment)
        row("Consignment ${consignment.code}", checkout.code, "input", "checkoutType", "Consignment.checkoutType")
    }
    bindDummyPayment(order, json.paymentType as String)
    try {
        spring.getBean("calculationService").calculate(order)
        logLine("calculationService.calculate ran on unsaved order")
        row("Order total", String.valueOf(order.totalPrice), "Hybris calculationService", "Order.totalPrice", "calculationService.calculate")
        row("Order tax", String.valueOf(order.totalTax), "Hybris calculationService", "Order.totalTax", "calculationService.calculate")
    } catch (Exception e) {
        logLine("WARN: calculationService.calculate skipped: ${e.message}. Generators will use values copied onto the unsaved models.")
    }
    return order
}

void bindDummyPayment(OrderModel order, String paymentType) {
    String type = StringUtils.defaultIfBlank(paymentType, "creditcard")
    try {
        def paymentModeService = spring.getBean("paymentModeService")
        def mode = paymentModeService.getPaymentModeForCode("creditcard")
        if (mode != null) {
            order.paymentMode = mode
        }
    } catch (Exception e) {
        logLine("WARN: paymentMode creditcard: ${e.message}")
    }
    try {
        order.paymentType = type
    } catch (Exception ignored) {
    }
    try {
        CreditCardPaymentInfoModel info = modelService.create(CreditCardPaymentInfoModel.class)
        info.code = "SIM-CC-" + System.currentTimeMillis()
        info.user = order.user
        try {
            info.ccOwner = "SIMULATOR"
        } catch (Exception ignored) {
        }
        try {
            info.number = "************1111"
        } catch (Exception ignored) {
        }
        try {
            info.validToMonth = "12"
            info.validToYear = "2030"
        } catch (Exception ignored) {
        }
        order.paymentInfo = info
        logLine("Dummy 2C2P/creditcard PaymentInfo attached (unsaved, not charged)")
        row("Payment", "creditcard / 2C2P dummy", "input", "paymentType", "Order.paymentInfo")
    } catch (Exception e) {
        logLine("WARN: dummy payment skipped: ${e.message}")
    }
}

List<ReturnRequestModel> applyCancellations(OrderModel order, List rawCancels) {
    List<ReturnRequestModel> created = new ArrayList<>(order.returnRequests ?: [])
    int n = 0
    rawCancels.each { Map cJson ->
        n++
        List<ConsignmentModel> consignments = new ArrayList<>(order.consignments ?: [])
        int idx = (cJson.consignmentIndex ?: 0) as int
        ConsignmentModel consignment = (idx >= 0 && idx < consignments.size()) ? consignments[idx] : (consignments ? consignments[0] : null)
        if (consignment == null) {
            logLine("SKIP cancellation ${n}: no consignment")
            return
        }
        ReturnRequestModel request = modelService.create(ReturnRequestModel.class)
        request.code = (order.code ?: "SIM") + "-R" + n
        request.order = order
        request.fullCancellation = !"partial".equalsIgnoreCase(cJson.mode as String)
        try {
            request.source = refundSource(cJson.source as String)
        } catch (Exception e) {
            logLine("WARN: refund source ${cJson.source}: ${e.message}")
        }
        request.returnEntries = []
        List<ConsignmentEntryModel> saleLines = new ArrayList<>(consignment.consignmentEntries ?: [])
        if (request.fullCancellation) {
            saleLines.each { ConsignmentEntryModel ce ->
                request.returnEntries.add(returnEntry(request, ce, (ce.quantity ?: 1) as long))
            }
        } else {
            (cJson.lines ?: []).each { Map line ->
                String code = line.productCode?.toString()
                long qty = (line.qty ?: 0) as long
                ConsignmentEntryModel match = saleLines.find { it.orderEntry?.product?.code == code } ?: (saleLines ? saleLines[0] : null)
                if (match != null && qty > 0) {
                    request.returnEntries.add(returnEntry(request, match, qty))
                }
            }
        }
        created.add(request)
        if (order.returnRequests == null) {
            order.returnRequests = []
        }
        try {
            def existing = new ArrayList(order.returnRequests)
            existing.add(request)
            order.returnRequests = existing
        } catch (Exception ignored) {
        }
        row("Cancellation ${n}", "${cJson.source} ${cJson.mode} entries=${request.returnEntries?.size()}",
                "input", "RefundSource + qty", "unsaved ReturnRequest")
        logLine("Cancellation ${n}: source=${cJson.source} mode=${cJson.mode} consignment=${consignment.code} lines=${request.returnEntries?.size()}")
    }
    return created
}

ReturnEntryModel returnEntry(ReturnRequestModel request, ConsignmentEntryModel sale, long qty) {
    ReturnEntryModel entry = modelService.create(ReturnEntryModel.class)
    entry.returnRequest = request
    try {
        entry.orderEntry = sale.orderEntry
    } catch (Exception ignored) {
    }
    try {
        entry.receivedQuantity = qty
    } catch (Exception ignored) {
    }
    try {
        entry.expectedQuantity = qty
    } catch (Exception ignored) {
    }
    if (sale.orderEntry?.totalPrice != null && sale.quantity) {
        try {
            double unit = (sale.orderEntry.totalPrice as double) / (sale.quantity as double)
            entry.amount = unit * qty
        } catch (Exception ignored) {
        }
    }
    return entry
}

void emitOutput(String type, OrderModel order, List<ReturnRequestModel> returns) {
    switch (type) {
        case "XML_SALES":
            order.consignments?.each { ConsignmentModel c ->
                emitFromResponses("XML_SALES", generateXml(order, c), "Sales.xml")
            }
            break
        case "XML_REFUND":
            refundRequests(order, returns).each { ReturnRequestModel r ->
                emitFromResponses("XML_REFUND", generateReturnXml(order, r), "Refund.xml")
            }
            break
        case "TXT_SALES":
            groupSalesByShop(order).each { ShopModel shop, List<ConsignmentEntryModel> entries ->
                emitFromResponses("TXT_SALES", generateTxt(order, shop, entries), "Sales.txt")
            }
            break
        case "TXT_REFUND":
            groupRefundsByShop(refundEntries(returns)).each { ShopModel shop, List<ReturnEntryModel> entries ->
                emitFromResponses("TXT_REFUND", generateReturnTxt(order, shop, entries), "Refund.txt")
            }
            break
        case "MSR":
            emitReport("MSR", "master_sales_report", "MasterSalesReport.csv", order, returns)
            break
        case "SDR":
            emitSdr(order, returns)
            break
        default:
            logLine("Unknown output ${type}")
    }
}

void emitSdr(OrderModel order, List<ReturnRequestModel> returns) {
    List<String> keys = ["sales_disbursement_report", "salesDisbursementReport", "sales-disbursement-report"]
    Exception last = null
    for (String key : keys) {
        try {
            emitReport("SDR", key, "SalesDisbursementReport.csv", order, returns)
            return
        } catch (Exception e) {
            last = e
            logLine("SDR key ${key} failed: ${e.message}")
        }
    }
    if (last != null) {
        throw last
    }
}

void emitReport(String kind, String reportKey, String fileName, OrderModel order, List<ReturnRequestModel> returns) {
    CagReportTypeModel reportType = cagReportService.getReportType(reportKey)
    if (reportType == null) {
        throw new IllegalArgumentException("CagReportType not found: " + reportKey)
    }
    Map<String, String> config = reportType.customConfigurations ?: [:]
    List<String> columnKeys = columnKeys(config)
    if (columnKeys.isEmpty()) {
        throw new IllegalArgumentException("No COLUMN_ORDER on " + reportKey)
    }
    List<ReportData> rows
    try {
        MasterSalesReportConfigHolder.set(config)
        rows = buildRows(consignmentEntries(order), refundEntries(returns))
    } finally {
        MasterSalesReportConfigHolder.clear()
    }
    String csv = toCsv(columnKeys, config, rows)
    logLine("${kind}: ${rows.size()} row(s) via ${reportKey} converters (memory only)")
    emitFile(kind, fileName, "memory://${reportKey}/${order.code}.csv", csv)
}

List<ReportData> buildRows(List<ConsignmentEntryModel> salesEntries, List<ReturnEntryModel> refundLines) {
    List<ReportData> rows = []
    salesEntries.each { ConsignmentEntryModel entry ->
        ReportData main = salesReportDataConverter.convert(entry)
        if (main == null) {
            return
        }
        rows.add(main)
        if (hasShippingFee(entry)) {
            ReportData shipping = copyRow(main)
            shipping.hasShippingRow = true
            cagSalesReportShippingPopulator.populate(entry, shipping)
            rows.add(shipping)
        }
    }
    refundLines.each { ReturnEntryModel entry ->
        ReportData main = returnReportDataConverter.convert(entry)
        if (main == null) {
            return
        }
        rows.add(main)
        if (hasShippingFee(entry)) {
            ReportData shipping = copyRow(main)
            shipping.hasShippingRow = true
            cagRefundReportShippingPopulator.populate(entry, shipping)
            rows.add(shipping)
        }
    }
    return rows
}

List<Response> generateXml(OrderModel order, ConsignmentModel consignment) {
    BatchFileIntegrationModel xmlIntegration = (BatchFileIntegrationModel) integrationDataService.getIntegrationByCode("lmsSalesRefundXml")
    LmsSalesRefundXmlCommand xmlCommand = (LmsSalesRefundXmlCommand) spring.getBean("lmsSalesRefundXml")
    def request = xmlCommand.init(xmlIntegration, null, order.language, consignment)
    return xmlCommand.perform(request)
}

List<Response> generateReturnXml(OrderModel order, ReturnRequestModel returnRequest) {
    BatchFileIntegrationModel xmlIntegration = (BatchFileIntegrationModel) integrationDataService.getIntegrationByCode("lmsSalesRefundXml")
    LmsSalesRefundXmlCommand xmlCommand = (LmsSalesRefundXmlCommand) spring.getBean("lmsSalesRefundXml")
    def request = xmlCommand.init(xmlIntegration, null, order.language, returnRequest)
    return xmlCommand.perform(request)
}

List<Response> generateTxt(OrderModel order, ShopModel shop, List<ConsignmentEntryModel> entries) {
    BatchFileIntegrationModel txtIntegration = (BatchFileIntegrationModel) integrationDataService.getIntegrationByCode("Sales")
    def request = cagLMSSales.init(txtIntegration, null, order.language, null)
    request.setCustomConfigs(txtIntegration.customConfiguration)
    List<Response> responses = []
    Map<String, List<ConsignmentEntryModel>> entriesMap = [:]
    entriesMap.put(shop.id, new ArrayList<>(entries))
    Map.Entry<String, List<ConsignmentEntryModel>> shopEntry = entriesMap.entrySet().iterator().next()
    try {
        cagLMSSalesMissedEntries.processSaleEntriesForShop(responses, request, request.customConfigs, shopEntry)
    } catch (Exception ex) {
        logLine("TXT missed-entry path: ${ex.message}")
        responses.clear()
    }
    if (CollectionUtils.isEmpty(responses)) {
        LocalDateTime now = LocalDateTime.now()
        cagLMSSales.processSaleEntriesForShop(responses, request, now.minusDays(1), now, request.customConfigs, shopEntry)
    }
    return responses
}

List<Response> generateReturnTxt(OrderModel order, ShopModel shop, List<ReturnEntryModel> returnEntries) {
    BatchFileIntegrationModel txtIntegration = (BatchFileIntegrationModel) integrationDataService.getIntegrationByCode("Sales")
    def request = cagLMSSales.init(txtIntegration, null, order.language, null)
    request.setCustomConfigs(txtIntegration.customConfiguration)
    Map<String, List<ReturnEntryModel>> entriesMap = [:]
    entriesMap.put(shop.id, new ArrayList<>(returnEntries))
    Map.Entry<String, List<ReturnEntryModel>> shopEntry = entriesMap.entrySet().iterator().next()
    List<Response> responses = []
    cagLMSSales.processReturnEntriesForShop(responses, request, request.customConfigs, shopEntry)
    return responses
}

void emitFromResponses(String kind, List responses, String fallbackName) {
    if (CollectionUtils.isEmpty(responses)) {
        logLine("${kind}: generator returned no Response (check unsaved model / shop / tax).")
        return
    }
    responses.each { Response response ->
        String name = response.outputFile?.name ?: fallbackName
        String body = readResponseBody(response)
        logLine("${kind}: ${name} bytes=${body.length()} (memory, no S3)")
        emitFile(kind, name, "memory://${kind}/${name}", body)
    }
}

String readResponseBody(Response response) {
    try {
        def file = response.outputFile
        if (file != null && file.exists()) {
            return file.getText("UTF-8")
        }
    } catch (Exception ignored) {
    }
    try {
        if (response.hasProperty("output") && response.output != null) {
            return response.output.toString()
        }
    } catch (Exception ignored) {
    }
    return response?.toString() ?: ""
}

void emitRecon() {
    println ""
    println "###BEGIN_RECON###"
    println "SDR uses CagReportType sales_disbursement_report (or salesDisbursementReport)."
    println "MSR uses master_sales_report / salesReportDataConverter."
    println "Compare Gross Amount, GST \$, Quantity, Net Amount Receivable, MDR \$ on matching SKU rows."
    println "Differences can be report-specific rounding, last-item GST adjustment, or refund signage — not copied from Order.totalPrice."
    println "###END_RECON###"
}

Map<ShopModel, List<ConsignmentEntryModel>> groupSalesByShop(OrderModel order) {
    Map<ShopModel, List<ConsignmentEntryModel>> map = [:]
    consignmentEntries(order).each { ConsignmentEntryModel entry ->
        ShopModel shop = shopOf(entry.orderEntry)
        if (shop == null) {
            logLine("SKIP TXT line: no shop on ${entry.orderEntry?.product?.code}")
            return
        }
        map.computeIfAbsent(shop, { k -> [] }).add(entry)
    }
    return map
}

Map<ShopModel, List<ReturnEntryModel>> groupRefundsByShop(List<ReturnEntryModel> entries) {
    Map<ShopModel, List<ReturnEntryModel>> map = [:]
    entries.each { ReturnEntryModel entry ->
        ShopModel shop = shopOf(entry.orderEntry)
        if (shop == null) {
            return
        }
        map.computeIfAbsent(shop, { k -> [] }).add(entry)
    }
    return map
}

ShopModel shopOf(AbstractOrderEntryModel entry) {
    try {
        return CagOrderUtils.getShop(entry)
    } catch (Exception ignored) {
        return entry?.offer?.shop
    }
}

void bindOffer(OrderEntryModel entry, String offerCode, ProductModel product) {
    OfferModel offer = null
    if (StringUtils.isNotBlank(offerCode)) {
        offer = findOne(OfferModel, "SELECT {pk} FROM {Offer} WHERE {code}=?code", offerCode)
    }
    if (offer == null) {
        offer = findOne(OfferModel, "SELECT {pk} FROM {Offer} WHERE {product}=?code", product.pk)
        try {
            if (offer == null) {
                FlexibleSearchQuery q = new FlexibleSearchQuery("SELECT {pk} FROM {Offer} WHERE {product} IN ({{ SELECT {pk} FROM {Product} WHERE {code}=?p }})")
                q.addQueryParameter("p", product.code)
                q.setCount(1)
                def result = flexibleSearchService.search(q).result
                offer = result ? result[0] : null
            }
        } catch (Exception ignored) {
        }
    }
    if (offer != null) {
        try {
            entry.offer = offer
        } catch (Exception ignored) {
        }
        row("Offer ${product.code}", offer.code, "source value", "Offer.code", "bindOffer")
    }
}

ProductModel findProduct(String code) {
    return findOne(ProductModel, "SELECT {pk} FROM {Product} WHERE {code}=?code", code)
}

OrderModel findOrder(String orderCode) {
    return findOne(OrderModel, "SELECT {pk} FROM {Order} WHERE {code}=?code ORDER BY {creationtime} DESC", orderCode)
}

def findOne(Class type, String sql, Object code) {
    FlexibleSearchQuery query = new FlexibleSearchQuery(sql)
    if (sql.contains("?code")) {
        query.addQueryParameter("code", code)
    }
    query.setCount(1)
    def result = flexibleSearchService.search(query).result
    return result ? result[0] : null
}

CurrencyModel resolveCurrency(String iso) {
    try {
        return spring.getBean("commonI18NService").getCurrency(StringUtils.defaultIfBlank(iso, "SGD"))
    } catch (Exception ignored) {
        return null
    }
}

Double unitPrice(ProductModel product) {
    try {
        return product.europe1Prices ? product.europe1Prices[0]?.price : null
    } catch (Exception ignored) {
        return null
    }
}

Double parsePrice(Object raw) {
    if (raw == null || StringUtils.isBlank(raw.toString())) {
        return null
    }
    try {
        return Double.valueOf(raw.toString().replaceAll("[^0-9.\\-]", ""))
    } catch (Exception ignored) {
        return null
    }
}

RefundSource refundSource(String raw) {
    String token = (raw ?: "SAP").trim().toUpperCase()
    try {
        return RefundSource.valueOf(token)
    } catch (Exception ignored) {
        if ("CS".equals(token)) {
            try {
                return RefundSource.valueOf("CS")
            } catch (Exception ignored2) {
                return RefundSource.SAP
            }
        }
        return RefundSource.SAP
    }
}

List<ConsignmentEntryModel> consignmentEntries(OrderModel order) {
    List<ConsignmentEntryModel> entries = []
    (order.consignments ?: []).each { consignment ->
        (consignment.consignmentEntries ?: []).each { entries.add(it) }
    }
    return entries
}

List<ReturnRequestModel> refundRequests(OrderModel order, List<ReturnRequestModel> simulated) {
    LinkedHashSet<ReturnRequestModel> all = new LinkedHashSet<>()
    (order.returnRequests ?: []).each { all.add(it) }
    simulated.each { all.add(it) }
    return new ArrayList<>(all)
}

List<ReturnEntryModel> refundEntries(List<ReturnRequestModel> requests) {
    List<ReturnEntryModel> entries = []
    requests.each { request ->
        (request.returnEntries ?: []).each { entries.add(it) }
    }
    return entries
}

boolean hasShippingFee(def entry) {
    try {
        return nonzero(entry.shippingFeeByBuyer) || nonzero(entry.shippingFeeByBuyerForMerchant) ||
                nonzero(entry.shippingFeeByMerchant) || nonzero(entry.shippingFeeToMerchant)
    } catch (Exception ignored) {
        return false
    }
}

boolean nonzero(Double amount) {
    return amount != null && Double.compare(Math.abs(amount), NumberUtils.DOUBLE_ZERO) > 0
}

List<String> columnKeys(Map<String, String> config) {
    String order = config.get(ExcelConstants.COLUMN_ORDER)
    if (StringUtils.isBlank(order)) {
        return []
    }
    return order.split(",").collect { it.trim() }.findAll { it }
}

String toCsv(List<String> columnKeys, Map<String, String> config, List<ReportData> rows) {
    List<String> headers = columnKeys.collect { key ->
        String raw = config.get(ExcelConstants.COLUMN_PREFIX + key)
        String header = MasterSalesColumnConfig.parse(raw).header
        return StringUtils.defaultIfBlank(header, key)
    }
    StringBuilder out = new StringBuilder()
    out.append(headers.collect { csvCell(it) }.join(",")).append("\n")
    int sn = 1
    rows.each { ReportData row ->
        List<String> cells = []
        columnKeys.each { String key ->
            if (ExcelConstants.SERIAL_NO.equals(key)) {
                cells.add(csvCell(String.valueOf(sn)))
                return
            }
            ColumnDefinition definition = CagReportUtils.COLUMN_DEFINITIONS.get(key)
            Object value = definition?.extractor != null ? definition.extractor.apply(row) : ""
            cells.add(csvCell(value == null ? "" : String.valueOf(value)))
        }
        out.append(cells.join(",")).append("\n")
        sn++
    }
    return out.toString()
}

String csvCell(String value) {
    String text = value == null ? "" : value
    if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
        return "\"" + text.replace("\"", "\"\"") + "\""
    }
    return text
}

void emitFile(String kind, String name, String s3, String body) {
    String text = body ?: ""
    boolean truncated = text.length() > MAX_PRINT_CHARS
    if (truncated) {
        text = text.substring(0, MAX_PRINT_CHARS)
    }
    String safeKind = (kind ?: "FILE").replaceAll("\\s+", "_")
    String safeName = (name ?: "file").replaceAll("[\\r\\n]", "").replaceAll("\\s+", "_")
    println "###BEGIN_FILE### kind=${safeKind} name=${safeName} s3=${s3} truncated=${truncated} bytes=${text.length()}"
    println text
    println "###END_FILE###"
}

ReportData copyRow(ReportData source) {
    ReportData target = new ReportData()
    BeanUtils.copyProperties(source, target)
    return target
}

void row(String name, String value, String formula, String source, String hybris) {
    breakdown.add([name: name, value: value ?: "", formula: formula ?: "", source: source ?: "", hybris: hybris ?: ""])
}
