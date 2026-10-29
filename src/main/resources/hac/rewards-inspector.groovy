import groovy.json.JsonOutput
import de.hybris.platform.core.model.user.CustomerModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field

@Field String LOOKUP = "__LOOKUP__"
@Field String CIAM_UID = "__CIAM_UID__"
@Field String CARD_NUMBER = "__CARD_NUMBER__"
@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field def flexibleSearchService = spring.getBean("flexibleSearchService")

def prop(obj, String name) {
    if (obj == null || !name) {
        return null
    }
    try {
        return obj.getProperty(name)
    } catch (Exception ignored) {
    }
    try {
        return obj.getAttribute(name)
    } catch (Exception ignored) {
    }
    return null
}

def firstProp(obj, List names) {
    for (name in names) {
        def value = prop(obj, name)
        if (value != null && !(value instanceof String && value.trim().isEmpty())) {
            return value
        }
    }
    return null
}

def text(v) {
    return v == null ? "" : String.valueOf(v).trim()
}

def printDump(payload) {
    println "###BEGIN_INSPECTOR###"
    println JsonOutput.prettyPrint(JsonOutput.toJson(payload))
    println "###END_INSPECTOR###"
}

def searchCustomers(String lookup) {
    def found = [] as LinkedHashSet
    if (!lookup) {
        return []
    }
    def queries = [
            "SELECT {pk} FROM {Customer} WHERE {uid}=?q",
            "SELECT {pk} FROM {Customer} WHERE {originalUid}=?q",
            "SELECT {pk} FROM {Customer} WHERE LOWER({uid})=LOWER(?q)",
            "SELECT {pk} FROM {Customer} WHERE LOWER({originalUid})=LOWER(?q)",
            "SELECT {pk} FROM {Customer} WHERE {customerID}=?q",
            "SELECT {pk} FROM {Customer} WHERE {ciamUID}=?q",
            "SELECT {pk} FROM {Customer} WHERE {changiRewards}=?q",
            "SELECT {pk} FROM {Customer} WHERE {contactEmail}=?q",
            "SELECT {pk} FROM {Customer} WHERE LOWER({contactEmail})=LOWER(?q)"
    ]
    for (q in queries) {
        try {
            def fs = new FlexibleSearchQuery(q)
            fs.addQueryParameter("q", lookup)
            found.addAll(flexibleSearchService.search(fs).result ?: [])
        } catch (Exception ignored) {
        }
    }
    return found as List
}

def rewardCard(CustomerModel customer) {
    def direct = text(firstProp(customer, ["cardNumber", "crCardNumber", "rewardsCard"]))
    if (direct) {
        return direct
    }
    try {
        def rewards = prop(customer, "rewards")
        if (rewards instanceof Collection && !rewards.isEmpty()) {
            return text(firstProp(rewards.iterator().next(), ["cardNumber"]))
        }
    } catch (Exception ignored) {
    }
    return ""
}

searchRestrictionService.disableSearchRestrictions()
try {
    def lookup = LOOKUP?.trim() ?: CIAM_UID?.trim() ?: CARD_NUMBER?.trim()
    if (!lookup) {
        printDump([error: "Email, CIAM uid or card number is required"])
        return
    }
    def matches = searchCustomers(lookup)
    if (matches.isEmpty() && CIAM_UID?.trim()) {
        matches = searchCustomers(CIAM_UID.trim())
    }
    if (matches.isEmpty()) {
        printDump([error: "Customer not found for ${lookup}"])
        return
    }
    if (matches.size() > 1) {
        def exact = matches.find { CustomerModel c ->
            [c.uid, prop(c, "ciamUID"), prop(c, "changiRewards"), prop(c, "customerID"), prop(c, "originalUid"), prop(c, "contactEmail")]
                    .collect { text(it) }
                    .any { it.equalsIgnoreCase(lookup) }
        }
        if (exact != null) {
            matches = [exact]
        }
    }
    if (matches.size() > 1) {
        printDump([
                error  : "Several customers match ${lookup}. Use the CIAM uid.",
                matches: matches.collect { CustomerModel c ->
                    [
                            uid        : text(c.uid),
                            originalUid: text(prop(c, "originalUid")),
                            customerID : text(prop(c, "customerID")),
                            ciamUID    : text(prop(c, "ciamUID")),
                            email      : text(prop(c, "contactEmail") ?: prop(c, "originalUid") ?: c.uid)
                    ]
                }
        ])
        return
    }
    CustomerModel customer = matches.get(0) as CustomerModel
    def ciam = text(firstProp(customer, ["ciamUID", "ciamUid", "changiRewards"]))
    printDump([
            lookup      : lookup,
            uid         : text(customer.uid),
            originalUid : text(prop(customer, "originalUid")),
            customerID  : text(prop(customer, "customerID")),
            ciamUID     : ciam,
            changiRewards: text(prop(customer, "changiRewards")),
            cardNumber  : rewardCard(customer),
            email       : text(firstProp(customer, ["contactEmail", "originalUid"]) ?: customer.uid),
            name        : text(firstProp(customer, ["name", "displayName"]))
    ])
} catch (Exception ex) {
    printDump([error: "${ex.class.simpleName}: ${ex.message}"])
}
