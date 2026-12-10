def code = '__CODE__'
def mode = '__MODE__' // LEGACY_SEED | LEGACY_ASSERT | LEGACY_FORK | DRAFT_GATE | CONFIG | CONFIG_REMOVE | UAT_BYPASS

def svc = spring.getBean('cagPromotionApprovalService')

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

def findRule = { String c ->
    def rows = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='" + c + "'").result
    return (rows == null || rows.isEmpty()) ? null : rows[0]
}

def auditCount = { String promoCode, String decision ->
    def q = "SELECT {pk} FROM {PromotionApprovalAudit} WHERE {decision}='" + decision + "'"
    if (promoCode) {
        q += " AND {promotionCode}='" + promoCode + "'"
    }
    def rows = flexibleSearchService.search(q).result
    return rows == null ? 0 : rows.size()
}

if ('LEGACY_SEED'.equalsIgnoreCase(mode)) {
    // Simulate pre-CR live promo: PUBLISHED with null approvalStatus (legacy).
    def src = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {conditions} LIKE '%y_qualifying_coupons%'").result
    if (src == null || src.isEmpty()) {
        println "ERROR=No coupon template to clone for legacy"
        return
    }
    def template = src[0]
    def legacyCode = code ?: ('HUBLEGACY' + new java.text.SimpleDateFormat('yyyyMMddHHmmss').format(new Date()))
    def rule = modelService.create('PromotionSourceRule')
    rule.code = legacyCode
    try {
        rule.setName(legacyCode, java.util.Locale.ENGLISH)
    } catch (Exception ignored) {
        rule.name = legacyCode
    }
    rule.conditions = template.conditions
    rule.actions = template.actions
    rule.website = template.website
    rule.priority = template.priority == null ? 1000 : template.priority
    def cal = java.util.Calendar.getInstance()
    cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
    rule.startDate = cal.getTime()
    cal.add(java.util.Calendar.DAY_OF_YEAR, 60)
    rule.endDate = cal.getTime()
    disableAllInterceptors {
        rule.status = enumerationService.getEnumerationValue('RuleStatus', 'PUBLISHED')
        rule.approvalStatus = null
        rule.everApproved = Boolean.FALSE
        modelService.save(rule)
    }
    modelService.refresh(rule)
    println "OK=LEGACY_SEED;CODE=" + rule.code + ";PK=" + rule.pk \
            + ";RULESTATUS=" + (rule.status?.code ?: '') \
            + ";STATUS=" + (rule.approvalStatus?.code ?: '') \
            + ";EVER=" + rule.everApproved
    return
}

if ('LEGACY_ASSERT'.equalsIgnoreCase(mode)) {
    def rule = findRule(code)
    if (rule == null) {
        println "ERROR=No rule " + code
        return
    }
    modelService.refresh(rule)
    def live = rule.status != null && 'PUBLISHED'.equals(String.valueOf(rule.status.code))
    def legacy = rule.approvalStatus == null || 'APPROVED'.equals(String.valueOf(rule.approvalStatus.code))
    println "OK=LEGACY_ASSERT;CODE=" + code + ";LIVE=" + live + ";LEGACY_OR_APPROVED=" + legacy \
            + ";RULESTATUS=" + (rule.status?.code ?: '') \
            + ";STATUS=" + (rule.approvalStatus?.code ?: '')
    return
}

if ('LEGACY_FORK'.equalsIgnoreCase(mode)) {
    def rule = findRule(code)
    if (rule == null) {
        println "ERROR=No rule " + code
        return
    }
    def oldPk = rule.pk
    def oldPri = rule.priority == null ? 0 : rule.priority.intValue()
    // Edit published/legacy live as maker — interceptor forks new draft version.
    withUser('emp.promomaker') {
        rule.priority = Integer.valueOf(oldPri + 1)
        modelService.save(rule)
    }
    modelService.refresh(rule)
    def children = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionSourceRule} WHERE {previousVersion}=" + oldPk
                    + " ORDER BY {modifiedtime} DESC").result
    def forkCode = ''
    def forkStatus = ''
    def forkRuleStatus = ''
    if (children != null && !children.isEmpty()) {
        def child = children[0]
        forkCode = child.code
        forkStatus = child.approvalStatus?.code ?: ''
        forkRuleStatus = child.status?.code ?: ''
    }
    def liveStill = rule.status != null && 'PUBLISHED'.equals(String.valueOf(rule.status.code))
    def exemption = auditCount(code, 'LEGACY_EXEMPTION')
    def newVersion = auditCount(forkCode ?: code, 'NEW_VERSION')
    if (forkCode && newVersion == 0) {
        // NEW_VERSION is logged on draft code
        newVersion = auditCount(forkCode, 'NEW_VERSION')
    }
    println "OK=LEGACY_FORK;CODE=" + code + ";LIVE_STILL=" + liveStill \
            + ";FORKCODE=" + forkCode + ";FORK_STATUS=" + forkStatus \
            + ";FORK_RULESTATUS=" + forkRuleStatus \
            + ";LEGACY_EXEMPTION=" + exemption \
            + ";NEW_VERSION=" + newVersion \
            + ";LIVE_STATUS=" + (rule.approvalStatus?.code ?: '')
    return
}

