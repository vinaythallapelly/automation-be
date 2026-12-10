import com.amazonaws.HttpMethod
import com.amazonaws.services.s3.AmazonS3
import com.amazonaws.services.s3.model.GeneratePresignedUrlRequest
import com.amazonaws.services.s3.model.ObjectListing
import com.amazonaws.services.s3.model.S3ObjectSummary
import com.born.integration.constants.BornintegrationsConstants
import com.born.integration.model.BatchFileIntegrationModel
import com.born.integration.service.IntegrationDataService
import de.hybris.platform.amazon.media.services.S3StorageServiceFactory
import de.hybris.platform.core.model.media.MediaFolderModel
import de.hybris.platform.core.model.media.MediaModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordersplitting.model.ConsignmentEntryModel
import de.hybris.platform.ordersplitting.model.ConsignmentModel
import de.hybris.platform.search.restriction.SearchRestrictionService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import groovy.transform.Field
import org.apache.commons.collections4.CollectionUtils
import org.apache.commons.lang3.StringUtils

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * HAC Groovy: find Receipt A/B, DO slip, ACK slip PDFs on S3.
 * Path is always {env}/{yyyy}/{MMMM}/{dd}/{orderCode}/ from order.creationtime.
 * Example: local/2026/October/05/C2610052001/
 */

// ======================== INPUT ========================
@Field String ORDER_CODE = "__ORDER_CODE__"
@Field List<String> DOCUMENTS = __DOCUMENTS__
@Field String ENV_FOLDER = "__ENV_FOLDER__"
@Field boolean PRESIGN = __PRESIGN__
// =======================================================

@Field List<Map> KIND_RULES = [
        [id: "RECEIPT_A", label: "Receipt A", tokens: ["orderreceipta", "receipt-a", "receipt_a", "receipta"]],
        [id: "RECEIPT_B", label: "Receipt B", tokens: ["orderreceiptb", "receipt-b", "receipt_b", "receiptb"]],
        [id: "DO_SLIP", label: "DO slip", tokens: ["deliveryorder", "delivery-order", "doslip", "do-slip", "do_slip"]],
        [id: "ACK_SLIP", label: "ACK slip", tokens: ["customerack", "ackslip", "ack-slip", "ack_slip", "deliveryack"]],
        [id: "DROPSHIP_ACK", label: "Dropship ACK", tokens: ["dropshipack", "dropship-ack", "dropship_ack"]],
        [id: "AIRWAY_BILL", label: "Airway bill", tokens: ["airwaybill", "airway-bill", "waybill", "-awb-"]],
        [id: "CANCELLED", label: "Cancelled order", tokens: ["cancelledorder", "cancelled-order", "cancellationslip", "cancel-slip", "cancel_slip"]]
]

@Field List<String> MEDIA_ATTRS = [
        "orderReceiptA", "orderReceiptB", "receiptA", "receiptB",
        "deliveryOrder", "deliveryOrderSlip", "doSlip",
        "customerAckSlip", "ackSlip", "deliveryAckSlip", "returnDeliveryAckSlip",
        "dropshipAck", "airwayBill", "cancelledOrder", "cancellationSlip", "returnSlip"
]

@Field SearchRestrictionService searchRestrictionService = spring.getBean("searchRestrictionService")
@Field S3StorageServiceFactory s3StorageServiceFactory = spring.getBean("s3StorageServiceFactory")
@Field IntegrationDataService integrationDataService = spring.getBean("integrationDataService")
@Field Set<String> seen = new LinkedHashSet<>()
@Field List<String> report = []
@Field List<String> wanted = []

def logLine(String msg) {
    println msg
    report.add(msg)
}

wanted = DOCUMENTS == null || DOCUMENTS.isEmpty() || DOCUMENTS.contains("ALL")
        ? KIND_RULES.collect { it.id as String }
        : DOCUMENTS.collect { it.toString().trim().toUpperCase() }

searchRestrictionService.disableSearchRestrictions()
try {
    runForOrder(ORDER_CODE)
} finally {
    searchRestrictionService.enableSearchRestrictions()
}

println ""
println "==================== SUMMARY ===================="
report.each { println it }

