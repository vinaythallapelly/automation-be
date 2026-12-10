/**
 * Hub Solr index trigger — performCronJob for promo / product indexer cron jobs.
 * Payload JSON injected as __PAYLOAD__.
 *
 * Modes:
 *   RUN    — start cron job(s), optionally wait until finished
 *   STATUS — report status/result for cron job(s)
 */
import groovy.json.JsonSlurper
import de.hybris.platform.cronjob.enums.CronJobStatus

def payloadRaw = '''__PAYLOAD__'''
def payload = new JsonSlurper().parseText(payloadRaw)
def mode = (payload.mode ?: 'RUN').toString().toUpperCase()
def wait = payload.wait != null ? Boolean.valueOf(String.valueOf(payload.wait)) : true
int waitSeconds = payload.waitSeconds != null ? Integer.valueOf(String.valueOf(payload.waitSeconds)) : 300
int pollMs = payload.pollMs != null ? Integer.valueOf(String.valueOf(payload.pollMs)) : 5000

def defaultJobs = [
        'cag_promotions-full-cronjob',
        'full-cagIndex-cronJob'
]
def cronCodes = (payload.cronJobCodes ?: defaultJobs) as List
if (cronCodes.isEmpty()) {
    cronCodes = defaultJobs
}

def cronJobService = spring.getBean('cronJobService')
def modelService = spring.getBean('modelService')

def statusOf = { cj ->
    def st = cj?.status?.code ?: cj?.status?.toString() ?: ''
    def res = cj?.result?.code ?: cj?.result?.toString() ?: ''
    return [code: cj?.code, status: st, result: res]
}

def waitFinished = { cj, seconds ->
    long deadline = System.currentTimeMillis() + (seconds * 1000L)
    while (System.currentTimeMillis() < deadline) {
        modelService.refresh(cj)
        def st = cj.status
        if (st == CronJobStatus.FINISHED || st == CronJobStatus.ABORTED
                || 'FINISHED'.equalsIgnoreCase(String.valueOf(st?.code ?: st))
                || 'ABORTED'.equalsIgnoreCase(String.valueOf(st?.code ?: st))) {
            return true
        }
        Thread.sleep(pollMs)
    }
    modelService.refresh(cj)
    return false
}

println "MODE=${mode}"
def results = []
def allOk = true

cronCodes.each { rawCode ->
    def code = String.valueOf(rawCode).trim()
    if (!code) {
        return
    }
    def cj
    try {
        cj = cronJobService.getCronJob(code)
    } catch (Exception ex) {
        println "ERROR=CronJob not found: ${code}"
        allOk = false
        results << [code: code, ok: false, error: 'NOT_FOUND']
        return
    }
    if (cj == null) {
        println "ERROR=CronJob not found: ${code}"
        allOk = false
        results << [code: code, ok: false, error: 'NOT_FOUND']
        return
    }

    if ('STATUS'.equals(mode)) {
        def s = statusOf(cj)
        println "CRON=${s.code} STATUS=${s.status} RESULT=${s.result}"
        results << [code: s.code, ok: true, status: s.status, result: s.result]
        return
    }

    try {
        println "START=${code}"
        cronJobService.performCronJob(cj, true)
        modelService.refresh(cj)
        def finished = true
        if (wait) {
            finished = waitFinished(cj, waitSeconds)
        }
        def s = statusOf(cj)
        println "CRON=${s.code} STATUS=${s.status} RESULT=${s.result} WAIT_DONE=${finished}"
        if (!finished || 'ERROR'.equalsIgnoreCase(String.valueOf(s.result)) || 'FAILURE'.equalsIgnoreCase(String.valueOf(s.result))) {
            allOk = false
        }
        results << [code: s.code, ok: finished, status: s.status, result: s.result, waitDone: finished]
    } catch (Exception ex) {
        println "ERROR=Failed ${code}: ${String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')}"
        allOk = false
        results << [code: code, ok: false, error: String.valueOf(ex.message)]
    }
}

println "OK=${allOk ? 'SOLR_INDEX' : 'SOLR_INDEX_PARTIAL'}"
return allOk ? 'OK' : 'PARTIAL'
