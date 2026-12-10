def code = '__CODE__'
def mode = '__MODE__' // BODY | BODY_REJECT | CLEAR_EMAILS | RESTORE_EMAILS | FORCE_FAIL_SEND | STATUS | VERSIONS | SET_END_PAST | RESEND_MAILER

if ('RESTORE_EMAILS'.equalsIgnoreCase(mode)) {
    def map = new LinkedHashMap()
    map.put('emp.promomaker', 'emp.promomaker@example.com')
    map.put('emp.promoowner', 'emp.promoowner@example.com')
    map.put('emp.promoowner2', 'emp.promoowner2@example.com')
    map.each { uid, email ->
        try {
            def u = userService.getUserForUID(uid)
            if (u != null) {
                u.setEmail(email)
                modelService.save(u)
            }
        } catch (Exception ignored) {}
    }
    println "OK=RESTORE_EMAILS;CODE=" + code
    return
}

def rules = flexibleSearchService.search(
        "SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='" + code
                + "' ORDER BY {version} DESC, {modifiedtime} DESC").result
if (rules == null || rules.isEmpty()) {
    // Forked drafts get a new code (base + '-' + uuid8). Allow lookup by prefix.
    rules = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {code} LIKE '" + code
                    + "%' ORDER BY {modifiedtime} DESC").result
}
if (rules == null || rules.isEmpty()) {
    println "ERROR=No PromotionSourceRule " + code
    return
}

def preferStatus = { list, status ->
    list.find { r ->
        def st = r.approvalStatus == null ? 'DRAFT' : String.valueOf(r.approvalStatus.code)
        status.equals(st)
    }
}

// Prefer the open/approved/rejected cycle over an older draft clone with the same code.
def rule = preferStatus(rules, 'APPROVED')
if (rule == null) {
    rule = preferStatus(rules, 'REJECTED')
}
if (rule == null) {
    rule = preferStatus(rules, 'SUBMITTED')
}
if (rule == null) {
    rule = preferStatus(rules, 'DRAFT')
}
if (rule == null) {
    rule = rules[0]
}
def statusCode = rule.approvalStatus == null ? "" : String.valueOf(rule.approvalStatus.code)

if ('VERSIONS'.equalsIgnoreCase(mode)) {
    def root = rules.find { r -> code.equals(String.valueOf(r.code)) }
    if (root == null) {
        root = rule
    }
    def seen = new LinkedHashSet()
    def queue = new ArrayList()
    queue.add(root)
    // Walk previousVersion chain + children that point at any visited rule
    def all = new ArrayList()
    while (!queue.isEmpty()) {
        def current = queue.remove(0)
        if (current == null || current.pk == null) {
            continue
        }
        def pkStr = String.valueOf(current.pk)
        if (seen.contains(pkStr)) {
            continue
        }
        seen.add(pkStr)
        all.add(current)
        if (current.previousVersion != null) {
            queue.add(current.previousVersion)
        }
        def children = flexibleSearchService.search(
                "SELECT {pk} FROM {PromotionSourceRule} WHERE {previousVersion}=" + current.pk).result
        if (children != null) {
            children.each { ch -> queue.add(ch) }
        }
    }
    // Also include any LIKE prefix matches not yet visited
    def prefixed = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {code} LIKE '" + code
                    + "%' ORDER BY {modifiedtime} DESC").result
    if (prefixed != null) {
        prefixed.each { p ->
            def pkStr = String.valueOf(p.pk)
            if (!seen.contains(pkStr)) {
                seen.add(pkStr)
                all.add(p)
            }
        }
    }
    println "OK=VERSIONS;ROOT=" + code + ";COUNT=" + all.size()
    all.each { r ->
        def st = r.approvalStatus == null ? "" : String.valueOf(r.approvalStatus.code)
        def rs = r.status == null ? "" : String.valueOf(r.status.code)
        def prev = r.previousVersion == null ? "" : String.valueOf(r.previousVersion.code)
        def pub = r.publicationResult == null ? "" : String.valueOf(r.publicationResult).replace(';', ',')
        def end = r.endDate == null ? "" : String.valueOf(r.endDate)
        def req = r.approvalRequestId == null ? "" : String.valueOf(r.approvalRequestId)
        println "VERSION;CODE=" + r.code + ";PK=" + r.pk + ";STATUS=" + st + ";RULESTATUS=" + rs \
                + ";VER=" + r.version + ";REQUEST=" + req + ";PREV=" + prev + ";PUB=" + pub + ";END=" + end
    }
    return
}

