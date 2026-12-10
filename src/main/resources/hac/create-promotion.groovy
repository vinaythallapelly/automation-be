/**
 * Hub Create Promotion — HAC modes:
 * META | LIST_COUPONS | CREATE_COUPON | CREATE_PROMO
 * CREATE_PROMO paths (first match wins):
 *   1. templateCode            → Group A label (existing PromotionSourceRuleTemplate + params)
 *   2. builderActions          → rule builder (BO-style conditions/actions with parameters)
 *   3. conditionIds/actionIds  → manual (legacy)
 * Payload JSON is injected as __PAYLOAD__ (single-line escaped).
 */
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

def payloadRaw = '''__PAYLOAD__'''
def payload = new JsonSlurper().parseText(payloadRaw)
def mode = (payload.mode ?: 'META').toString().toUpperCase()
def currency = (payload.currency ?: 'SGD').toString()

def df = new SimpleDateFormat('yyyy-MM-dd')
def parseDate = { v ->
    if (v == null || String.valueOf(v).trim().isEmpty()) return null
    try { return df.parse(String.valueOf(v).trim()) } catch (Exception e) { return null }
}
def first = { String q ->
    def rows = flexibleSearchService.search(q).result
    return (rows == null || rows.isEmpty()) ? null : rows[0]
}
def uuid = { UUID.randomUUID().toString() }
def safeLit = { Object s -> (s ?: '').toString().replace("'", '') }

def sanitizeLabel = { String s ->
    def t = (s ?: '').toString().replaceAll(/[^A-Za-z0-9_]+/, '_').replaceAll(/_+/, '_').replaceAll(/^_|_$/, '')
    return t ?: 'TEMPLATE'
}

def hubCodeFor = { String labelName ->
    def cal = Calendar.getInstance()
    def ampm = cal.get(Calendar.AM_PM) == Calendar.AM ? 'AM' : 'PM'
    int hour = cal.get(Calendar.HOUR)
    if (hour == 0) hour = 12
    def stamp = String.format('%04d_%02d_%02d_%02d_%02d_%s',
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            hour,
            cal.get(Calendar.MINUTE),
            ampm)
    return 'HUB_' + stamp + '_' + sanitizeLabel(labelName)
}

def refreshUuids
refreshUuids = { Object node ->
    if (node instanceof Map) {
        node.each { k, v ->
            if ('uuid'.equals(String.valueOf(k)) && v != null) {
                node[k] = uuid()
            } else {
                refreshUuids(v)
            }
        }
    } else if (node instanceof List) {
        node.each { refreshUuids(it) }
    }
    return node
}

def cloneJson = { Object src ->
    def copy = new JsonSlurper().parseText(JsonOutput.toJson(src))
    return refreshUuids(copy)
}

def setParamValue = { Object frag, String paramKey, Object value ->
    if (frag?.parameters == null) frag.parameters = [:]
    def p = frag.parameters[paramKey]
    if (p == null) {
        frag.parameters[paramKey] = [uuid: uuid(), value: value]
    } else if (p instanceof Map) {
        p.value = value
        if (!p.uuid) p.uuid = uuid()
    } else {
        frag.parameters[paramKey] = [uuid: uuid(), value: value]
    }
}

def walkFragments
walkFragments = { List frags, Closure visitor ->
    if (!(frags instanceof List)) return
    frags.each { f ->
        visitor(f)
        if (f?.children instanceof List) walkFragments(f.children, visitor)
    }
}

def splitCsv = { Object v ->
    if (v == null) return []
    if (v instanceof List) return v.collect { it?.toString()?.trim() }.findAll { it }
    return String.valueOf(v).split(/[,;\s]+/).collect { it.trim() }.findAll { it }
}

def resolveOfferId = { String raw ->
    def id = (raw ?: '').toString().trim()
    if (!id) return null
    def safe = safeLit(id)
    def o = first("SELECT {pk} FROM {Offer} WHERE {id}='${safe}'")
    if (o != null) return o.id?.toString() ?: safe
    return safe
}

def resolveProductCode = { String raw ->
    def id = (raw ?: '').toString().trim()
    if (!id) return null
    if (id.contains('::')) return id
    def safe = safeLit(id)
    def p = first("SELECT {pk} FROM {Product} WHERE {code}='${safe}'")
    if (p != null) {
        try {
            def cat = p.catalogVersion?.catalog?.id
            if (cat) return p.code + '::' + cat
        } catch (Exception ignored) {}
        return p.code?.toString() ?: safe
    }
    return safe + '::cagProductCatalog'
}

