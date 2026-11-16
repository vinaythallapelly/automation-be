import com.cag.core.model.CagReportTypeModel
import com.cag.core.report.service.CagReportService
import com.cag.facades.data.report.ReportData
import com.cag.report.config.MasterSalesColumnConfig
import com.cag.report.config.MasterSalesReportConfigHolder
import com.cag.report.constants.ExcelConstants
import com.cag.report.excel.ColumnDefinition
import com.cag.report.excel.utils.CagReportUtils
import com.cag.report.populator.CagRefundReportShippingPopulator
import com.cag.report.populator.CagSalesReportShippingPopulator
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordersplitting.model.ConsignmentEntryModel
import de.hybris.platform.returns.model.ReturnEntryModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.dto.converter.Converter
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import de.hybris.platform.servicelayer.search.FlexibleSearchService
import groovy.transform.Field
import org.apache.commons.collections4.CollectionUtils
import org.apache.commons.lang3.StringUtils
import org.apache.commons.lang3.math.NumberUtils
import org.apache.commons.lang3.time.DateUtils
import org.springframework.beans.BeanUtils

import java.text.SimpleDateFormat
import java.util.Calendar

/**
 * HAC Groovy: Master sales + Merchant sales rows for one order.
 * Same converters / column map as CagReportType master_sales_report and merchant_master_sales_report.
 */

@Field String ORDER_CODE = "__ORDER_CODE__"
@Field boolean INCLUDE_MASTER_SALES = __INCLUDE_MASTER_SALES__
@Field boolean INCLUDE_MERCHANT_SALES = __INCLUDE_MERCHANT_SALES__
@Field int MAX_PRINT_CHARS = __MAX_PRINT_CHARS__
@Field String MASTER_FROM_DATE = "__MASTER_FROM_DATE__"
@Field String MASTER_TO_DATE = "__MASTER_TO_DATE__"

@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field FlexibleSearchService flexibleSearchService = spring.getBean("flexibleSearchService")
@Field CagReportService cagReportService = spring.getBean("cagReportService")
@Field Converter salesReportDataConverter = spring.getBean("salesReportDataConverter")
@Field Converter returnReportDataConverter = spring.getBean("returnReportDataConverter")
@Field CagSalesReportShippingPopulator cagSalesReportShippingPopulator = spring.getBean("cagSalesReportShippingPopulator")
@Field CagRefundReportShippingPopulator cagRefundReportShippingPopulator = spring.getBean("cagRefundReportShippingPopulator")
@Field List<String> report = []

def logLine(String msg) {
    println msg
    report.add(msg)
}

searchRestrictionService.disableSearchRestrictions()
try {
    runForOrder(ORDER_CODE)
} finally {
    searchRestrictionService.enableSearchRestrictions()
}

println ""
println "==================== SUMMARY ===================="
report.each { println it }

void runForOrder(String orderCode) {
    boolean hasOrder = StringUtils.isNotBlank(orderCode) && !"PUT_ORDER_CODE_HERE".equals(orderCode)
    OrderModel order = null
    List<ConsignmentEntryModel> salesEntries
    List<ReturnEntryModel> refundEntries
    logLine("Master/Merchant date range: ${blankTo(MASTER_FROM_DATE, "all")} -> ${blankTo(MASTER_TO_DATE, "all")}")
    if (hasOrder) {
        order = findOrder(orderCode)
        if (order == null) {
            throw new IllegalArgumentException("Order not found: " + orderCode)
        }
        logLine("Order: ${order.code}  pk=${order.pk}  created=${order.creationtime}  fraudulent=${order.fraudulent}")
        if (Boolean.TRUE.equals(order.fraudulent)) {
            logLine("WARNING: fraudulent orders are excluded from the live Master/Merchant sales Excel. Rows below are still built for inspection.")
        }
        salesEntries = consignmentEntries(order)
        refundEntries = returnEntries(order)
    } else {
        Date from = parseDay(MASTER_FROM_DATE)
        Date to = parseDay(MASTER_TO_DATE)
        if (from == null || to == null) {
            throw new IllegalArgumentException("Set Master/Merchant From/To dates, or enter an ORDER_CODE.")
        }
        logLine("No ORDER_CODE. Building Master/Merchant rows for the date range.")
        salesEntries = consignmentEntriesInRange(from, to)
        refundEntries = returnEntriesInRange(from, to)
    }
    logLine("Consignment entries: ${salesEntries.size()}")
    logLine("Return entries with xmlGeneratedDate: ${refundEntries.size()}")
    if (INCLUDE_MASTER_SALES) {
        emitReport("MASTER SALES", "master_sales_report", "MasterSalesReport.csv", order, salesEntries, refundEntries)
    }
    if (INCLUDE_MERCHANT_SALES) {
        emitReport("MERCHANT SALES", "merchant_master_sales_report", "MerchantSalesReport.csv", order, salesEntries, refundEntries)
    }
}