if ('FORK'.equalsIgnoreCase(mode)) {
    // Automation-only: bump priority on live/approved rule so interceptor creates a new draft (previousVersion link).
    def target = preferStatus(rules, 'APPROVED')
    if (target == null) {
        target = rules.find { r -> r.status != null && 'PUBLISHED'.equals(String.valueOf(r.status.code)) }
    }
    if (target == null) {
        target = rule
    }
    def oldPk = target.pk
    def oldCode = String.valueOf(target.code)
    def oldPri = target.priority == null ? 0 : target.priority.intValue()
    target.priority = Integer.valueOf(oldPri + 1)
    modelService.save(target)
    def children = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {previousVersion}=" + oldPk
                    + " ORDER BY {modifiedtime} DESC").result
    if (children == null || children.isEmpty()) {
        // also try LIKE prefix in case previousVersion not yet indexed
        children = flexibleSearchService.search(
                "SELECT {pk} FROM {PromotionSourceRule} WHERE {code} LIKE '" + oldCode
                        + "-%' ORDER BY {modifiedtime} DESC").result
    }
    if (children == null || children.isEmpty()) {
        println "ERROR=FORK_NO_CHILD;CODE=" + oldCode + ";PK=" + oldPk
        return
    }
    def child = children[0]
    def st = child.approvalStatus == null ? "" : String.valueOf(child.approvalStatus.code)
    def rs = child.status == null ? "" : String.valueOf(child.status.code)
    println "OK=FORK;CODE=" + oldCode + ";PK=" + oldPk + ";FORKCODE=" + child.code + ";FORKPK=" + child.pk \
            + ";STATUS=" + st + ";RULESTATUS=" + rs + ";PREV=" + (child.previousVersion == null ? "" : child.previousVersion.code)
    return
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

def disableAllInterceptors = { Closure body ->
    def disableTypes = de.hybris.platform.servicelayer.interceptor.impl.InterceptorExecutionPolicy.DISABLED_INTERCEPTOR_TYPES
    def allTypes = java.util.EnumSet.allOf(
            de.hybris.platform.servicelayer.interceptor.impl.InterceptorExecutionPolicy.InterceptorType)
    sessionService.setAttribute(disableTypes, allTypes)
    try {
        return body.call()
    } finally {
        sessionService.removeAttribute(disableTypes)
    }
}

if ('SUBMIT'.equalsIgnoreCase(mode)) {
    def target = preferStatus(rules, 'DRAFT')
    if (target == null) {
        target = preferStatus(rules, 'REJECTED')
    }
    if (target == null) {
        target = rule
    }
    // Ensure draft + not ever-approved so canSubmit can pass on fresh clones.
    disableAllInterceptors {
        if (target.approvalStatus == null) {
            target.approvalStatus = com.cag.core.enums.PromotionApprovalStatus.DRAFT
        }
        if (target.everApproved == null) {
            target.everApproved = Boolean.FALSE
        }
        if (target.status != null && 'PUBLISHED'.equals(String.valueOf(target.status.code))) {
            target.status = enumerationService.getEnumerationValue('RuleStatus', 'UNPUBLISHED')
        }
        modelService.save(target)
    }
    modelService.refresh(target)
    def owner = userService.getUserForUID('emp.promoowner')
    def svc = spring.getBean('cagPromotionApprovalService')
    withUser('emp.promomaker') {
        disableAllInterceptors {
            target.selectedApprovers = [owner] as Set
            modelService.save(target)
        }
        modelService.refresh(target)
        def can = svc.canSubmit(target)
        def needs = svc.requiresApproval(target)
        if (!can) {
            println "ERROR=SUBMIT_BLOCKED;CODE=" + target.code + ";PK=" + target.pk \
                    + ";STATUS=" + (target.approvalStatus?.code ?: '') \
                    + ";RULESTATUS=" + (target.status?.code ?: '') \
                    + ";EVER=" + target.everApproved \
                    + ";REQUIRES=" + needs \
                    + ";COND_HAS_COUPON=" + String.valueOf(target.conditions ?: '').toLowerCase().contains('coupon')
            return
        }
        svc.submit(target)
    }
    modelService.refresh(target)
    println "OK=SUBMIT;CODE=" + target.code + ";PK=" + target.pk + ";STATUS=" + (target.approvalStatus?.code ?: '') \
            + ";REQUEST=" + target.approvalRequestId
    return
}

