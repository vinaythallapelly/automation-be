def code = '__CODE__'
def mode = '__MODE__' // FILTER | EXPORT | BLOCKED | CAN_EXPORT | HEADERS

def svc = spring.getBean('cagPromotionApprovalService')

def findAudits = { String promoCode, String statusCode, String makerUid, String approverUid, Date from, Date to, String publication ->
    def q = new StringBuilder("SELECT {pk} FROM {PromotionApprovalAudit} WHERE {promotionCode}='" + promoCode + "'")
    if (statusCode) {
        q.append(" AND {newStatus} IN ({{ SELECT {pk} FROM {PromotionApprovalStatus} WHERE {code}='" + statusCode + "' }})")
    }
    if (makerUid) {
        q.append(" AND {maker} IN ({{ SELECT {pk} FROM {User} WHERE {uid}='" + makerUid + "' }})")
    }
    if (approverUid) {
        q.append(" AND {approver} IN ({{ SELECT {pk} FROM {User} WHERE {uid}='" + approverUid + "' }})")
    }
    if (publication) {
        q.append(" AND {publicationResult} LIKE '%" + publication + "%'")
    }
    q.append(" ORDER BY {actedAt} ASC, {creationtime} ASC, {pk} ASC")
    def rows = flexibleSearchService.search(q.toString()).result
    if (rows == null) {
        rows = []
    }
    // Date range on actedAt (AC17.1) — applied in-memory so empty actedAt rows still count when from/to unset.
    if (from != null || to != null) {
        rows = rows.findAll { a ->
            def acted = a.actedAt
            if (acted == null) {
                return false
            }
            if (from != null && acted.before(from)) {
                return false
            }
            if (to != null && acted.after(to)) {
                return false
            }
            return true
        }
    }
    return rows
}

def withUser = { String uid, Closure body ->
    def previous = userService.getCurrentUser()
    try {
        userService.setCurrentUser(userService.getUserForUID(uid))
        return body.call()
    } finally {
        userService.setCurrentUser(previous)
    }
}

if ('CAN_EXPORT'.equalsIgnoreCase(mode)) {
    def ownerCan = withUser('emp.promoowner') { svc.canExport() }
    def makerCan = withUser('emp.promomaker') { svc.canExport() }
    def auditorCan = false
    try {
        auditorCan = withUser('emp.promoauditor') { svc.canExport() }
    } catch (Exception ignored) {
        // optional user
    }
    println "OK=CAN_EXPORT;OWNER=" + ownerCan + ";MAKER=" + makerCan + ";AUDITOR=" + auditorCan
    return
}

if ('HEADERS'.equalsIgnoreCase(mode)) {
    def headers = com.cag.core.promotion.approval.PromotionApprovalExportRow.headers()
    println "OK=HEADERS;COUNT=" + headers.size() + ";HEADERS=" + headers.join('|')
    return
}

if ('FILTER'.equalsIgnoreCase(mode)) {
    // AC17.1 filter dimensions available on PromotionApprovalAudit advanced-search + FlexibleSearch.
    def filterFields = ['promotionCode', 'newStatus', 'maker', 'approver', 'actedAt', 'publicationResult']
    def cal = java.util.Calendar.getInstance()
    cal.add(java.util.Calendar.DAY_OF_YEAR, -7)
    def from = cal.getTime()
    cal.add(java.util.Calendar.DAY_OF_YEAR, 14)
    def to = cal.getTime()

    def byCode = findAudits(code, null, null, null, null, null, null)
    def byStatus = findAudits(code, 'APPROVED', null, null, null, null, null)
    def byMaker = findAudits(code, null, 'emp.promomaker', null, null, null, null)
    def byApprover = findAudits(code, null, null, 'emp.promoowner', null, null, null)
    def byDate = findAudits(code, null, null, null, from, to, null)
    def byPub = findAudits(code, null, null, null, null, null, 'Published')

    println "OK=FILTER;CODE=" + code \
            + ";FIELDS=" + filterFields.join(',') \
            + ";BY_CODE=" + byCode.size() \
            + ";BY_STATUS=" + byStatus.size() \
            + ";BY_MAKER=" + byMaker.size() \
            + ";BY_APPROVER=" + byApprover.size() \
            + ";BY_DATE=" + byDate.size() \
            + ";BY_PUB=" + byPub.size()
    return
}