void emitReport(String label, String reportKey, String fileName, OrderModel order,
                List<ConsignmentEntryModel> salesEntries, List<ReturnEntryModel> refundEntries) {
    logLine("")
    logLine("----- ${label} (${reportKey}) -----")
    CagReportTypeModel reportType
    try {
        reportType = cagReportService.getReportType(reportKey)
    } catch (Exception e) {
        logLine("CagReportType not found: ${reportKey}. ${e.message}")
        return
    }
    if (reportType == null) {
        logLine("CagReportType not found: ${reportKey}")
        return
    }
    Map<String, String> config = reportType.customConfigurations ?: [:]
    List<String> columnKeys = columnKeys(config)
    if (columnKeys.isEmpty()) {
        logLine("No COLUMN_ORDER on ${reportKey}")
        return
    }
    List<ReportData> rows
    try {
        MasterSalesReportConfigHolder.set(config)
        rows = buildRows(salesEntries, refundEntries)
    } catch (Exception e) {
        logLine("Could not build ${reportKey}: ${e.message}")
        return
    } finally {
        MasterSalesReportConfigHolder.clear()
    }
    logLine("Rows: ${rows.size()} (sales + refund + shipping copies). Same converters as the Excel download.")
    String csv = toCsv(columnKeys, config, rows)
    String uri = "generated://${reportKey}/${order != null ? order.code : "daterange"}.csv"
    logLine("${label}: ${uri}")
    emitFile(label, fileName, uri, csv)
}

List<ReportData> buildRows(List<ConsignmentEntryModel> salesEntries, List<ReturnEntryModel> refundEntries) {
    List<ReportData> rows = []
    salesEntries.each { ConsignmentEntryModel entry ->
        ReportData main = salesReportDataConverter.convert(entry)
        if (main == null) {
            return
        }
        rows.add(main)
        if (hasShippingFee(entry.getShippingFeeByBuyer(), entry.getShippingFeeByBuyerForMerchant(),
                entry.getShippingFeeByMerchant(), entry.getShippingFeeToMerchant())) {
            ReportData shipping = copyRow(main)
            shipping.hasShippingRow = true
            cagSalesReportShippingPopulator.populate(entry, shipping)
            rows.add(shipping)
        }
    }
    refundEntries.each { ReturnEntryModel entry ->
        ReportData main = returnReportDataConverter.convert(entry)
        if (main == null) {
            return
        }
        rows.add(main)
        if (hasShippingFee(entry.getShippingFeeByBuyer(), entry.getShippingFeeByBuyerForMerchant(),
                entry.getShippingFeeByMerchant(), entry.getShippingFeeToMerchant())) {
            ReportData shipping = copyRow(main)
            shipping.hasShippingRow = true
            cagRefundReportShippingPopulator.populate(entry, shipping)
            rows.add(shipping)
        }
    }
    return rows
}

ReportData copyRow(ReportData source) {
    ReportData target = new ReportData()
    BeanUtils.copyProperties(source, target)
    return target
}

boolean hasShippingFee(Double a, Double b, Double c, Double d) {
    return nonzero(a) || nonzero(b) || nonzero(c) || nonzero(d)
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
    println "###BEGIN_FILE### kind=${safeKind} name=${name} s3=${s3} truncated=${truncated} bytes=${text.length()}"
    println text
    println "###END_FILE###"
}

