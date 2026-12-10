def ts = new java.text.SimpleDateFormat('yyyyMMddHHmmss').format(new Date())
def couponCode = "HUBCOUPON${ts}"
def noCouponCode = "HUBNOCOUP${ts}"
def unpublished = enumerationService.getEnumerationValue('RuleStatus', 'UNPUBLISHED')

def first = { String query ->
    def rows = flexibleSearchService.search(query).result
    return (rows == null || rows.isEmpty()) ? null : rows[0]
}

def couponSrc = first("SELECT {pk} FROM {PromotionSourceRule} WHERE {conditions} LIKE '%y_qualifying_coupons%'")
def plainSrc = first("SELECT {pk} FROM {PromotionSourceRule} WHERE {conditions} NOT LIKE '%y_qualifying_coupons%' AND {conditions} IS NOT NULL")
if (couponSrc == null || plainSrc == null) {
    println "ERROR=Need existing coupon and non-coupon PromotionSourceRule templates to clone"
    println "COUPON_SRC=${couponSrc}"
    println "PLAIN_SRC=${plainSrc}"
    return
}

def copyLocalized = { dest, src, String field ->
    try {
        def en = src.getProperty(field, Locale.ENGLISH)
        if (en) {
            dest.setProperty(field, Locale.ENGLISH, en)
        }
    } catch (Exception ignored) {
        // fall through
    }
    try {
        dest.setProperty(field, src.getProperty(field))
    } catch (Exception ignored) {
        // optional
    }
}

def cloneRule = { src, String code ->
    def rule = modelService.create('PromotionSourceRule')
    rule.code = code
    try {
        rule.setName(code, Locale.ENGLISH)
        rule.setDescription(code, Locale.ENGLISH)
    } catch (MissingMethodException ignored) {
        rule.name = code
        rule.description = code
    }
    rule.conditions = src.conditions
    rule.actions = src.actions
    rule.website = src.website
    rule.status = unpublished
    try {
        rule.approvalStatus = com.cag.core.enums.PromotionApprovalStatus.DRAFT
        rule.everApproved = Boolean.FALSE
    } catch (Exception ignored) {
        // optional on older types
    }
    try {
        def cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        rule.startDate = cal.getTime()
        cal.add(java.util.Calendar.DAY_OF_YEAR, 30)
        rule.endDate = cal.getTime()
    } catch (Exception ignored) {
        // optional
    }
    try {
        rule.priority = src.priority
    } catch (Exception ignored) {
        rule.priority = 1000
    }
    try {
        rule.maxAllowedRuns = (src.maxAllowedRuns != null ? src.maxAllowedRuns : 1)
    } catch (Exception ignored) {
        // optional
    }
    try {
        rule.ruleGroup = src.ruleGroup
    } catch (Exception ignored) {
        // optional
    }
    modelService.save(rule)
    return rule
}

def coupon = cloneRule(couponSrc, couponCode)
def plain = cloneRule(plainSrc, noCouponCode)
println "COUPON=${coupon.code};PK=${coupon.pk}"
println "NOCOUPON=${plain.code};PK=${plain.pk}"
