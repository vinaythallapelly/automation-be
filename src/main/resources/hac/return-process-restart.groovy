import groovy.json.JsonOutput
import de.hybris.platform.processengine.BusinessProcessService
import de.hybris.platform.returns.model.ReturnProcessModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

@Field String PROCESS_CODE = "__PROCESS_CODE__"
@Field String ACTION_ID = "__ACTION_ID__"
@Field String NODE_TYPE = "__NODE_TYPE__"
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")
@Field def modelService = spring.getBean("modelService")
@Field BusinessProcessService businessProcessService = spring.getBean("businessProcessService")

def printDump(payload) {
    println "###BEGIN_RETURN_PROCESS###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_RETURN_PROCESS###"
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

searchRestrictionService.disableSearchRestrictions()
try {
    def processCode = PROCESS_CODE?.trim()
    def actionId = ACTION_ID?.trim()
    def nodeType = NODE_TYPE?.trim()?.toLowerCase()
    if (!processCode || !actionId) {
        printDump([ok: false, error: "processCode and actionId are required"])
        return
    }
    def query = new FlexibleSearchQuery("SELECT {pk} FROM {ReturnProcess} WHERE {code}=?code")
    query.addQueryParameter("code", processCode)
    def result = flexibleSearchService.search(query)
    if (result.result.isEmpty()) {
        printDump([ok: false, error: "Return process not found: ${processCode}"])
        return
    }
    ReturnProcessModel process = result.result.get(0) as ReturnProcessModel
    modelService.refresh(process)
    def stateBefore = codeOf(process.state)
    def mode = "restart"
    def eventId = ""
    if ("wait".equals(nodeType) && "WAITING".equalsIgnoreCase(stateBefore)) {
        if ("waitFor_refundInitiation".equals(actionId)) {
            eventId = process.code + "_InitiateRefund"
        } else if ("waitForPaymentStatus".equals(actionId)) {
            eventId = process.code + "_InitiateCaptureRefund"
        }
        if (eventId) {
            mode = "event"
            businessProcessService.triggerEvent(eventId)
        } else {
            businessProcessService.restartProcess(process, actionId)
        }
    } else {
        businessProcessService.restartProcess(process, actionId)
    }
    modelService.refresh(process)
    printDump([
        ok           : true,
        processCode  : process.code,
        actionId     : actionId,
        mode         : mode,
        eventId      : eventId,
        stateBefore  : stateBefore,
        stateAfter   : codeOf(process.state),
        definition   : process.processDefinitionName,
        returnRequest: process.returnRequest?.code
    ])
} catch (Exception e) {
    printDump([ok: false, error: String.valueOf(e.message ?: e)])
} finally {
    searchRestrictionService.enableSearchRestrictions()
}