def resolveCategoryCode = { String raw ->
    def id = (raw ?: '').toString().trim()
    if (!id) return null
    if (id.contains('::')) return id
    return id + '::cagProductCatalog'
}

def resolveShopCode = { String raw ->
    def id = (raw ?: '').toString().trim()
    if (!id) return null
    def safe = safeLit(id)
    def s = first("SELECT {pk} FROM {Shop} WHERE {id}='${safe}'")
    return s != null ? s.id?.toString() : safe
}

def normalizeItem = { String itemType, String raw ->
    def v = (raw ?: '').toString().trim()
    if (!v) return null
    switch (itemType) {
        case 'Product': return resolveProductCode(v)
        case 'Category': return resolveCategoryCode(v)
        case 'Offer': return resolveOfferId(v)
        case 'Shop': return resolveShopCode(v)
        default: return v
    }
}

/** Converts a UI string to the hybris rule JSON value for a parameter type. */
def convertValue = { String type, Object raw ->
    if (raw == null) return null
    String s = raw.toString().trim()
    if (!s) return null
    if (type.startsWith('List(ItemType(')) {
        String itemType = (type =~ /List\(ItemType\((\w+)\)\)/)[0][1]
        return splitCsv(s).collect { normalizeItem(itemType, it) }.findAll { it }
    }
    if (type.startsWith('ItemType(')) {
        String itemType = (type =~ /ItemType\((\w+)\)/)[0][1]
        return normalizeItem(itemType, s)
    }
    if (type.startsWith('Map(ItemType(Currency)')) {
        return [(currency): new BigDecimal(s)]
    }
    if (type.startsWith('Map(java.lang.String,java.lang.Integer)')) {
        def m = [:]
        s.split(/[,;]+/).each { pair ->
            def kv = pair.split('=')
            if (kv.length == 2 && kv[0].trim()) m[kv[0].trim()] = Integer.valueOf(kv[1].trim())
        }
        return m
    }
    if (type == 'java.lang.Integer') return Integer.valueOf(s)
    if (type == 'java.math.BigDecimal') return new BigDecimal(s)
    if (type == 'java.lang.Boolean') return Boolean.valueOf(s)
    if (type.startsWith('Enum(')) return s.replace('"', '')
    return s
}

def defParamCache = [:]
def defParams = { String defId, boolean isAction ->
    def q = isAction
        ? "SELECT {p.pk} FROM {RuleActionDefinitionParameter AS p JOIN RuleActionDefinition AS d ON {p.definition}={d.pk}} WHERE {d.id}='${safeLit(defId)}'"
        : "SELECT {p.pk} FROM {RuleConditionDefinitionParameter AS p JOIN RuleConditionDefinition AS d ON {p.definition}={d.pk}} WHERE {d.id}='${safeLit(defId)}'"
    def rows = flexibleSearchService.search(q).result ?: []
    def out = [:]
    rows.each { p ->
        def pid = p.id?.toString()
        if (!pid) return
        def pname = ''
        try { pname = p.getName(Locale.ENGLISH) ?: '' } catch (Exception e) { pname = String.valueOf(p.name ?: '') }
        out[pid] = [
                id: pid,
                name: pname,
                type: (p.type ?: '').toString(),
                required: Boolean.TRUE.equals(p.required),
                defaultValue: (p.value == null ? '' : p.value.toString())
        ]
    }
    return out
}
def paramsFor = { String defId, boolean isAction ->
    String key = (isAction ? 'A:' : 'C:') + defId
    if (!defParamCache.containsKey(key)) defParamCache[key] = defParams(defId, isAction)
    return defParamCache[key]
}
def paramList = { Map defs ->
    return defs.values().collect { [id: it.id, name: it.name, type: it.type, required: it.required, defaultValue: it.defaultValue] }
}

/** Builder node (UI) → hybris rule fragment. Uses definition metadata for parameter types. */
def buildNode
buildNode = { Map node, boolean isAction ->
    def defId = node?.definitionId?.toString()
    if (!defId) return null
    def defs = paramsFor(defId, isAction)
    def given = (node.params instanceof Map) ? node.params : [:]
    def outParams = [:]
    defs.each { pid, pd ->
        def raw = given[pid]
        if (raw == null || raw.toString().trim().isEmpty()) raw = pd.defaultValue
        if (raw == null || raw.toString().trim().isEmpty()) {
            if (pd.required) throw new IllegalArgumentException("${defId}.${pid} is required")
            return
        }
        def val = convertValue(pd.type ?: 'java.lang.String', raw)
        if (val != null) outParams[pid] = [uuid: uuid(), type: (pd.type ?: 'java.lang.String'), value: val]
    }
    if (isAction) {
        return [definitionId: defId, parameters: outParams]
    }
    def children = []
    if (node.children instanceof List) {
        node.children.each { c ->
            def built = buildNode(c as Map, false)
            if (built != null) children << built
        }
    }
    return [definitionId: defId, parameters: outParams, children: children]
}

