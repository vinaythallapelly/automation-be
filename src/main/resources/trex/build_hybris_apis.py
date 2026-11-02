#!/usr/bin/env python3
"""One-shot generator for hybris-integration-apis.json. Not used at runtime."""
import json
from pathlib import Path

OPS = []

def add(code, name, query, body, description):
    OPS.append({
        "id": code,
        "name": name,
        "query": query.strip(),
        "body": body.strip(),
        "description": description,
        "builtIn": True,
    })

add("ListDocsByOrderIdAPI", "List documents by order id",
    r'''{"query": "query MyQuery { ecsIntegrationsGetDocuments(queryStringParameters: \"{\\\"orderIds\\\":\\\"%s\\\"}\") { code data { documentId orderId fileName uploadDate typeCode file } message }}"}''',
    '{"orderIds":""}',
    "Direct TREX GraphQL. HAC is only used for x-api-key.")

add("DeleteDocByIdAPI", "Delete document by id",
    r'''{"query": "mutation MyMutation { ecsIntegrationsDeleteDocument(queryStringParameters: \"{\\\"orderId\\\":\\\"%s\\\",\\\"documentId\\\":\\\"%s\\\"}\") { code data message }}"}''',
    '{"orderId":"","documentId":""}',
    "Hybris DeleteDocByIdAPI.")

add("InitiateRefundAPI", "Initiate refund",
    r'''{"query": "mutation MyMutation { ecsIntegrationsCreateRefund(body: %s) { code data { refunds { id amount quantity shippingAmount orderLineId reasonCode currencyIsoCode } } message }}"}''',
    '''{\n  "refunds": [\n    {\n      "orderLineId": "",\n      "amount": 0,\n      "quantity": 1,\n      "shippingAmount": 0,\n      "reasonCode": "34",\n      "currencyIsoCode": "SGD"\n    }\n  ]\n}''',
    "Hybris InitiateRefundAPI. orderLineId must be the TREX line id (…-A-1).")

add("InitiateCancelAPI", "Initiate cancel",
    r'''{"query": "mutation MyMutation { ecsIntegrationsCreateCancellation(body: %s) { code data { cancellations { id amount quantity shippingAmount orderLineId reasonCode currencyIsoCode } } message }}"}''',
    '''{\n  "cancellations": [\n    {\n      "orderLineId": "",\n      "amount": 0,\n      "quantity": 1,\n      "shippingAmount": 0,\n      "reasonCode": "34",\n      "currencyIsoCode": "SGD"\n    }\n  ]\n}''',
    "Hybris InitiateCancelAPI.")

add("TrexValidateOffersAPI", "Validate offers",
    r'''{"query": "query MyQuery { ecsIntegrationsValidateOffers(queryStringParameters: \"{\\\"offerIds\\\":\\\"%s\\\"}\") { code data message }}"}''',
    '{"offerIds":""}',
    "Hybris TrexValidateOffersAPI.")

add("ConfirmOrderRefund", "Confirm order refund",
    r'''{"query": "mutation MyMutation { ecsIntegrationsRefundConfirm(body: %s) { code data message }}"}''',
    '{"refundId":""}',
    "Hybris ConfirmOrderRefund.")

add("Trex_Update_Order_Status", "Update order status",
    r'''{"query": "mutation MyMutation { ecsIntegrationsOrderIdStatus(pathParameters: %s) { code message }}"}''',
    '{"orderId":"","status":""}',
    "Hybris Trex_Update_Order_Status.")

add("Trex_Update_Order_Document", "Update order document",
    r'''{"query": "mutation MyMutation { ecsIntegrationsDocument(body: %s){ code message }}"}''',
    '{}',
    "Hybris Trex_Update_Order_Document.")

add("Trex_Order_tracking_Info", "Update tracking info",
    r'''{"query": "mutation MyMutation { ecsIntegrationsUpdateTrackingInfo(body: %s) { code message }}"}''',
    '{}',
    "Hybris Trex_Order_tracking_Info.")