OrderModel findOrder(String orderCode) {
    FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code} = ?code ORDER BY {creationtime} DESC")
    query.addQueryParameter("code", orderCode)
    List<OrderModel> result = flexibleSearchService.search(query).result
    return CollectionUtils.isEmpty(result) ? null : result.get(0)
}

List<ConsignmentEntryModel> consignmentEntriesInRange(Date from, Date to) {
    FlexibleSearchQuery query = new FlexibleSearchQuery("""
        SELECT {ce.pk}
        FROM {ConsignmentEntry AS ce JOIN Consignment AS c ON {ce.consignment}={c.pk}}
        WHERE {c.creationtime} >= ?from AND {c.creationtime} <= ?to
        ORDER BY {c.creationtime} DESC
    """)
    query.addQueryParameter("from", DateUtils.truncate(from, Calendar.DAY_OF_MONTH))
    query.addQueryParameter("to", endOfDay(to))
    query.setCount(400)
    List<ConsignmentEntryModel> entries = flexibleSearchService.search(query).result ?: []
    logLine("Date-range consignment entries found: ${entries.size()}")
    return entries
}

List<ReturnEntryModel> returnEntriesInRange(Date from, Date to) {
    FlexibleSearchQuery query = new FlexibleSearchQuery("""
        SELECT {re.pk}
        FROM {ReturnEntry AS re JOIN ReturnRequest AS rr ON {re.returnRequest}={rr.pk}}
        WHERE {rr.xmlGeneratedDate} IS NOT NULL
          AND {rr.xmlGeneratedDate} >= ?from AND {rr.xmlGeneratedDate} <= ?to
        ORDER BY {rr.xmlGeneratedDate} DESC
    """)
    query.addQueryParameter("from", DateUtils.truncate(from, Calendar.DAY_OF_MONTH))
    query.addQueryParameter("to", endOfDay(to))
    query.setCount(400)
    List<ReturnEntryModel> entries = flexibleSearchService.search(query).result ?: []
    logLine("Date-range return entries found: ${entries.size()}")
    return entries
}

List<ConsignmentEntryModel> consignmentEntries(OrderModel order) {
    List<ConsignmentEntryModel> entries = []
    (order.consignments ?: []).each { consignment ->
        Date when = consignment.creationtime ?: order.creationtime
        if (!inDateRange(when)) {
            return
        }
        (consignment.consignmentEntries ?: []).each { entries.add(it) }
    }
    return entries
}

List<ReturnEntryModel> returnEntries(OrderModel order) {
    List<ReturnEntryModel> entries = []
    (order.returnRequests ?: []).each { request ->
        if (request.xmlGeneratedDate == null) {
            logLine("Skip return ${request.code}: xmlGeneratedDate is empty (official Excel also skips these).")
            return
        }
        if (!inDateRange(request.xmlGeneratedDate)) {
            return
        }
        (request.returnEntries ?: []).each { entries.add(it) }
    }
    return entries
}

boolean inDateRange(Date value) {
    Date from = parseDay(MASTER_FROM_DATE)
    Date to = parseDay(MASTER_TO_DATE)
    if (from == null && to == null) {
        return true
    }
    if (value == null) {
        return false
    }
    if (from != null && value.before(DateUtils.truncate(from, Calendar.DAY_OF_MONTH))) {
        return false
    }
    if (to != null && value.after(endOfDay(to))) {
        return false
    }
    return true
}

Date parseDay(String raw) {
    if (StringUtils.isBlank(raw) || raw.contains("__")) {
        return null
    }
    try {
        return new SimpleDateFormat("yyyy-MM-dd").parse(raw.trim())
    } catch (Exception ignored) {
        return null
    }
}

Date endOfDay(Date day) {
    return DateUtils.addSeconds(DateUtils.addDays(DateUtils.truncate(day, Calendar.DAY_OF_MONTH), 1), -1)
}

String blankTo(String value, String fallback) {
    return StringUtils.isBlank(value) ? fallback : value
}