def ensureCouponCondition = { List conds, String cid ->
    boolean has = false
    walkFragments(conds) { frag ->
        if ('y_qualifying_coupons'.equals(frag?.definitionId?.toString())) {
            setParamValue(frag, 'coupons', [cid])
            has = true
        }
    }
    if (!has) {
        conds << [
                definitionId: 'y_qualifying_coupons',
                parameters: [coupons: [uuid: uuid(), type: 'List(ItemType(AbstractCoupon))', value: [cid]]],
                children: []
        ]
    }
}

/**
 * Group A label from structure (ISCCR-23521 priority 1):
 * container condition + 100% partner percentage discount → "Buy X Get Y".
 */
def classifyLabel = { String condJson, String actJson ->
    try {
        def conds = condJson ? new JsonSlurper().parseText(condJson) : []
        def acts = actJson ? new JsonSlurper().parseText(actJson) : []
        def hasContainer
        hasContainer = { List ns ->
            ns.any { n -> n?.definitionId == 'y_container' || ((n?.children instanceof List) && hasContainer(n.children)) }
        }
        boolean partnerPct100 = acts.any { a ->
            a?.definitionId == 'y_partner_order_entry_percentage_discount'
                    && ['100', '100.0'].contains(String.valueOf(a?.parameters?.value?.value))
        }
        return (partnerPct100 && hasContainer(conds)) ? 'Buy X Get Y' : ''
    } catch (Exception ignored) {
        return ''
    }
}

def groupACodes = (payload.groupACodes ?: []) as List

def knownTemplateMeta = [
        [code: 'GWP_wMinSpend_Template', name: 'GWP w Min Spend',
         needs: [needsOffers: false, needsGiftOffer: true, needsProducts: false, needsCategories: false, needsShop: true, needsMoney: true, needsPercent: false, needsQuantity: false]],
        [code: 'GWP_wPurchaseofQualifyingProd_Template', name: 'GWP w Purchase of Qualifying Products',
         needs: [needsOffers: true, needsGiftOffer: true, needsProducts: false, needsCategories: false, needsShop: false, needsMoney: false, needsPercent: false, needsQuantity: true]],
        [code: 'FixedDiscount_wMinSpend_Template', name: 'Fixed Discount w Min Spend',
         needs: [needsOffers: false, needsGiftOffer: false, needsProducts: false, needsCategories: false, needsShop: true, needsMoney: true, needsPercent: false, needsQuantity: false]],
        [code: 'PercentageDiscount_wMinSpend_Template', name: 'Percentage Discount w Min Spend',
         needs: [needsOffers: false, needsGiftOffer: false, needsProducts: false, needsCategories: false, needsShop: true, needsMoney: true, needsPercent: true, needsQuantity: false]],
        [code: 'GWP_wPurchaseofQualifyingCategory_Template', name: 'GWP w Purchase of Qualifying Category of Product',
         needs: [needsOffers: false, needsGiftOffer: true, needsProducts: false, needsCategories: true, needsShop: false, needsMoney: false, needsPercent: false, needsQuantity: true]],
        [code: 'LimitPurchaseQuantity_Template', name: 'Limit Purchase Quantity',
         needs: [needsOffers: false, needsGiftOffer: false, needsProducts: true, needsCategories: false, needsShop: false, needsMoney: false, needsPercent: false, needsQuantity: true]]
]

def detectNeeds = { String conditionsJson, String actionsJson ->
    def blob = ((conditionsJson ?: '') + ' ' + (actionsJson ?: '')).toLowerCase()
    [
        needsOffers: blob.contains('itemtype(offer)') || blob.contains('y_qualifying_offers') || blob.contains('"offers"'),
        needsGiftOffer: blob.contains('y_free_gift_offer') || blob.contains('itemtype(offer)'),
        needsProducts: blob.contains('itemtype(product)') || blob.contains('y_qualifying_products') || blob.contains('y_restricted_products'),
        needsCategories: blob.contains('itemtype(category)') || blob.contains('y_qualifying_categories'),
        needsShop: blob.contains('itemtype(shop)') || blob.contains('y_shop_total_price'),
        needsMoney: blob.contains('map(itemtype(currency)') || blob.contains('java.math.bigdecimal'),
        needsPercent: blob.contains('percentage'),
        needsQuantity: blob.contains('"quantity"')
    ]
}