add("Trex_Accept_Payment", "Accept payment",
    r'''{"query": "mutation MyMutation { ecsIntegrationsAcceptPayment(body: %s) { code message }}"}''',
    '{}',
    "Hybris Trex_Accept_Payment.")

add("Trex_Accept_Order", "Accept order",
    r'''{"query": "mutation MyMutation { ecsIntegrationsAcceptOrder(body: %s) { code message }}"}''',
    '{}',
    "Hybris Trex_Accept_Order.")

add("trexProductSynchroAPI", "Product sync SAP flag",
    r'''{"query": "mutation MyMutation { ecsUpdateSyncSAP(body: \"{\\\"name\\\":\\\"productMPSync\\\",\\\"value\\\":\\\"%s\\\"}\") { code data message }}"}''',
    '{"value":"true"}',
    "Hybris trexProductSynchroAPI.")

add("getAllCatalogDataAPI", "Get all catalog data",
    r'''{"query": "query MyQuery { ecsIntegrationsCategoryCodes(queryStringParameters: \"{}\") { code data { categoryCodes attributeCodes { code hierarchyCode } valueCodes { valueCode itemsCode } } message }}"}''',
    '',
    "Hybris getAllCatalogDataAPI. No %s.")

add("exportReportApi", "Export error report",
    r'''{"query": "query MyQuery { ecsIntegrationsGetErrorReport(queryStringParameters: \"{\\\"reportType\\\":\\\"%s\\\",\\\"reportId\\\":\\\"%s\\\"}\") { code data message }}"}''',
    '{"reportType":"","reportId":""}',
    "Hybris exportReportApi.")

add("exportStatusApi", "Export report status",
    r'''{"query": "query MyQuery { ecsGetReportModel(body: \"{\\\"name\\\":\\\"%s\\\",\\\"value\\\":\\\"%s\\\"}\") { code data { ... on CatalogReport { reportUUID trexReportName attributeCSV attributeErrorReportUrl attributeImportStatus categoryCSV categoryErrorReportUrl categoryImportStatus creationDate failedReport hasErrorReport lastModifiedDate valueCSV valueErrorReportUrl valueImportStatus } ... on ProductReport { reportUUID trexReportName creationDate errorRecords errorReport lastModifiedDate processedRecords reportStatus totalRecords updateData } } message }}"}''',
    '{"name":"","value":""}',
    "Hybris exportStatusApi.")

add("DownloadProductFileAPI", "Download product file",
    r'''{"query": "query MyQuery { ecsProductExport(body: \"{\\\"updatedSince\\\":\\\"%s\\\",\\\"merchantIds\\\":[%s]}\") { code data message }}"}''',
    '{"updatedSince":"2020-01-01T00:00:00","merchantIds":""}',
    "Hybris DownloadProductFileAPI.")

add("TrexOffersImportAPI", "Offers import / export",
    r'''{"query": "query MyQuery { ecsOfferExport(body: \"{\\\"updatedSince\\\":\\\"%s\\\",\\\"merchantIds\\\":[%s]}\") { code data message }}"}''',
    '{"updatedSince":"2020-01-01T00:00:00","merchantIds":""}',
    "Hybris TrexOffersImportAPI.")

add("sendAllCatalogCsvAPI", "Send all catalog CSV",
    r'''{"query": "mutation MyMutation { ecsChabMigration(%s) { code data message }}"}''',
    '{}',
    "Hybris sendAllCatalogCsvAPI.")

add("TrexECSKUOffersUpdateAPI", "EC SKU offers update",
    r'''{"query": "mutation MyMutation { ecsIntegrationsSaveEcSku(body: %s) { code message data }}"}''',
    '{}',
    "Hybris TrexECSKUOffersUpdateAPI.")

add("TrexECSKUOffersExportReportAPI", "EC SKU error file",
    r'''{"query": "query MyQuery { ecsIntegrationsGetEcSkuErrorFile(queryStringParameters: \"{\\\"importId\\\":\\\"%s\\\"}\") { code message data }}"}''',
    '{"importId":""}',
    "Hybris TrexECSKUOffersExportReportAPI.")

