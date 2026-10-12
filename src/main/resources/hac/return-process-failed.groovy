import groovy.json.JsonOutput
import de.hybris.platform.processengine.enums.ProcessState
import de.hybris.platform.processengine.model.ProcessTaskLogModel
import de.hybris.platform.processengine.model.ProcessTaskModel
import de.hybris.platform.returns.model.ReturnProcessModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

@Field int MAX_RESULTS = Integer.parseInt("__MAX__")
@Field String DEFINITION = "cag-return-process-v4"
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

def dumpProcess(ReturnProcessModel p) {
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
        processCode       : text(p.code),
        definition        : text(p.processDefinitionName),
        state             : codeOf(p.state),
        creationtime      : fmt(p.creationtime),
        modifiedtime      : fmt(p.modifiedtime),
        orderCode         : text(rr?.order?.code),
        returnRequestCode : text(rr?.code),
        returnStatus      : codeOf(rr?.status),
        currentNodes      : current,
        lastActionId      : text(last.actionId),
        lastActionStatus  : text(last.status),
        taskLogs          : logs
    ]
}

searchRestrictionService.disableSearchRestrictions()
try {
    int limit = MAX_RESULTS > 0 ? Math.min(MAX_RESULTS, 50) : 40
    def query = new FlexibleSearchQuery(
            "SELECT {pk} FROM {ReturnProcess} WHERE {processDefinitionName}=?def AND {state}=?state ORDER BY {modifiedtime} DESC"
    )
    query.addQueryParameter("def", DEFINITION)
    query.addQueryParameter("state", ProcessState.ERROR)
    query.setCount(limit)
    def result = flexibleSearchService.search(query)
    def processes = []
    (result.result ?: []).each { row ->
        processes << dumpProcess(row as ReturnProcessModel)
    }
    printDump([
        ok         : true,
        definition : DEFINITION,
        state      : "ERROR",
        found      : processes.size(),
        processes  : processes
    ])
} catch (Exception e) {
    printDump([error: String.valueOf(e.message ?: e)])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
