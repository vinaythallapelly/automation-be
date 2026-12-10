def code = '__CODE__'
def requestId = '__REQUEST_ID__'
def mode = '__MODE__' // SUMMARY | FULL | IMMUTABLE | TIMEZONE

def rules = flexibleSearchService.search(
        "SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='" + code + "'").result
if (rules == null || rules.isEmpty()) {
    println "ERROR=No PromotionSourceRule " + code
    return
}
def rule = rules[0]
def ruleRequestId = rule.approvalRequestId ?: ''
def status = rule.approvalStatus?.code ?: ''
def ruleStatus = rule.status?.code ?: ''
def maker = rule.submittedBy?.uid ?: ''
def submittedAt = rule.submittedAt != null ? rule.submittedAt.toString() : ''
def recipients = ''
if (rule.selectedApprovers != null) {
    recipients = rule.selectedApprovers.collect { it.uid }.join(',')
}

def couponIds = []
try {
    def helper = spring.getBean('cagFlightHelper')
    def found = helper.getCouponCodes(rule)
    if (found != null) {
        couponIds = found
    }
} catch (Exception ignore) {
    // optional
}

def audits = flexibleSearchService.search(
        "SELECT {pk} FROM {PromotionApprovalAudit} WHERE {promotionCode}='" + code
                + "' ORDER BY {actedAt} ASC, {creationtime} ASC, {pk} ASC").result
def auditCount = audits == null ? 0 : audits.size()

if ('FULL'.equalsIgnoreCase(mode)) {
    println "OK=AUDIT_FULL;CODE=" + code \
            + ";STATUS=" + status \
            + ";RULESTATUS=" + ruleStatus \
            + ";REQUEST=" + ruleRequestId \
            + ";MAKER=" + maker \
            + ";APPROVER=" + (rule.approver?.uid ?: '') \
            + ";RECIPIENTS=" + recipients \
            + ";VER=" + (rule.version == null ? '' : rule.version) \
            + ";COUPON=" + couponIds.join(',') \
            + ";AUDITCOUNT=" + auditCount
    if (audits != null) {
        int i = 0
        for (def a : audits) {
            i++
            def prev = a.previousStatus?.code ?: ''
            def next = a.newStatus?.code ?: ''
            def acted = a.actedAt == null ? '' : a.actedAt.getTime()
            println "AUDIT;" + i \
                    + ";CODE=" + (a.code ?: '') \
                    + ";REQUEST=" + (a.requestId ?: '') \
                    + ";PROMO=" + (a.promotionCode ?: '') \
                    + ";PREV=" + prev \
                    + ";NEW=" + next \
                    + ";DECISION=" + (a.decision ?: '') \
                    + ";REASON=" + String.valueOf(a.reason ?: '').replace(';', ',').replace('\n', ' ') \
                    + ";MAKER=" + (a.maker?.uid ?: '') \
                    + ";APPROVER=" + (a.approver?.uid ?: '') \
                    + ";RECIPIENTS=" + String.valueOf(a.recipients ?: '').replace(';', ',') \
                    + ";PUB=" + String.valueOf(a.publicationResult ?: '').replace(';', ',') \
                    + ";CHANGED=" + String.valueOf(a.changedFields ?: '').replace(';', ',') \
                    + ";VERREF=" + (a.versionReference ?: '') \
                    + ";RULEVER=" + (a.ruleVersion == null ? '' : a.ruleVersion) \
                    + ";ACTEDMS=" + acted \
                    + ";PROMO_PK=" + (a.promotionRule == null ? '' : a.promotionRule.pk)
        }
    }
    return
}

if ('IMMUTABLE'.equalsIgnoreCase(mode)) {
    if (auditCount == 0) {
        println "ERROR=No audits to test immutability for " + code
        return
    }
    def a = audits[0]
    def modifyBlocked = false
    def removeBlocked = false
    def modifyMsg = ''
    def removeMsg = ''
    try {
        a.reason = (a.reason ?: '') + ' hub-mutate'
        modelService.save(a)
    } catch (Exception ex) {
        modifyBlocked = true
        modifyMsg = String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
    try {
        modelService.remove(a)
    } catch (Exception ex) {
        removeBlocked = true
        removeMsg = String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
    modelService.refresh(a)
    println "OK=AUDIT_IMMUTABLE;CODE=" + code \
            + ";MODIFY_BLOCKED=" + modifyBlocked \
            + ";REMOVE_BLOCKED=" + removeBlocked \
            + ";MODIFY_MSG=" + modifyMsg \
            + ";REMOVE_MSG=" + removeMsg \
            + ";AUDITCODE=" + (a.code ?: '')
    return
}

if ('TIMEZONE'.equalsIgnoreCase(mode)) {
    def cfg = spring.getBean('configurationService').getConfiguration()
    def zone = cfg.getString('cag.promotion.approval.timezone', 'Asia/Singapore')
    def fmt = java.time.format.DateTimeFormatter.ofPattern('yyyy-MM-dd HH:mm:ss z', java.util.Locale.ENGLISH)
            .withZone(java.time.ZoneId.of(zone))
    def samples = []
    if (audits != null) {
        for (def a : audits) {
            if (a.actedAt != null) {
                samples.add(fmt.format(a.actedAt.toInstant()))
            }
            if (samples.size() >= 5) {
                break
            }
        }
    }
    // Same zone abbreviation across stamps (e.g. SGT for Asia/Singapore).
    def allSameZone = samples.size() >= 1 && samples.collect { it.split(' ').last() }.unique().size() == 1
    println "OK=AUDIT_TIMEZONE;CODE=" + code \
            + ";ZONE=" + zone \
            + ";SAMPLES=" + samples.join('|') \
            + ";CONSISTENT=" + allSameZone \
            + ";COUNT=" + samples.size()
    return
}

// SUMMARY (default / legacy)
def auditRequest = ''
def auditDecision = ''
def auditMaker = ''
if (auditCount > 0) {
    def a = audits[auditCount - 1] // latest by ASC order
    auditRequest = a.requestId ?: ''
    auditDecision = a.decision ?: ''
    auditMaker = a.maker?.uid ?: ''
}

def okId = (requestId && (requestId.equals(ruleRequestId) || requestId.equals(auditRequest)))
        || (ruleRequestId && ruleRequestId.startsWith('PR-'))
println "OK=AUDIT;CODE=" + code \
        + ";STATUS=" + status \
        + ";REQUEST=" + ruleRequestId \
        + ";MAKER=" + maker \
        + ";RECIPIENTS=" + recipients \
        + ";SUBMITTEDAT=" + submittedAt \
        + ";AUDITCOUNT=" + auditCount \
        + ";AUDITREQUEST=" + auditRequest \
        + ";AUDITDECISION=" + auditDecision \
        + ";AUDITMAKER=" + auditMaker \
        + ";MATCH=" + okId