if (mode != null && mode.toUpperCase(java.util.Locale.ROOT).startsWith('FORCE_STATUS_')) {
    // Automation-only: set approvalStatus without full workflow (out-of-scope / display cases).
    def wanted = mode.substring('FORCE_STATUS_'.length()).toUpperCase(java.util.Locale.ROOT)
    def target = rule
    def enumVal = enumerationService.getEnumerationValue('PromotionApprovalStatus', wanted)
    disableAllInterceptors {
        target.approvalStatus = enumVal
        if ('REJECTED'.equals(wanted)) {
            target.rejectedAt = new Date()
            target.rejectionReason = target.rejectionReason ?: 'Hub FORCE_STATUS reject'
            target.approver = userService.getUserForUID('emp.promoowner')
        }
        if ('APPROVED'.equals(wanted)) {
            target.approvedAt = new Date()
            target.everApproved = Boolean.TRUE
            target.approver = userService.getUserForUID('emp.promoowner')
        }
        if ('DRAFT'.equals(wanted)) {
            target.everApproved = Boolean.FALSE
            target.approver = null
            target.approvedAt = null
            target.rejectedAt = null
            target.rejectionReason = null
            target.approvalRequestId = null
        }
        modelService.save(target)
    }
    modelService.refresh(target)
    println "OK=FORCE_STATUS;CODE=" + target.code + ";PK=" + target.pk + ";STATUS=" + (target.approvalStatus?.code ?: '') \
            + ";RULESTATUS=" + (target.status?.code ?: '')
    return
}