if ('META'.equals(mode)) {
    def templates = []
    def rows = flexibleSearchService.search('SELECT {pk} FROM {PromotionSourceRuleTemplate} ORDER BY {code} ASC').result
    def byCode = [:]
    knownTemplateMeta.each { byCode[it.code] = it }
    rows?.each { t ->
        def code = t.code?.toString()
        def name = ''
        try { name = t.getName(Locale.ENGLISH) ?: '' } catch (Exception e) { name = String.valueOf(t.name ?: '') }
        def description = ''
        try { description = t.getDescription(Locale.ENGLISH) ?: '' } catch (Exception e) { description = '' }
        def known = byCode[code]
        def needs = known?.needs ?: detectNeeds(t.conditions?.toString(), t.actions?.toString())
        templates << [
                code: code,
                name: name ?: (known?.name ?: code),
                description: description,
                needs: needs,
                labelForCode: sanitizeLabel(code),
                labelHint: classifyLabel(t.conditions?.toString(), t.actions?.toString())
        ]
    }
    if (templates.isEmpty()) {
        knownTemplateMeta.each { k ->
            templates << [code: k.code, name: k.name, description: '', needs: k.needs,
                          labelForCode: sanitizeLabel(k.code), labelHint: '']
        }
    }

    def condRows = flexibleSearchService.search('''
        SELECT {d.pk} FROM {RuleConditionDefinition AS d
          JOIN RuleConditionDefinitionRuleTypeMapping AS m ON {m.definition}={d.pk}
          JOIN ComposedType AS t ON {m.ruleType}={t.pk}}
        WHERE {t.code} IN ('PromotionSourceRule','SourceRule','AbstractRule')
        ORDER BY {d.priority} DESC
    ''').result
    def actRows = flexibleSearchService.search('''
        SELECT {d.pk} FROM {RuleActionDefinition AS d
          JOIN RuleActionDefinitionRuleTypeMapping AS m ON {m.definition}={d.pk}
          JOIN ComposedType AS t ON {m.ruleType}={t.pk}}
        WHERE {t.code}='PromotionSourceRule'
        ORDER BY {d.priority} DESC
    ''').result
    def conditions = []
    def seenConds = new HashSet()
    condRows?.each { d ->
        if (!seenConds.add(d.id?.toString())) return
        def name = ''
        try { name = d.getName(Locale.ENGLISH) ?: '' } catch (Exception e) { name = String.valueOf(d.name ?: '') }
        conditions << [id: d.id, name: name,
                       allowsChildren: Boolean.TRUE.equals(d.allowsChildren),
                       params: paramList(paramsFor(d.id.toString(), false))]
    }
    def actions = []
    actRows?.each { d ->
        def name = ''
        try { name = d.getName(Locale.ENGLISH) ?: '' } catch (Exception e) { name = String.valueOf(d.name ?: '') }
        actions << [id: d.id, name: name, allowsChildren: false,
                    params: paramList(paramsFor(d.id.toString(), true))]
    }
    println 'OK=META;TEMPLATES=' + JsonOutput.toJson(templates) + ';CONDITIONS=' + JsonOutput.toJson(conditions) + ';ACTIONS=' + JsonOutput.toJson(actions)
    return
}

if ('LIST_COUPONS'.equals(mode)) {
    def rows = flexibleSearchService.search('SELECT {pk} FROM {SingleCodeCoupon} ORDER BY {modifiedtime} DESC').result
    def list = []
    def limit = Math.min(rows == null ? 0 : rows.size(), 500)
    for (int i = 0; i < limit; i++) {
        def c = rows[i]
        list << [
            couponId: c.couponId,
            name: (c.name ?: ''),
            active: Boolean.TRUE.equals(c.active),
            startDate: c.startDate == null ? '' : df.format(c.startDate),
            endDate: c.endDate == null ? '' : df.format(c.endDate)
        ]
    }
    println 'OK=LIST_COUPONS;COUNT=' + list.size() + ';COUPONS=' + JsonOutput.toJson(list)
    return
}