if ('DRAFT_GATE'.equalsIgnoreCase(mode)) {
    def rule = findRule(code)
    if (rule == null) {
        println "ERROR=No rule " + code
        return
    }
    // Ensure draft unpublished for gate checks.
    disableAllInterceptors {
        if (rule.approvalStatus == null || !'DRAFT'.equals(String.valueOf(rule.approvalStatus.code))) {
            // keep as-is if submitted — prefer draft fork
        }
        modelService.save(rule)
    }
    modelService.refresh(rule)
    def canSubmit = false
    def canPublish = false
    def requires = false
    withUser('emp.promomaker') {
        canSubmit = svc.canSubmit(rule)
        canPublish = svc.canDirectPublish(rule)
        requires = svc.requiresApproval(rule)
    }
    // AC18.3: in-scope drafts cannot bypass — Submit allowed, direct Publish denied for Maker.
    def noBypass = requires && canSubmit && !canPublish
    println "OK=DRAFT_GATE;CODE=" + code + ";REQUIRES=" + requires \
            + ";CAN_SUBMIT=" + canSubmit + ";CAN_DIRECT_PUBLISH=" + canPublish \
            + ";NO_BYPASS=" + noBypass \
            + ";STATUS=" + (rule.approvalStatus?.code ?: '') \
            + ";RULESTATUS=" + (rule.status?.code ?: '')
    return
}

if ('CONFIG'.equalsIgnoreCase(mode)) {
    def configs = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionApprovalConfig} WHERE {code}='MARKETING'").result
    if (configs == null || configs.isEmpty()) {
        configs = flexibleSearchService.search("SELECT {pk} FROM {PromotionApprovalConfig}").result
    }
    if (configs == null || configs.isEmpty()) {
        println "ERROR=No PromotionApprovalConfig"
        return
    }
    def config = configs[0]
    def before = auditCount(null, 'CONFIG_CHANGE')
    def makerBlocked = false
    def makerMsg = ''
    try {
        withUser('emp.promomaker') {
            def set = new LinkedHashSet(config.eligibleApprovers ?: [])
            // no-op mutation still triggers prepare interceptor when dirty — force dirty
            def owner2 = userService.getUserForUID('emp.promoowner2')
            if (owner2 != null && set.contains(owner2)) {
                set.remove(owner2)
                set.add(owner2)
            } else if (owner2 != null) {
                set.add(owner2)
            }
            config.eligibleApprovers = set
            modelService.save(config)
        }
    } catch (Exception ex) {
        makerBlocked = true
        makerMsg = String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
    modelService.refresh(config)

    def ownerBlocked = false
    try {
        withUser('emp.promoowner') {
            def set = new LinkedHashSet(config.eligibleApprovers ?: [])
            def owner2 = userService.getUserForUID('emp.promoowner2')
            if (owner2 != null) {
                if (set.contains(owner2)) {
                    set.remove(owner2)
                    set.add(owner2)
                } else {
                    set.add(owner2)
                }
            }
            config.eligibleApprovers = set
            modelService.save(config)
        }
    } catch (Exception ex) {
        ownerBlocked = true
    }
    modelService.refresh(config)

    def adminOk = false
    def adminMsg = ''
    try {
        withUser('admin') {
            def set = new LinkedHashSet(config.eligibleApprovers ?: [])
            def owner2 = userService.getUserForUID('emp.promoowner2')
            if (owner2 != null) {
                if (!set.contains(owner2)) {
                    set.add(owner2)
                } else {
                    // touch by remove+add to force dirty
                    set.remove(owner2)
                    set.add(owner2)
                }
            }
            config.eligibleApprovers = set
            modelService.save(config)
        }
        adminOk = true
    } catch (Exception ex) {
        adminMsg = String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
    def after = auditCount(null, 'CONFIG_CHANGE')
    println "OK=CONFIG;MAKER_BLOCKED=" + makerBlocked + ";OWNER_BLOCKED=" + ownerBlocked \
            + ";ADMIN_OK=" + adminOk + ";CONFIG_BEFORE=" + before + ";CONFIG_AFTER=" + after \
            + ";LOGGED=" + (after > before) \
            + ";MAKER_MSG=" + makerMsg + ";ADMIN_MSG=" + adminMsg
    return
}

if ('CONFIG_REMOVE'.equalsIgnoreCase(mode)) {
    // Historical APPROVED audits for this promo must survive removing an eligible approver.
    def approved = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionApprovalAudit} WHERE {promotionCode}='" + code
                    + "' AND {decision}='APPROVED' ORDER BY {creationtime} DESC").result
    if (approved == null || approved.isEmpty()) {
        println "ERROR=No APPROVED audit for " + code
        return
    }
    def hist = approved[0]
    def histApprover = hist.approver?.uid ?: ''
    def histPk = String.valueOf(hist.pk)
    def histDecision = hist.decision ?: ''

    def configs = flexibleSearchService.search(
            "SELECT {pk} FROM {PromotionApprovalConfig} WHERE {code}='MARKETING'").result
    if (configs == null || configs.isEmpty()) {
        configs = flexibleSearchService.search("SELECT {pk} FROM {PromotionApprovalConfig}").result
    }
    def config = configs[0]
    def snapshot = new LinkedHashSet(config.eligibleApprovers ?: [])
    def removedUid = ''
    try {
        withUser('admin') {
            def set = new LinkedHashSet(snapshot)
            def victim = null
            // Prefer removing a secondary owner; keep at least one eligible.
            def owner2 = userService.getUserForUID('emp.promoowner2')
            if (owner2 != null && set.contains(owner2) && set.size() > 1) {
                victim = owner2
            } else {
                def owner = userService.getUserForUID('emp.promoowner')
                if (owner != null && set.contains(owner) && set.size() > 1) {
                    victim = owner
                }
            }
            if (victim != null) {
                removedUid = victim.uid
                set.remove(victim)
                config.eligibleApprovers = set
                modelService.save(config)
            }
        }
    } finally {
        // Restore eligibility so later suites keep working.
        withUser('admin') {
            config.eligibleApprovers = snapshot
            modelService.save(config)
        }
    }
    modelService.refresh(hist)
    def stillThere = hist.pk != null && histDecision.equals(hist.decision) \
            && histApprover.equals(hist.approver?.uid ?: '')
    println "OK=CONFIG_REMOVE;CODE=" + code + ";HIST_PK=" + histPk \
            + ";HIST_APPROVER=" + histApprover + ";REMOVED=" + removedUid \
            + ";HISTORY_INTACT=" + stillThere + ";DECISION=" + hist.decision
    return
}