void runForOrder(String orderCode) {
    if (StringUtils.isBlank(orderCode) || "PUT_ORDER_CODE_HERE".equals(orderCode)) {
        throw new IllegalArgumentException("Set ORDER_CODE at the top of the script")
    }
    OrderModel order = findOrder(orderCode)
    if (order == null) {
        throw new IllegalArgumentException("Order not found: " + orderCode)
    }
    String prefix = orderPrefix(order)
    logLine("Order: ${order.code}  pk=${order.pk}  created=${order.creationtime}")
    logLine("S3 prefix: ${prefix}")
    logLine("Wanted: ${wanted}")

    order.consignments?.each { ConsignmentModel consignment ->
        collectItemMedia("consignment ${consignment.code}", consignment)
        consignment.consignmentEntries?.each { ConsignmentEntryModel entry ->
            collectItemMedia("entry ${entry.pk}", entry)
            if (entry.orderEntry != null) {
                collectItemMedia("orderEntry ${entry.orderEntry.entryNumber}", entry.orderEntry)
            }
        }
    }
    order.returnRequests?.each { req ->
        collectItemMedia("return ${req.code}", req)
        req.returnEntries?.each { entry -> collectItemMedia("returnEntry ${entry.pk}", entry) }
    }
    collectItemMedia("order ${order.code}", order)

    searchIntegrationS3(prefix)
    searchMediaFolderS3(prefix)

    logLine("")
    logLine("Emitted ${seen.size()} PDF location(s)")
}

String orderPrefix(OrderModel order) {
    Date created = order.creationtime ?: new Date()
    SimpleDateFormat year = new SimpleDateFormat("yyyy", Locale.ENGLISH)
    SimpleDateFormat month = new SimpleDateFormat("MMMM", Locale.ENGLISH)
    SimpleDateFormat day = new SimpleDateFormat("dd", Locale.ENGLISH)
    String env = StringUtils.isBlank(ENV_FOLDER) ? "local" : ENV_FOLDER.trim()
    return env + "/" + year.format(created) + "/" + month.format(created) + "/" + day.format(created) + "/" + order.code + "/"
}

void collectItemMedia(String label, Object item) {
    if (item == null) {
        return
    }
    MEDIA_ATTRS.each { String attr ->
        try {
            if (item.hasProperty(attr)) {
                acceptMedia(item.getProperty(attr), "attribute ${label}.${attr}")
            }
        } catch (Exception ignored) {
        }
    }
    ["documents", "medias", "orderDocuments", "pdfs"].each { String attr ->
        try {
            if (!item.hasProperty(attr)) {
                return
            }
            def value = item.getProperty(attr)
            if (value instanceof Collection) {
                value.each { acceptMedia(it, "collection ${label}.${attr}") }
            } else {
                acceptMedia(value, "collection ${label}.${attr}")
            }
        } catch (Exception ignored) {
        }
    }
}

void acceptMedia(Object raw, String source) {
    if (raw == null) {
        return
    }
    if (raw instanceof Collection) {
        raw.each { acceptMedia(it, source) }
        return
    }
    if (!(raw instanceof MediaModel)) {
        return
    }
    MediaModel media = (MediaModel) raw
    String name = firstNonBlank(media.realFileName, media.code, media.location)
    String kind = classify(name)
    if (!wanted.contains(kind) && !"OTHER".equals(kind)) {
        return
    }
    if ("OTHER".equals(kind) && !looksLikePdf(name, media.mime ?: "")) {
        return
    }
    Map loc = locationFromMedia(media)
    loc.source = source
    loc.fileName = name
    emitHit(kind == "OTHER" ? "PDF" : kind, loc)
}

void searchIntegrationS3(String prefix) {
    List<BatchFileIntegrationModel> integrations = []
    try {
        FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {BatchFileIntegration}")
        query.setCount(40)
        integrations.addAll(flexibleSearchService.search(query).result ?: [])
    } catch (Exception e) {
        logLine("BatchFileIntegration list failed: ${e.message}")
    }
    ["lmsSalesRefundXml", "Sales"].each { String code ->
        try {
            def found = integrationDataService.getIntegrationByCode(code)
            if (found instanceof BatchFileIntegrationModel) {
                integrations.add((BatchFileIntegrationModel) found)
            }
        } catch (Exception ignored) {
        }
    }
    Set<String> seenBuckets = new HashSet<>()
    integrations.each { BatchFileIntegrationModel integration ->
        Map loc = integrationLocation(integration)
        if (!StringUtils.isNotBlank(loc.bucket) || !seenBuckets.add(loc.bucket as String)) {
            return
        }
        logLine("S3 integration ${integration.integrationCode}: bucket=${loc.bucket}")
        listPrefix(loc, prefix)
    }
}

void searchMediaFolderS3(String prefix) {
    try {
        FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {MediaFolder}")
        query.setCount(30)
        flexibleSearchService.search(query).result.each { MediaFolderModel folder ->
            Map loc = folderLocation(folder)
            if (StringUtils.isBlank(loc.bucket) && loc.folderClient == null) {
                return
            }
            logLine("S3 media folder ${folder.qualifier}: bucket=${loc.bucket}")
            listPrefix(loc, prefix)
        }
    } catch (Exception e) {
        logLine("MediaFolder S3 scan skipped: ${e.message}")
    }
}