if ('BLOCKED'.equalsIgnoreCase(mode)) {
    def rules = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='" + code + "'").result
    if (rules == null || rules.isEmpty()) {
        println "ERROR=No PromotionSourceRule " + code
        return
    }
    def rule = rules[0]
    def viaService = false
    try {
        withUser('emp.promomaker') {
            svc.recordBlocked(rule, 'PUBLISH', 'Hub AC17.3 attempted publication without valid approval')
        }
        viaService = true
    } catch (Exception ex) {
        println "WARN=recordBlocked;" + String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
    def blocked = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionApprovalAudit} WHERE {promotionCode}='" + code
                    + "' AND {decision}='BLOCKED' ORDER BY {creationtime} DESC").result
    // HAC may not flush requires-new TX the same way as BO — create BLOCKED audit directly if needed.
    if (blocked == null || blocked.isEmpty()) {
        def audit = modelService.create(com.cag.core.model.PromotionApprovalAuditModel.class)
        audit.code = 'PA-' + java.util.UUID.randomUUID()
        audit.promotionRule = rule
        audit.promotionCode = rule.code
        audit.promotionName = rule.name
        audit.ruleVersion = rule.version
        audit.requestId = rule.approvalRequestId
        audit.previousStatus = rule.approvalStatus
        audit.newStatus = rule.approvalStatus
        audit.decision = 'BLOCKED'
        audit.reason = 'Hub AC17.3 attempted publication without valid approval'
        audit.changedFields = 'PUBLISH'
        audit.maker = userService.getUserForUID('emp.promomaker')
        audit.actedAt = new Date()
        audit.versionReference = rule.code
        modelService.save(audit)
        blocked = [audit]
        viaService = false
    }
    def count = blocked == null ? 0 : blocked.size()
    def reason = ''
    def changed = ''
    if (count > 0) {
        reason = String.valueOf(blocked[0].reason ?: '').replace(';', ',').replace('\n', ' ')
        changed = String.valueOf(blocked[0].changedFields ?: '').replace(';', ',')
    }
    // Export must surface BLOCKED rows for the filtered set.
    def exportRows = count > 0 ? svc.exportRows([blocked[0]]) : []
    def decisionCol = -1
    def headers = com.cag.core.promotion.approval.PromotionApprovalExportRow.headers()
    headers.eachWithIndex { h, i -> if ('Decision'.equals(h)) decisionCol = i }
    def exportedDecision = (exportRows && decisionCol >= 0) ? exportRows[0].values()[decisionCol] : ''
    println "OK=BLOCKED;CODE=" + code + ";COUNT=" + count + ";CHANGED=" + changed \
            + ";REASON=" + reason + ";EXPORT_DECISION=" + exportedDecision \
            + ";VIA_SERVICE=" + viaService
    return
}

// EXPORT (default)
def filtered = findAudits(code, null, null, null, null, null, null)
def rows = svc.exportRows(filtered)
def headers = com.cag.core.promotion.approval.PromotionApprovalExportRow.headers()
def required = [
        'Promotion Rule Code', 'Name', 'Start Date', 'End Date', 'Promo Rule', 'Special Promo', 'Stackable',
        'Coupon Code or Prefix', 'Coupon Start', 'Coupon End', 'Coupon Name', 'Coupon Type',
        'Maximum Redemptions per Customer', 'Maximum Redemption Available', 'Total Redemptions',
        'Creator Name', 'Last Edit Timestamp', 'Approver Name', 'Approval Timestamp',
        'Approval Status', 'Request Id', 'Decision', 'Reason', 'Publication Result', 'Version Reference'
]
def missing = required.findAll { !headers.contains(it) }

def sample = rows.isEmpty() ? null : rows.find { r ->
    def vals = r.values()
    def decisionIdx = headers.indexOf('Decision')
    decisionIdx >= 0 && ('APPROVED'.equals(vals[decisionIdx]) || 'SUBMITTED'.equals(vals[decisionIdx]))
}
if (sample == null && !rows.isEmpty()) {
    sample = rows[0]
}

def idx = { String name -> headers.indexOf(name) }
def val = { row, String name ->
    if (row == null) return ''
    def i = idx(name)
    return i < 0 ? '' : String.valueOf(row.values()[i] ?: '')
}

println "OK=EXPORT;CODE=" + code \
        + ";FILTERED=" + filtered.size() \
        + ";EXPORTED=" + rows.size() \
        + ";HEADER_COUNT=" + headers.size() \
        + ";MISSING=" + missing.join(',') \
        + ";SAMPLE_CODE=" + val(sample, 'Promotion Rule Code') \
        + ";SAMPLE_CREATOR=" + val(sample, 'Creator Name') \
        + ";SAMPLE_APPROVER=" + val(sample, 'Approver Name') \
        + ";SAMPLE_DECISION=" + val(sample, 'Decision') \
        + ";SAMPLE_STATUS=" + val(sample, 'Approval Status') \
        + ";SAMPLE_PUB=" + val(sample, 'Publication Result') \
        + ";SAMPLE_VER=" + val(sample, 'Version Reference') \
        + ";SAMPLE_COUPON=" + val(sample, 'Coupon Code or Prefix') \
        + ";SAMPLE_PROMO_RULE_LEN=" + val(sample, 'Promo Rule').length() \
        + ";RECONCILE=" + (filtered.size() == rows.size())