add("TrexECSKUOffersExportResultAPI", "EC SKU import result",
    r'''{"query": "query MyQuery { ecsIntegrationsGetEcSku(queryStringParameters: \"{\\\"importId\\\":\\\"%s\\\"}\") { code message data { importId dateCreated errorReport merchantId uploadedS3Url linesInError linesInPending linesInSuccess linesRead offerDeleted offerInserted offerUpdated lastModifiedDate status } }}"}''',
    '{"importId":""}',
    "Hybris TrexECSKUOffersExportResultAPI.")

add("OCR_VERIFICATION_API", "OCR boarding pass",
    r'''{"query": "mutation MyMutation { ecsSubmitBoardingPass(body: %s) { code message data }}"}''',
    '{}',
    "Hybris OCR_VERIFICATION_API.")

add("MerchantAPI", "Merchant / shop export",
    r'''{"query": "query MyQuery { ecsIntegrationsShopExport(body: \"{\\\"updatedSince\\\":\\\"%s\\\",\\\"page\\\":%s,\\\"pageSize\\\":%s,\\\"merchantIds\\\":[%s]}\") { page pageSize total code data { appRefNum approvalCount approvalDelay approvalRate bankAccOwnerName bankAccountNumber bankAdditionalAddress bankApproved bankCode bankDetailsAttachment bankName banner beneficiaryBankSwiftBIC branchCode channels closedFrom closedTo companyName contactInformation { country department email firstname fax lastname line1 phone1 phone2 postalcode title town url } currency customerId dropshipType dutyFreeTenant email evaluationCount financeEmail foreignBankAccount freeShipping frontendDisplayName fulfilmentModes fullfillmtAddr ghr grade gstRegistered gstRegistrationNumber hasShippingFeesToCAG id identificationNumber immunityDate internalId jewelTenant liquidMID lmsTenantNo logo merchantLeadTime name nonOperatingEndDay nonOperatingEndTime nonOperatingHoursEnable nonOperatingStartDay nonOperatingStartTime oddEligible offersCount oprContactNum opsNewEmailList orderNewMailingList ordersCount paidBalance payableBalance paymentBlocked paymentCurrency pendingBalance phNonOperatingHoursEnable pickupAddress { country department email fax firstname lastname line1 line2 phone2 postalcode title town url } pickupSlotEndTime pickupSlotStartTime premium premiumState productNewMailingList professional registrationDate reportName returnPolicy shipmentType shippingCountry shopLogoMedia state subMid2c2p suspendDate suspendReason taNumber tenancyEndDate tenancyStartDate trexSuspended vatNumber paynowProxyUenNumber paynowSuffix disbursementMethod lmsPosFolder } message }}"}''',
    '{"updatedSince":"2020-01-01T00:00:00","page":1,"pageSize":10,"merchantIds":""}',
    "Hybris MerchantAPI.")