void listPrefix(Map base, String prefix) {
    AmazonS3 client = s3Client(base)
    if (client == null) {
        logLine("No S3 client for prefix ${prefix}")
        return
    }
    String bucket = base.bucket as String
    if (StringUtils.isBlank(bucket)) {
        logLine("S3 list skipped, no bucket for prefix ${prefix}")
        return
    }
    try {
        ObjectListing listing = client.listObjects(bucket, prefix)
        int page = 0
        int hits = 0
        while (listing != null && page < 5) {
            listing.objectSummaries.each { S3ObjectSummary summary ->
                String key = summary.key
                if (key.endsWith("/")) {
                    return
                }
                String name = key.contains("/") ? key.substring(key.lastIndexOf("/") + 1) : key
                if (!looksLikeDocument(name, key, "")) {
                    return
                }
                String kind = classify(name)
                if (!wanted.contains(kind) && !"OTHER".equals(kind)) {
                    return
                }
                Map hit = new HashMap(base)
                hit.key = key
                hit.fileName = name
                hit.existsOnS3 = true
                hit.size = summary.size
                hit.source = "S3 ${prefix}"
                emitHit(kind == "OTHER" ? "PDF" : kind, hit)
                hits++
            }
            if (!listing.truncated) {
                break
            }
            listing = client.listNextBatchOfObjects(listing)
            page++
        }
        logLine("Listed s3://${bucket}/${prefix} → ${hits} PDF(s)")
    } catch (Exception e) {
        logLine("S3 list failed ${bucket}/${prefix}: ${e.message}")
    }
}

Map locationFromMedia(MediaModel media) {
    Map loc = [
            fileName : firstNonBlank(media.realFileName, media.code),
            key      : media.location,
            mediaUrl : media.URL,
            mediaCode: media.code,
            mime     : media.mime,
            existsOnS3: false
    ]
    if (media.folder != null) {
        Map folderLoc = folderLocation(media.folder)
        loc.putAll(folderLoc.findAll { k, v -> v != null && StringUtils.isNotBlank(v.toString()) })
        if (StringUtils.isBlank(loc.key)) {
            loc.key = media.location
        }
    }
    AmazonS3 client = s3Client(loc)
    if (client != null && StringUtils.isNotBlank(loc.bucket) && StringUtils.isNotBlank(loc.key)) {
        try {
            loc.existsOnS3 = client.doesObjectExist(loc.bucket as String, loc.key as String)
        } catch (Exception e) {
            logLine("S3 exists ${loc.key}: ${e.message}")
        }
    }
    return loc
}

Map folderLocation(MediaFolderModel folder) {
    Map loc = [:]
    if (folder == null) {
        return loc
    }
    try {
        loc.folderClient = s3StorageServiceFactory.getS3ServiceForFolder(folder)
    } catch (Exception ignored) {
    }
    ["getS3BucketIdForFolder", "getBucketIdForFolder", "getS3BucketForFolder"].each { String method ->
        try {
            def bucket = s3StorageServiceFactory.invokeMethod(method, folder)
            if (bucket) {
                loc.bucket = bucket.toString()
            }
        } catch (Exception ignored) {
        }
    }
    return loc
}

Map integrationLocation(BatchFileIntegrationModel integration) {
    Map<String, String> cfg = integration.customConfiguration ?: [:]
    return [
            accessKey: cfg.get(BornintegrationsConstants.S3Bucket.ACCESS_KEY_NAME),
            secretKey: cfg.get(BornintegrationsConstants.S3Bucket.SECRET_ACCESS_KEY_NAME),
            endpoint : cfg.get(BornintegrationsConstants.S3Bucket.ENDPOINT_NAME),
            bucket   : cfg.get(BornintegrationsConstants.S3Bucket.BUCKET_NAME)
    ]
}

void emitHit(String kind, Map loc) {
    String key = loc.key ?: loc.fileName ?: ""
    String s3 = StringUtils.isNotBlank(loc.bucket) ? "s3://${loc.bucket}/${key}" : (loc.mediaUrl ?: key)
    String unique = kind + "|" + s3
    if (!seen.add(unique)) {
        return
    }
    if (Boolean.TRUE.equals(loc.existsOnS3) || StringUtils.isNotBlank(loc.mediaUrl) || StringUtils.isNotBlank(loc.bucket)) {
        logLine("${kind}: ${s3}")
        logLine("       file=${loc.fileName} existsOnS3=${loc.existsOnS3} source=${loc.source}")
        String url = presign(loc)
        if (!url) {
            url = loc.mediaUrl ?: ""
        }
        String body = [
                url ? "url=${url}" : null,
                loc.mediaCode ? "mediaCode=${loc.mediaCode}" : null,
                loc.mime ? "mime=${loc.mime}" : null,
                loc.source ? "source=${loc.source}" : null,
                loc.size != null ? "bytes=${loc.size}" : null
        ].findAll { it }.join("\n")
        emitFile(kind, loc.fileName as String, s3, body, loc)
        println "###S3_LOCATION### kind=${(kind ?: "PDF").replaceAll("\\s+", "_")} s3=${token(s3)} ${s3Attrs(loc, s3)}"
    }
}