def createCouponFromMap = { Map m ->
    def couponId = (m.couponId ?: '').toString().trim()
    if (!couponId) throw new IllegalArgumentException('couponId required')
    def existing = first("SELECT {pk} FROM {SingleCodeCoupon} WHERE {couponId}='${safeLit(couponId)}'")
    if (existing != null) return existing
    def c = modelService.create(de.hybris.platform.couponservices.model.SingleCodeCouponModel.class)
    c.couponId = couponId
    try { c.setName(m.name ?: couponId, Locale.ENGLISH) } catch (Exception e) { c.name = (m.name ?: couponId) }
    c.active = m.active == null ? Boolean.TRUE : Boolean.valueOf(String.valueOf(m.active))
    c.startDate = parseDate(m.startDate)
    c.endDate = parseDate(m.endDate)
    if (m.maxRedemptionsPerCustomer != null && String.valueOf(m.maxRedemptionsPerCustomer).trim()) {
        c.maxRedemptionsPerCustomer = Integer.valueOf(String.valueOf(m.maxRedemptionsPerCustomer).trim())
    }
    if (m.maxTotalRedemptions != null && String.valueOf(m.maxTotalRedemptions).trim()) {
        c.maxTotalRedemptions = Integer.valueOf(String.valueOf(m.maxTotalRedemptions).trim())
    }
    try {
        if (m.dailyTopUp != null && String.valueOf(m.dailyTopUp).trim()) c.dailyTopUp = Integer.valueOf(String.valueOf(m.dailyTopUp).trim())
    } catch (Exception ignored) {}
    try {
        if (m.totalMaxRedemptions != null && String.valueOf(m.totalMaxRedemptions).trim()) {
            c.totalMaxRedemptions = Integer.valueOf(String.valueOf(m.totalMaxRedemptions).trim())
        }
    } catch (Exception ignored) {}
    try { c.tenantCoupon = Boolean.valueOf(String.valueOf(m.tenantCoupon ?: false)) } catch (Exception ignored) {}
    try { c.paymentCoupon = Boolean.valueOf(String.valueOf(m.paymentCoupon ?: false)) } catch (Exception ignored) {}
    try { c.firstTimeCustomer = Boolean.valueOf(String.valueOf(m.firstTimeCustomer ?: false)) } catch (Exception ignored) {}
    try { c.isPaylater = Boolean.valueOf(String.valueOf(m.isPaylater ?: false)) } catch (Exception ignored) {}
    try { if (m.bin) c.bin = String.valueOf(m.bin) } catch (Exception ignored) {}
    try { if (m.webPayment) c.webPayment = String.valueOf(m.webPayment) } catch (Exception ignored) {}
    try { if (m.createdBy) c.createdBy = String.valueOf(m.createdBy) } catch (Exception ignored) {}
    modelService.save(c)
    return c
}

if ('CREATE_COUPON'.equals(mode)) {
    def c = createCouponFromMap((payload.coupon ?: payload) as Map)
    println "OK=CREATE_COUPON;COUPON=${c.couponId};PK=${c.pk}"
    return
}

if (!'CREATE_PROMO'.equals(mode)) {
    println 'ERROR=Unknown mode ' + mode
    return
}

def templateCode = (payload.templateCode ?: '').toString().trim()
def params = (payload.params instanceof Map) ? (payload.params as Map) : [:]
def builderConditions = (payload.builderConditions ?: []) as List
def builderActions = (payload.builderActions ?: []) as List
def useBuilder = !templateCode && !builderActions.isEmpty()

def code = (payload.code ?: '').toString().trim()
if (!code) {
    code = hubCodeFor(templateCode ?: (useBuilder ? 'Custom' : (payload.name ?: 'PROMO')))
}
code = sanitizeLabel(code)

def dup = first("SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='${safeLit(code)}'")
if (dup != null) {
    code = hubCodeFor((templateCode ?: 'PROMO') + '_' + String.valueOf(System.currentTimeMillis() % 100000))
    dup = first("SELECT {pk} FROM {PromotionSourceRule} WHERE {code}='${safeLit(code)}'")
    if (dup != null) {
        println "ERROR=Promotion already exists CODE=${code}"
        return
    }
}