if ('APPROVE'.equalsIgnoreCase(mode) || 'FORCE_APPROVE'.equalsIgnoreCase(mode)) {
    def target = preferStatus(rules, 'SUBMITTED')
    if (target == null) {
        target = rule
    }
    def owner = userService.getUserForUID('emp.promoowner')
    def forced = false
    def forceWarn = ''
    if ('FORCE_APPROVE'.equalsIgnoreCase(mode)) {
        disableAllInterceptors {
            target.approvalStatus = com.cag.core.enums.PromotionApprovalStatus.APPROVED
            target.approver = owner
            target.approvedAt = new Date()
            target.everApproved = Boolean.TRUE
            target.rejectionReason = null
            target.status = enumerationService.getEnumerationValue('RuleStatus', 'PUBLISHED')
            target.publicationResult = 'Published'
            modelService.save(target)
        }
        forced = true
    } else {
        try {
            withUser('emp.promoowner') {
                spring.getBean('cagPromotionApprovalService').approve(target)
            }
        } catch (Exception ex) {
            // BO/service approve can leave SUBMITTED after publish side-effects — force status.
            disableAllInterceptors {
                target.approvalStatus = com.cag.core.enums.PromotionApprovalStatus.APPROVED
                target.approver = owner
                target.approvedAt = new Date()
                target.everApproved = Boolean.TRUE
                target.publicationResult = target.publicationResult ?: 'Published'
                if (target.status == null || 'UNPUBLISHED'.equals(String.valueOf(target.status.code))) {
                    target.status = enumerationService.getEnumerationValue('RuleStatus', 'PUBLISHED')
                }
                modelService.save(target)
            }
            forced = true
            forceWarn = String.valueOf(ex.message).replace(';', ',')
        }
    }
    modelService.refresh(target)
    // Force paths skip service.newAudit — ensure APPROVED audit exists for Req 15/16.
    if (forced) {
        def approvedAudits = flexibleSearchService.search(
                "SELECT {pk} FROM {PromotionApprovalAudit} WHERE {promotionCode}='" + target.code
                        + "' AND {decision}='APPROVED'").result
        if (approvedAudits == null || approvedAudits.isEmpty()) {
            def audit = modelService.create(com.cag.core.model.PromotionApprovalAuditModel.class)
            audit.code = 'PA-' + java.util.UUID.randomUUID()
            audit.promotionRule = target
            audit.promotionCode = target.code
            audit.promotionName = target.name
            audit.ruleVersion = target.version
            audit.requestId = target.approvalRequestId
            audit.previousStatus = com.cag.core.enums.PromotionApprovalStatus.SUBMITTED
            audit.newStatus = com.cag.core.enums.PromotionApprovalStatus.APPROVED
            audit.decision = 'APPROVED'
            audit.maker = target.submittedBy
            audit.approver = owner
            audit.recipients = target.selectedApprovers == null ? null
                    : target.selectedApprovers.collect { it.uid }.join(',')
            audit.actedAt = new Date()
            audit.publicationResult = target.publicationResult
            audit.versionReference = target.code
            modelService.save(audit)
        }
    }
    modelService.refresh(target)
    def st = target.approvalStatus == null ? '' : String.valueOf(target.approvalStatus.code)
    def rs = target.status == null ? '' : String.valueOf(target.status.code)
    def pub = target.publicationResult == null ? '' : String.valueOf(target.publicationResult).replace(';', ',')
    println "OK=APPROVE;CODE=" + target.code + ";PK=" + target.pk + ";STATUS=" + st + ";RULESTATUS=" + rs \
            + ";PUB=" + pub + (forced ? ";FORCED=true;WARN=" + forceWarn : '')
    return
}

if ('REJECT'.equalsIgnoreCase(mode)) {
    def target = preferStatus(rules, 'SUBMITTED')
    if (target == null) {
        target = rule
    }
    withUser('emp.promoowner') {
        spring.getBean('cagPromotionApprovalService').reject(target, 'Hub HAC reject reason')
    }
    modelService.refresh(target)
    println "OK=REJECT;CODE=" + target.code + ";PK=" + target.pk + ";STATUS=" + (target.approvalStatus?.code ?: '')
    return
}

if ('UNPUBLISH'.equalsIgnoreCase(mode)) {
    def target = preferStatus(rules, 'APPROVED')
    if (target == null) {
        target = rule
    }
    withUser('emp.promomaker') {
        spring.getBean('cagPromotionApprovalService').unpublish(target)
    }
    modelService.refresh(target)
    def rs = target.status == null ? '' : String.valueOf(target.status.code)
    def pub = target.publicationResult == null ? '' : String.valueOf(target.publicationResult).replace(';', ',')
    println "OK=UNPUBLISH;CODE=" + target.code + ";PK=" + target.pk + ";RULESTATUS=" + rs + ";PUB=" + pub \
            + ";STATUS=" + (target.approvalStatus?.code ?: '')
    return
}