String presign(Map loc) {
    if (!PRESIGN || StringUtils.isBlank(loc.bucket) || StringUtils.isBlank(loc.key)) {
        return ""
    }
    try {
        AmazonS3 client = s3Client(loc)
        if (client == null) {
            return ""
        }
        Date expiry = new Date(System.currentTimeMillis() + 15L * 60L * 1000L)
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(loc.bucket as String, loc.key as String)
                .withMethod(HttpMethod.GET)
                .withExpiration(expiry)
        return client.generatePresignedUrl(request).toString()
    } catch (Exception e) {
        logLine("Presign failed ${loc.key}: ${e.message}")
        return ""
    }
}

AmazonS3 s3Client(Map loc) {
    if (loc.folderClient instanceof AmazonS3) {
        return (AmazonS3) loc.folderClient
    }
    if (StringUtils.isBlank(loc.accessKey) || StringUtils.isBlank(loc.secretKey) || StringUtils.isBlank(loc.endpoint)) {
        return null
    }
    return s3StorageServiceFactory.getS3Service(loc.accessKey as String, loc.secretKey as String, loc.endpoint as String)
}

String classify(String name) {
    String n = (name ?: "").toLowerCase()
    for (Map rule : KIND_RULES) {
        if ((rule.tokens as List).any { n.contains(it as String) }) {
            return rule.id as String
        }
    }
    return "OTHER"
}

boolean looksLikeDocument(String name, String location, String mime) {
    String n = ((name ?: "") + " " + (location ?: "")).toLowerCase()
    if (looksLikePdf(n, mime)) {
        return true
    }
    return KIND_RULES.any { rule -> (rule.tokens as List).any { n.contains(it as String) } }
}

boolean looksLikePdf(String name, String mime) {
    String n = (name ?: "").toLowerCase()
    String m = (mime ?: "").toLowerCase()
    return n.contains(".pdf") || m.contains("pdf")
}

String s3Attrs(Map loc, String s3) {
    String bucket = loc?.bucket ?: ""
    String folder = loc?.folder ?: ""
    String key = loc?.key ?: ""
    String endpoint = loc?.endpoint ?: ""
    if (!bucket && s3?.startsWith("s3://")) {
        String path = s3.substring(5)
        int slash = path.indexOf("/")
        bucket = slash < 0 ? path : path.substring(0, slash)
        key = slash < 0 ? key : path.substring(slash + 1)
    }
    if (!folder && key && key.contains("/")) {
        folder = key.substring(0, key.lastIndexOf("/"))
    }
    return "bucket=${token(bucket)} folder=${token(folder)} key=${token(key)} endpoint=${token(endpoint)} file=${token(loc?.fileName)}"
}

String token(Object value) {
    String text = value == null ? "" : value.toString().trim().replace("\r", "").replace("\n", "")
    return text.replace("%", "%25").replace(" ", "%20")
}

void emitFile(String kind, String name, String s3, String body) {
    emitFile(kind, name, s3, body, [:])
}

void emitFile(String kind, String name, String s3, String body, Map loc) {
    String text = body ?: ""
    String safeKind = (kind ?: "PDF").replaceAll("\\s+", "_")
    String rawName = (name ?: "")
    if (!rawName && s3) {
        rawName = s3.contains("/") ? s3.substring(s3.lastIndexOf("/") + 1) : s3
    }
    println "###BEGIN_FILE### kind=${safeKind} name=${token(rawName)} s3=${token(s3)} ${s3Attrs(loc ?: [:], s3)} truncated=false bytes=${text.length()}"
    println text
    println "###END_FILE###"
}

OrderModel findOrder(String orderCode) {
    FlexibleSearchQuery query = new FlexibleSearchQuery("SELECT {pk} FROM {Order} WHERE {code} = ?code ORDER BY {creationtime} DESC")
    query.addQueryParameter("code", orderCode)
    List<OrderModel> result = flexibleSearchService.search(query).result
    return CollectionUtils.isEmpty(result) ? null : result.get(0)
}

String firstNonBlank(Object... values) {
    for (Object value : values) {
        if (value != null && StringUtils.isNotBlank(value.toString())) {
            return value.toString()
        }
    }
    return ""
}