if ('UAT_BYPASS'.equalsIgnoreCase(mode)) {
    def cfg = spring.getBean('configurationService').getConfiguration()
    def prop = 'cag.promotion.approval.uat.bypass'
    def prev = cfg.getString(prop, 'false')
    def rule = findRule(code)
    if (rule == null) {
        println "ERROR=No rule " + code
        return
    }
    // Draft unpublished for direct-publish check.
    disableAllInterceptors {
        rule.approvalStatus = com.cag.core.enums.PromotionApprovalStatus.DRAFT
        rule.status = enumerationService.getEnumerationValue('RuleStatus', 'UNPUBLISHED')
        rule.everApproved = Boolean.FALSE
        modelService.save(rule)
    }
    modelService.refresh(rule)

    def bypassUserExists = false
    try {
        bypassUserExists = userService.getUserForUID('emp.promobypass') != null
    } catch (Exception ignored) {}

    def groupExists = false
    try {
        groupExists = userService.getUserGroupForUID('cagpromotionuatbypassgroup') != null
    } catch (Exception ignored) {}

    def canPublishOff = false
    def canSubmitOff = false
    if (bypassUserExists) {
        withUser('emp.promobypass') {
            canPublishOff = svc.canDirectPublish(rule)
            canSubmitOff = svc.canSubmit(rule)
        }
    }

    def canPublishOn = false
    def canSubmitOn = false
    def isBypassOn = false
    try {
        cfg.setProperty(prop, 'true')
        if (bypassUserExists) {
            withUser('emp.promobypass') {
                isBypassOn = svc.isUatBypass()
                canPublishOn = svc.canDirectPublish(rule)
                canSubmitOn = svc.canSubmit(rule)
            }
        }
    } finally {
        cfg.setProperty(prop, prev)
    }

    // Prod posture: property defaults/documents false for local/PROD; bypass group is UAT-only role.
    def prodSafeDefault = 'false'.equalsIgnoreCase(String.valueOf(prev)) || !Boolean.parseBoolean(prev)

    println "OK=UAT_BYPASS;CODE=" + code \
            + ";USER_EXISTS=" + bypassUserExists \
            + ";GROUP_EXISTS=" + groupExists \
            + ";PREV_PROP=" + prev \
            + ";PROD_SAFE_DEFAULT=" + prodSafeDefault \
            + ";OFF_PUBLISH=" + canPublishOff + ";OFF_SUBMIT=" + canSubmitOff \
            + ";ON_BYPASS=" + isBypassOn \
            + ";ON_PUBLISH=" + canPublishOn + ";ON_SUBMIT=" + canSubmitOn \
            + ";BYPASS_WORKS=" + (isBypassOn && canPublishOn && !canSubmitOn)
    return
}

println "ERROR=Unknown mode " + mode