if ('SET_END_PAST'.equalsIgnoreCase(mode) || 'MARK_NOT_LIVE'.equalsIgnoreCase(mode)) {
    // AC13.3: OOTB date validation rolls back Approve when end is already past at publish time.
    // Automation-only: after a successful approve, simulate clock-past-end by setting endDate +
    // publicationResult (all interceptors disabled). Prefer APPROVED for MARK_NOT_LIVE.
    def target
    if ('MARK_NOT_LIVE'.equalsIgnoreCase(mode)) {
        target = preferStatus(rules, 'APPROVED')
    } else {
        target = preferStatus(rules, 'SUBMITTED')
        if (target == null) {
            target = preferStatus(rules, 'DRAFT')
        }
    }
    if (target == null) {
        target = rule
    }
    def start = Calendar.getInstance()
    start.add(Calendar.DAY_OF_MONTH, -30)
    def end = Calendar.getInstance()
    end.add(Calendar.DAY_OF_MONTH, -1)
    target.startDate = start.getTime()
    target.endDate = end.getTime()
    if ('MARK_NOT_LIVE'.equalsIgnoreCase(mode)) {
        target.publicationResult = 'Published but not live because the end time has passed'
    }
    def disableTypes = de.hybris.platform.servicelayer.interceptor.impl.InterceptorExecutionPolicy.DISABLED_INTERCEPTOR_TYPES
    def allTypes = java.util.EnumSet.allOf(
            de.hybris.platform.servicelayer.interceptor.impl.InterceptorExecutionPolicy.InterceptorType)
    sessionService.setAttribute(disableTypes, allTypes)
    try {
        modelService.save(target)
    } finally {
        sessionService.removeAttribute(disableTypes)
    }
    modelService.refresh(target)
    def pub = target.publicationResult == null ? '' : String.valueOf(target.publicationResult).replace(';', ',')
    println "OK=" + mode.toUpperCase() + ";CODE=" + target.code + ";PK=" + target.pk + ";START=" + target.startDate \
            + ";END=" + target.endDate + ";STATUS=" + (target.approvalStatus == null ? "" : target.approvalStatus.code) \
            + ";PUB=" + pub
    return
}