def withCoupon = Boolean.valueOf(String.valueOf(payload.withCoupon ?: false))
def couponId = null
if (withCoupon) {
    def couponMode = (payload.couponMode ?: 'existing').toString()
    if ('new'.equalsIgnoreCase(couponMode)) {
        def created = createCouponFromMap((payload.newCoupon ?: [:]) as Map)
        couponId = created.couponId
    } else {
        couponId = (payload.existingCouponId ?: '').toString().trim()
        if (!couponId) {
            println 'ERROR=existingCouponId required when withCoupon and couponMode=existing'
            return
        }
        def found = first("SELECT {pk} FROM {SingleCodeCoupon} WHERE {couponId}='${safeLit(couponId)}'")
        if (found == null) {
            println "ERROR=Coupon not found ${couponId}"
            return
        }
    }
}

def conditions = []
def actions = []
def usedTemplate = ''

if (templateCode) {
    def tmpl = first("SELECT {pk} FROM {PromotionSourceRuleTemplate} WHERE {code}='${safeLit(templateCode)}'")
    if (tmpl == null) {
        println "ERROR=Template not found ${templateCode}"
        return
    }
    def hint = classifyLabel(tmpl.conditions?.toString(), tmpl.actions?.toString())
    if (!groupACodes.contains(templateCode) && !hint) {
        println "ERROR=Template is not a Group A label ${templateCode}"
        return
    }
    usedTemplate = tmpl.code?.toString()
    try {
        conditions = cloneJson(new JsonSlurper().parseText(tmpl.conditions?.toString() ?: '[]'))
    } catch (Exception e) {
        println 'ERROR=Invalid template conditions JSON'
        return
    }
    try {
        actions = cloneJson(new JsonSlurper().parseText(tmpl.actions?.toString() ?: '[]'))
    } catch (Exception e) {
        println 'ERROR=Invalid template actions JSON'
        return
    }

    def offerIds = splitCsv(params.offers ?: params.offerIds).collect { resolveOfferId(it) }.findAll { it }
    def giftOfferId = resolveOfferId((params.giftOffer ?: params.freeGiftOffer ?: '').toString())
    def productCodes = splitCsv(params.products ?: params.productCodes).collect { resolveProductCode(it) }.findAll { it }
    def categoryCodes = splitCsv(params.categories ?: params.categoryCodes).collect { resolveCategoryCode(it) }.findAll { it }
    def shopCode = resolveShopCode((params.shop ?: params.shopCode ?: '').toString())
    def qty = null
    try {
        if (params.quantity != null && String.valueOf(params.quantity).trim()) qty = Integer.valueOf(String.valueOf(params.quantity).trim())
    } catch (Exception ignored) {}
    def money = null
    try {
        if (params.price != null && String.valueOf(params.price).trim()) money = new BigDecimal(String.valueOf(params.price).trim())
        else if (params.amount != null && String.valueOf(params.amount).trim()) money = new BigDecimal(String.valueOf(params.amount).trim())
        else if (params.minSpend != null && String.valueOf(params.minSpend).trim()) money = new BigDecimal(String.valueOf(params.minSpend).trim())
    } catch (Exception ignored) {}
    def discountAmount = null
    try {
        if (params.discount != null && String.valueOf(params.discount).trim()) discountAmount = new BigDecimal(String.valueOf(params.discount).trim())
    } catch (Exception ignored) {}
    def percent = null
    try {
        if (params.percent != null && String.valueOf(params.percent).trim()) percent = new BigDecimal(String.valueOf(params.percent).trim())
        else if (payload.actionPercent != null) percent = new BigDecimal(String.valueOf(payload.actionPercent))
    } catch (Exception ignored) {}
    def maxDiscount = null
    try {
        if (params.maxDiscount != null && String.valueOf(params.maxDiscount).trim()) maxDiscount = new BigDecimal(String.valueOf(params.maxDiscount).trim())
    } catch (Exception ignored) {}

    walkFragments(conditions) { frag ->
        def id = frag?.definitionId?.toString()
        if (!id) return
        if ('y_shop_total_price'.equals(id) || id.contains('shop_total')) {
            if (shopCode) setParamValue(frag, 'shop', shopCode)
            if (money != null) setParamValue(frag, 'value', [(currency): money])
        }
        if ('y_qualifying_offers'.equals(id) || id.contains('qualifying_offers')) {
            if (!offerIds.isEmpty()) setParamValue(frag, 'offers', offerIds)
            if (qty != null) setParamValue(frag, 'quantity', qty)
        }
        if ('y_qualifying_categories'.equals(id) || 'y_qualifying_categories_group'.equals(id) || id.contains('qualifying_categor')) {
            if (!categoryCodes.isEmpty()) setParamValue(frag, 'categories', categoryCodes)
            if (qty != null) setParamValue(frag, 'quantity', qty)
        }
        if ('y_qualifying_products'.equals(id) || 'y_restricted_products_qty'.equals(id) || id.contains('restricted_products') || id.contains('qualifying_products')) {
            if (!productCodes.isEmpty()) setParamValue(frag, 'products', productCodes)
            if (qty != null) setParamValue(frag, 'quantity', qty)
        }
        if ('y_cart_total'.equals(id) && money != null) {
            setParamValue(frag, 'value', [(currency): money])
        }
    }

    walkFragments(actions) { frag ->
        def id = frag?.definitionId?.toString()
        if (!id) return
        if ('y_free_gift_offer'.equals(id)) {
            if (giftOfferId) setParamValue(frag, 'offer', giftOfferId)
            if (qty != null) setParamValue(frag, 'quantity', 1)
        }
        if (id.contains('fixed_discount') || id.contains('fixed_price') || 'y_target_bundle_price'.equals(id)) {
            def amt = discountAmount != null ? discountAmount : money
            if (amt != null) setParamValue(frag, 'value', [(currency): amt])
        }
        if (id.contains('percentage')) {
            if (percent != null) setParamValue(frag, 'value', percent)
            if (maxDiscount != null) setParamValue(frag, 'maxDiscount', maxDiscount)
        }
    }
} else if (useBuilder) {
    try {
        conditions = builderConditions.collect { buildNode(it as Map, false) }.findAll { it != null }
        actions = builderActions.collect { buildNode(it as Map, true) }.findAll { it != null }
    } catch (IllegalArgumentException e) {
        println "ERROR=${e.message}"
        return
    }
    if (actions.isEmpty()) {
        println 'ERROR=Add at least one action'
        return
    }
    usedTemplate = 'BUILDER'
} else {
    // manual (legacy): conditionIds / actionIds
    def extractFragments = { String json, Collection ids ->
        def out = []
        if (!json || ids == null || ids.isEmpty()) return out
        try {
            def arr = new JsonSlurper().parseText(json)
            if (!(arr instanceof List)) return out
            arr.each { node ->
                def id = node?.definitionId?.toString()
                if (id && ids.contains(id)) out << node
            }
        } catch (Exception ignored) {}
        return out
    }
    def findFragment = { String definitionId, boolean preferCouponRule ->
        def base = "SELECT {pk} FROM {PromotionSourceRule} WHERE {conditions} LIKE '%\"${definitionId}\"%'"
        def q = preferCouponRule ? (base + " AND {conditions} LIKE '%y_qualifying_coupons%' ORDER BY {modifiedtime} DESC") : (base + " ORDER BY {modifiedtime} DESC")
        def rule = first(q)
        if (rule == null) rule = first("SELECT {pk} FROM {PromotionSourceRuleTemplate} WHERE {conditions} LIKE '%\"${definitionId}\"%'")
        if (rule == null) return null
        def frags = extractFragments(rule.conditions?.toString(), [definitionId] as Set)
        return frags.isEmpty() ? null : frags[0]
    }
    def findActionFragment = { String definitionId ->
        def rule = first("SELECT {pk} FROM {PromotionSourceRule} WHERE {actions} LIKE '%\"${definitionId}\"%' ORDER BY {modifiedtime} DESC")
        if (rule == null) rule = first("SELECT {pk} FROM {PromotionSourceRuleTemplate} WHERE {actions} LIKE '%\"${definitionId}\"%'")
        if (rule == null) return null
        def frags = extractFragments(rule.actions?.toString(), [definitionId] as Set)
        return frags.isEmpty() ? null : frags[0]
    }
    def wireCouponCondition = { Object node, String cId ->
        if (node == null) {
            return [definitionId: 'y_qualifying_coupons', parameters: [coupons: [uuid: uuid(), type: 'List(ItemType(AbstractCoupon))', value: [cId]]], children: []]
        }
        def copy = cloneJson(node)
        setParamValue(copy, 'coupons', [cId])
        return copy
    }
    def conditionIds = (payload.conditionIds ?: []) as List
    def actionIds = (payload.actionIds ?: []) as List
    def selectedConds = new LinkedHashSet(conditionIds.collect { it?.toString() }.findAll { it })
    if (withCoupon) selectedConds.add('y_qualifying_coupons')
    selectedConds.each { id ->
        if ('y_qualifying_coupons'.equals(id) && withCoupon) {
            conditions << wireCouponCondition(findFragment(id, true), couponId)
        } else {
            def frag = findFragment(id, false)
            conditions << (frag != null ? cloneJson(frag) : [definitionId: id, parameters: [:], children: []])
        }
    }
    def percent = payload.actionPercent
    actionIds.each { raw ->
        def id = raw?.toString()
        if (!id) return
        def frag = findActionFragment(id)
        if (frag == null) {
            frag = [definitionId: id, parameters: [value: [uuid: uuid(), type: 'java.math.BigDecimal', value: percent ?: 10]], children: []]
        } else {
            frag = cloneJson(frag)
        }
        if (id.toLowerCase().contains('percentage') && percent != null) setParamValue(frag, 'value', new BigDecimal(String.valueOf(percent)))
        actions << frag
    }
    if (actions.isEmpty()) {
        actions << [definitionId: 'y_order_percentage_discount', parameters: [value: [uuid: uuid(), type: 'java.math.BigDecimal', value: percent ?: 10]], children: []]
    }
    usedTemplate = 'MANUAL'
}

