import groovy.json.JsonOutput
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.ordersplitting.model.ConsignmentProcessModel
import de.hybris.platform.processengine.model.ProcessTaskLogModel
import de.hybris.platform.processengine.model.ProcessTaskModel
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
        return null
    }
}

def text(v) {
    v == null ? "" : String.valueOf(v)
}

def codeOf(v) {
    if (v == null) {
        return ""
    }
    try {
        def c = v.hasProperty("code") ? v.code : v
        return c == null ? String.valueOf(v) : String.valueOf(c)
    } catch (ignored) {
        return String.valueOf(v)
    }
}

def fmt(d) {
    if (d == null) {
        return ""
    }
    return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(d)
}

def printDump(payload) {
    println "###BEGIN_CONSIGNMENT_PROCESS###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_CONSIGNMENT_PROCESS###"
}

def searchOne(String type, String where, String code) {
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {${type}} WHERE ${where} ORDER BY {creationtime} DESC")
    query.addQueryParameter("code", code)
    query.setCount(5)
    def result = flexibleSearchService.search(query)
    return result.result.isEmpty() ? null : result.result.get(0)
}

def dumpProcess(ConsignmentProcessModel p) {
    def c = p.consignment
    def current = []
    (p.currentTasks ?: []).each { task ->
        def t = task as ProcessTaskModel
        current << text(prop(t, "action") ?: prop(t, "actionId") ?: t)
    }
    def logs = []
    def taskLogs = (p.taskLogs ?: []).toList()
    taskLogs.sort { a, b ->
        def da = prop(a, "endDate") ?: prop(a, "startDate") ?: prop(a, "creationtime")
        def db = prop(b, "endDate") ?: prop(b, "startDate") ?: prop(b, "creationtime")
        String.valueOf(da) <=> String.valueOf(db)
    }
    def lastLogs = taskLogs.size() > 12 ? taskLogs.subList(taskLogs.size() - 12, taskLogs.size()) : taskLogs
    lastLogs.each { log ->
        def l = log as ProcessTaskLogModel
        logs << [
            actionId : text(prop(l, "actionId")),
            status   : codeOf(prop(l, "status") ?: prop(l, "returnCode")),
            start    : fmt(prop(l, "startDate") ?: prop(l, "creationtime")),
            end      : fmt(prop(l, "endDate") ?: prop(l, "modifiedtime"))
        ]
    }
    def last = logs.isEmpty() ? [:] : logs.last()
    def definition = text(p.processDefinitionName)
    def kind = text(prop(c, "travellerOrNonTraveller"))
    if (!kind) {
        kind = definition.contains("hd-consignment") ? "non-traveller" : "traveller"
    }
    [
        processCode        : text(p.code),
        definition         : definition,
        kind               : kind,
        state              : codeOf(p.state),
        creationtime       : fmt(p.creationtime),
        modifiedtime       : fmt(p.modifiedtime),
        orderCode          : text(c?.order?.code),
        consignmentCode    : text(c?.code),
        consignmentStatus  : codeOf(c?.status),
        checkoutType       : codeOf(prop(c, "checkoutType")),
        currentNodes       : current,
        lastActionId       : text(last.actionId),
        lastActionStatus   : text(last.status),
        taskLogs           : logs
    ]
}

searchRestrictionService.disableSearchRestrictions()
try {
    def code = ORDER_CODE?.trim()
    if (!code) {
        printDump([error: "ORDER_CODE is required"])
        return
    }
    OrderModel order = searchOne("Order", "{code}=?code", code) as OrderModel
    ConsignmentModel consignment = null
    ConsignmentProcessModel processDirect = null
    if (order == null) {
        consignment = searchOne("Consignment", "{code}=?code", code) as ConsignmentModel
        order = consignment?.order as OrderModel
    }
    if (order == null) {
        processDirect = searchOne("ConsignmentProcess", "{code}=?code", code) as ConsignmentProcessModel
        consignment = processDirect?.consignment
        order = consignment?.order as OrderModel
    }
    if (order == null && processDirect == null) {
        printDump([error: "No order / consignment / consignment process for ${code}"])
        return
    }
    def seen = [] as Set
    def processes = []
    if (processDirect != null) {
        seen.add(processDirect.pk)
        processes << dumpProcess(processDirect)
    }
    (order?.consignments ?: []).each { ConsignmentModel c ->
        (c.consignmentProcesses ?: []).each { cp ->
            def p = cp as ConsignmentProcessModel
            if (seen.add(p.pk)) {
                processes << dumpProcess(p)
            }
        }
    }
    processes.sort { a, b -> String.valueOf(b.creationtime) <=> String.valueOf(a.creationtime) }
    printDump([
        ok        : true,
        orderCode : text(order?.code),
        input     : code,
        processes : processes
    ])
} catch (Exception e) {
    printDump([error: String.valueOf(e.message ?: e)])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
