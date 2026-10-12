import groovy.json.JsonOutput
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.processengine.model.ProcessTaskLogModel
import de.hybris.platform.processengine.model.ProcessTaskModel
import de.hybris.platform.returns.model.ReturnProcessModel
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
    println "###BEGIN_RETURN_PROCESS###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_RETURN_PROCESS###"
}

def searchOne(String type, String where, String code) {
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {${type}} WHERE ${where} ORDER BY {creationtime} DESC")
    query.addQueryParameter("code", code)
    query.setCount(5)
    def result = flexibleSearchService.search(query)
    return result.result.isEmpty() ? null : result.result.get(0)
}

def dumpProcess(ReturnProcessModel p, String orderCode) {
    def rr = p.returnRequest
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
    [
        processCode        : text(p.code),
        definition         : text(p.processDefinitionName),
        state              : codeOf(p.state),
        creationtime       : fmt(p.creationtime),
        modifiedtime       : fmt(p.modifiedtime),
        orderCode          : text(orderCode ?: rr?.order?.code),
        returnRequestCode  : text(rr?.code),
        returnStatus       : codeOf(rr?.status),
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
    ReturnRequestModel returnRequest = null
    ReturnProcessModel processDirect = null
    if (order == null) {
        returnRequest = searchOne("ReturnRequest", "{code}=?code", code) as ReturnRequestModel
        order = returnRequest?.order
    }
    if (order == null) {
        processDirect = searchOne("ReturnProcess", "{code}=?code", code) as ReturnProcessModel
        returnRequest = processDirect?.returnRequest
        order = returnRequest?.order
    }
    if (order == null && processDirect == null) {
        printDump([error: "No order / return request / return process for ${code}"])
        return
    }
    def seen = [] as Set
    def processes = []
    if (processDirect != null) {
        seen.add(processDirect.pk)
        processes << dumpProcess(processDirect, order?.code)
    }
    (order?.returnRequests ?: []).each { ReturnRequestModel rr ->
        (rr.returnProcess ?: []).each { rp ->
            def p = rp as ReturnProcessModel
            if (seen.add(p.pk)) {
                processes << dumpProcess(p, order?.code)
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