if (withCoupon && couponId) ensureCouponCondition(conditions, couponId)

def websiteCode = (payload.website ?: 'cagPromoGroup').toString()
def website = first("SELECT {pk} FROM {PromotionGroup} WHERE {identifier}='${safeLit(websiteCode)}'")
if (website == null) {
    println "ERROR=PromotionGroup not found ${websiteCode}"
    return
}

def unpublished = enumerationService.getEnumerationValue('RuleStatus', 'UNPUBLISHED')
def rule = modelService.create(de.hybris.platform.promotionengineservices.model.PromotionSourceRuleModel.class)
rule.code = code
def displayName = (payload.name ?: usedTemplate ?: code).toString()
try {
    rule.setName(displayName, Locale.ENGLISH)
    rule.setDescription((payload.description ?: displayName).toString(), Locale.ENGLISH)
} catch (Exception e) {
    rule.name = displayName
    rule.description = (payload.description ?: displayName).toString()
}
rule.website = website
rule.status = unpublished
rule.conditions = JsonOutput.toJson(conditions)
rule.actions = JsonOutput.toJson(actions)
rule.startDate = parseDate(payload.startDate) ?: new Date()
rule.endDate = parseDate(payload.endDate)
try { rule.priority = payload.priority == null ? 1000 : Integer.valueOf(String.valueOf(payload.priority)) } catch (Exception e) { rule.priority = 1000 }
try { rule.maxAllowedRuns = payload.maxAllowedRuns == null ? 1 : Integer.valueOf(String.valueOf(payload.maxAllowedRuns)) } catch (Exception e) { rule.maxAllowedRuns = 1 }
try { rule.stackable = Boolean.valueOf(String.valueOf(payload.stackable == null ? true : payload.stackable)) } catch (Exception ignored) {}
try { rule.specialPromo = Boolean.valueOf(String.valueOf(payload.specialPromo ?: false)) } catch (Exception ignored) {}
try { rule.bannerApproved = Boolean.valueOf(String.valueOf(payload.bannerApproved ?: false)) } catch (Exception ignored) {}
try { if (payload.promotionLink) rule.promotionLink = String.valueOf(payload.promotionLink) } catch (Exception ignored) {}
try {
    if (payload.linkName) rule.setLinkName(String.valueOf(payload.linkName), Locale.ENGLISH)
} catch (Exception ignored) {}
try { if (payload.createdBy) rule.createdBy = String.valueOf(payload.createdBy) } catch (Exception ignored) {}

modelService.save(rule)

def publish = Boolean.valueOf(String.valueOf(payload.publish ?: false))
def pubResult = 'SAVED'
if (publish) {
    try {
        def rms = spring.getBean('ruleMaintenanceService')
        def moduleName = 'promotions-module'
        try {
            def cfg = spring.getBean('configurationService').configuration
            def m = cfg.getString('ruleengine.promotions.module', null)
            if (m) moduleName = m
        } catch (Exception ignored) {}
        rms.compileAndPublishRules([rule], moduleName, false)
        pubResult = 'PUBLISHED'
    } catch (Exception ex) {
        pubResult = 'PUBLISH_FAILED:' + String.valueOf(ex.message).replace(';', ',').replace('\n', ' ')
    }
}

println "OK=CREATE_PROMO;CODE=${rule.code};PK=${rule.pk};COUPON=${couponId ?: ''};RESULT=${pubResult};TEMPLATE=${usedTemplate};CONDITIONS=${conditions.size()};ACTIONS=${actions.size()}"