# Giant order payloads — same GraphQL as Hybris impex.
ORDERS_FIELDS = '''id commercialId createdDate lastUpdatedDate acceptanceDecisionDate price totalPrice totalCommission fullyRefunded paymentType hasInvoice hasIncident hasCustomerMessage leadtimeToShip shippingDeadline currencyIsoCode contactNo customerEmail customerName customerType departureDateTime isGhr lmsReceiptNumber nationality orderType passportNo promotionDiscountAmount paymentWorkflow paymentDuration customerDebitedDate quoteId transactionDate transactionNumber fulfillment canShopShip orderTaxMode customerDirectlyPaysSeller shopId shopName canEvaluate canCancel evaluationGrade imprintNumber waitingTaxConfirmation commissionable shippingRequired arrivalCustomerCollected numberOfBoxes pickUpDate orderRemarks orderRemarksForReceipt promotionCode discountAmount flightDateTime flightNumber destination terminal plannedDispatchedDateTime deliveryRemTime pickedUpByCourier deliveredByCourier processingSubStore channel { code label } customer { id civility firstname lastname organization email accountingContact { id civility firstname lastname locale email } billingAddress { civility firstname lastname street1 street2 complementary zipCode city country countryIsoCode company state phone phoneSecondary } deliveryContact { id civility firstname lastname locale email } shippingAddress { civility firstname lastname street1 street2 complementary zipCode city country countryIsoCode company state phone phoneSecondary } } invoiceDetails { documentDetails { format } paymentTerms { days type } } orderLines { id index quantity priceAdditionalInfo originUnitPrice price shippingPrice totalPrice canRefund lagItem pluCode canOpenIncident taxRecalculationRequired cancellations { id amount shippingAmount commissionAmount commissionTotalAmount reasonCode createdDate quantity commissionTaxes { amount code } shippingTaxes { amount code originUnitAmount } taxes { amount code originUnitAmount } } history { createdDate lastUpdatedDate debitedDate shippedDate receivedDate } offer { id stateCode sku description price product { sku title description brand category { code label } media { mediaUrl type mimeType } } } productMedias { mediaUrl type mimeType } promotions { id deducedAmount offeredQuantity apportioned configuration { type internalDescription percentageOff amountOff freeItemsQuantity } } refunds { id amount shippingAmount commissionAmount commissionTaxAmount commissionTotalAmount reasonCode createdDate refundState transactionDate transactionNumber quantity commissionTaxes { amount code } shippingTaxes { amount code originUnitAmount } taxes { amount code originUnitAmount } } shippingTaxes { amount code originUnitAmount } state { state reason { code label } } status { state reason { code label } } taxes { amount code originUnitAmount } } promotions { totalDeducedAmount appliedPromotions { id deducedAmount offeredQuantity apportioned configuration { type internalDescription percentageOff amountOff freeItemsQuantity } } } references { orderReferenceForCustomer orderReferenceForSeller } shipping { price carrier carrierCode trackingNumber trackingUrl pudoId type { code label } zone { code label } } state { state reason { code label } } status { state reason { code label } }'''

CREATE_FIELDS = ORDERS_FIELDS.replace(" shippingRequired arrivalCustomerCollected numberOfBoxes pickUpDate orderRemarks orderRemarksForReceipt promotionCode discountAmount flightDateTime flightNumber destination terminal plannedDispatchedDateTime deliveryRemTime pickedUpByCourier deliveredByCourier processingSubStore", "")

GET_ALL_FIELDS = ORDERS_FIELDS.replace("refunds { id amount", "refunds { id cancelledSource amount")

add("TrexOrdersForIdsAPI", "Orders by order ids",
    '{"query": "query MyQuery { ecsIntegrationsGetOrdersByOrderIds(queryStringParameters: \\"{\\\\\\"orderIds\\\\\\": \\\\\\"%s\\\\\\"}\\") { code data { ' + ORDERS_FIELDS + ' } message page pageSize total }}"}',
    '{"orderIds":""}',
    "Hybris TrexOrdersForIdsAPI.")

add("Trex_Create_Order", "Create order",
    '{"query": "mutation MyMutation { ecsIntegrationsCreateOrder(body: %s) { code message data { ' + CREATE_FIELDS + ' } }}"}',
    '{}',
    "Hybris Trex_Create_Order.")

add("Trex_Get_All_Orders", "Get all orders",
    '{"query": "query MyQuery { ecsIntegrationsGetAllOrders(body: %s) { lastEvaluatedKey pageSize code message data { ' + GET_ALL_FIELDS + ' } }}"}',
    '{"pageSize":10}',
    "Hybris Trex_Get_All_Orders.")

out = Path(__file__).with_name("hybris-integration-apis.json")
out.write_text(json.dumps({"version": 2, "operations": OPS}, indent=2), encoding="utf-8")
print(f"wrote {out} ops={len(OPS)}")