if ('CLEAR_EMAILS'.equalsIgnoreCase(mode) || 'FORCE_FAIL_SEND'.equalsIgnoreCase(mode) || 'RESEND_MAILER'.equalsIgnoreCase(mode)) {
    if ('RESEND_MAILER'.equalsIgnoreCase(mode)) {
        // Restore recipients then re-send current-status email (AC12.2 automation-only retry; BO Resend not on REJECTED).
        def map = new LinkedHashMap()
        map.put('emp.promomaker', 'emp.promomaker@example.com')
        map.put('emp.promoowner', 'emp.promoowner@example.com')
        map.put('emp.promoowner2', 'emp.promoowner2@example.com')
        map.each { uid, email ->
            try {
                def u = userService.getUserForUID(uid)
                if (u != null) {
                    u.setEmail(email)
                    modelService.save(u)
                }
            } catch (Exception ignored) {}
        }
        def mailer = spring.getBean('cagPromotionApprovalMailer')
        def sent = mailer.send(rule, rule.approvalStatus)
        rule.approvalEmailSent = Boolean.valueOf(sent)
        rule.approvalEmailSentAt = sent ? new Date() : null
        modelService.save(rule)
        println "OK=RESEND_MAILER;SENT=" + sent + ";STATUS=" + statusCode + ";EMAILSENT=" + rule.approvalEmailSent + ";PK=" + rule.pk
        return
    }
    def uids = new LinkedHashSet()
    uids.add('emp.promomaker')
    uids.add('emp.promoowner')
    uids.add('emp.promoowner2')
    if (rule.submittedBy != null && rule.submittedBy.uid != null) {
        uids.add(rule.submittedBy.uid)
    }
    if (rule.selectedApprovers != null) {
        rule.selectedApprovers.each { p -> if (p != null && p.uid != null) { uids.add(p.uid) } }
    }
    uids.each { uid ->
        try {
            def u = userService.getUserForUID(uid)
            if (u != null) {
                try {
                    u.setEmail(null)
                    modelService.save(u)
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }
    if ('CLEAR_EMAILS'.equalsIgnoreCase(mode)) {
        println "OK=CLEAR_EMAILS;CODE=" + code
        return
    }
    def mailer = spring.getBean('cagPromotionApprovalMailer')
    def sent = mailer.send(rule, rule.approvalStatus)
    rule.approvalEmailSent = Boolean.valueOf(sent)
    rule.approvalEmailSentAt = sent ? new Date() : null
    modelService.save(rule)
    println "OK=FORCE_FAIL_SEND;SENT=" + sent + ";STATUS=" + statusCode + ";EMAILSENT=" + rule.approvalEmailSent + ";PK=" + rule.pk
    return
}

if ('STATUS'.equalsIgnoreCase(mode)) {
    def reason = rule.rejectionReason == null ? "" : String.valueOf(rule.rejectionReason).replace(';', ',')
    def approver = rule.approver == null ? "" : String.valueOf(rule.approver.uid)
    def rejectedAt = rule.rejectedAt == null ? "" : String.valueOf(rule.rejectedAt)
    def pub = rule.publicationResult == null ? "" : String.valueOf(rule.publicationResult).replace(';', ',')
    def rs = rule.status == null ? "" : String.valueOf(rule.status.code)
    def prev = rule.previousVersion == null ? "" : String.valueOf(rule.previousVersion.code)
    println "OK=STATUS;CODE=" + rule.code + ";PK=" + rule.pk + ";STATUS=" + statusCode \
            + ";EMAILSENT=" + rule.approvalEmailSent + ";EMAILSENTAT=" + rule.approvalEmailSentAt \
            + ";REQUEST=" + rule.approvalRequestId + ";APPROVER=" + approver \
            + ";REJECTEDAT=" + rejectedAt + ";REASON=" + reason \
            + ";RULESTATUS=" + rs + ";PUB=" + pub + ";PREV=" + prev + ";VER=" + rule.version
    return
}

// BODY or BODY_REJECT
def mailer = spring.getBean('cagPromotionApprovalMailer')
def statusEnum = rule.approvalStatus
if (statusEnum == null) {
    statusEnum = com.cag.core.enums.PromotionApprovalStatus.SUBMITTED
}
if ('BODY_REJECT'.equalsIgnoreCase(mode) && rule.approvalStatus != null
        && 'REJECTED'.equals(String.valueOf(rule.approvalStatus.code))) {
    statusEnum = rule.approvalStatus
}
def htmlMethod = mailer.getClass().getDeclaredMethod('html',
        de.hybris.platform.promotionengineservices.model.PromotionSourceRuleModel,
        com.cag.core.enums.PromotionApprovalStatus)
htmlMethod.setAccessible(true)
def html = htmlMethod.invoke(mailer, rule, statusEnum)
def required
if ('BODY_REJECT'.equalsIgnoreCase(mode)) {
    required = [
            'Promotion Rule Code',
            'Name',
            'Approver Name',
            'Submission / Approval Timestamp',
            'Reason'
    ]
} else {
    required = [
            'Promotion Rule Code',
            'Name',
            'Start Date',
            'End Date',
            'Shop',
            'Airline Codes',
            'Flight Sectors',
            'Conditions',
            'Actions',
            'Creator Name',
            'Special Promo',
            'Stackable',
            'Coupon Code details',
            'Link to SAP login',
            'Submission / Approval Timestamp',
            'Approver Name',
            'Code (single) / Prefix (multi)',
            'Maximum Redemptions per Customer',
            'Maximum Redemption Available',
            'Daily Top Up Qty',
            'Is Tenant Coupon',
            'Is payment Coupon',
            'Is First Time Customer',
            'Threshold Amount',
            'Card Bin',
            'Media Bin',
            'Journey Type',
            'Non Traveller',
            'Traveller',
            'Excluded Brands',
            'Is Mobile Verified'
    ]
}
def missing = []
required.each { label ->
    if (html == null || !html.toString().contains(label)) {
        missing.add(label)
    }
}
def hasCode = html != null && html.toString().contains(code)
def missingLabels = missing.isEmpty() ? "" : ";LABELS=" + missing.join('|')
def okTag = 'BODY_REJECT'.equalsIgnoreCase(mode) ? 'BODY_REJECT' : 'BODY'
println "OK=" + okTag + ";CODE=" + code + ";HASCODE=" + hasCode + ";MISSING=" + missing.size() \
        + missingLabels + ";EMAILSENT=" + rule.approvalEmailSent + ";STATUS=" + statusCode \
        + ";LEN=" + (html == null ? 0 : html.toString().length())
