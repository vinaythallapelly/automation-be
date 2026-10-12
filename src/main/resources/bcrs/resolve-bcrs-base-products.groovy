import com.cag.core.utils.CagProductUtils
import com.mirakl.hybris.core.model.OfferModel
import de.hybris.platform.core.model.product.ProductModel
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery

int limit = __LIMIT__
def wanted = "__FILTER_MPS__".tokenize(',').collect { it.trim() }.findAll { it }
def wantedLower = wanted.collect { it.toLowerCase() } as Set
if (wanted) {
    limit = wanted.size()
}
int fetchSize = wanted ? 500 : Math.max(limit * 20, 40)

def fss = spring.getBean("flexibleSearchService")
def query = new FlexibleSearchQuery("SELECT {pk} FROM {Offer} WHERE {eligibleForBcrs} = 1 AND {active} = 1 AND {deleted} = 0")
query.setCount(fetchSize)
def offers = fss.search(query).getResult()

def rows = new LinkedHashMap()
for (OfferModel offer : offers) {
    try {
        String offerProductCode = offer.productCode
        if (!offerProductCode) {
            continue
        }
        def productQuery = new FlexibleSearchQuery("SELECT {pk} FROM {Product} WHERE {code} = ?code")
        productQuery.addQueryParameter("code", offerProductCode)
        productQuery.setCount(1)
        def found = fss.search(productQuery).getResult()
        if (!found) {
            continue
        }
        ProductModel product = found.get(0)
        ProductModel base = CagProductUtils.getBaseProduct(product)
        if (base == null || !base.code) {
            continue
        }
        String mp = base.code
        if (wanted && !wantedLower.contains(mp.toLowerCase())) {
            continue
        }
        if (rows.containsKey(mp.toLowerCase())) {
            continue
        }
        boolean eligible = true
        try {
            eligible = Boolean.TRUE.equals(offer.eligibleForBcrs) || offer.eligibleForBcrs == true
        } catch (Exception ignored) {
            eligible = true
        }
        def amount = null
        try {
            amount = offer.bcrsDepositAmount
        } catch (Exception ignored) {
        }
        def containers = null
        try {
            containers = offer.totalBcrsContainers
        } catch (Exception ignored) {
        }
        def offerId = ""
        try {
            offerId = offer.id != null ? String.valueOf(offer.id) : ""
        } catch (Exception ignored) {
        }
        def amtStr = amount == null ? "" : String.valueOf((amount as Number).doubleValue())
        def contStr = containers == null ? "" : String.valueOf((containers as Number).intValue())
        rows.put(mp.toLowerCase(), [
                code: mp,
                rec : mp + "|" + eligible + "|" + amtStr + "|" + contStr + "|" + offerId
        ])
        if (rows.size() >= limit) {
            break
        }
    } catch (Exception ignored) {
    }
}

if (rows.isEmpty()) {
    return "BCRS_MP:\nBCRS_SAP:"
}
def codes = rows.values().collect { it.code }
def sap = rows.values().collect { it.rec }
return "BCRS_MP:" + codes.join(",") + "\nBCRS_SAP:" + sap.join(";")
