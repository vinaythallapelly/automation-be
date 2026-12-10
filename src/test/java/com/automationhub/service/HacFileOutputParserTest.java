package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HacFileOutputParserTest {

    private final HacFileOutputParser parser = new HacFileOutputParser();

    @Test
    void parseBlocksAndLocationOnly() {
        String output = """
                XML: s3://bucket/folder/order.xml
                ###BEGIN_FILE### kind=XML name=order.xml s3=s3://bucket/folder/order.xml truncated=false bytes=13
                <xml>ok</xml>
                ###END_FILE###
                SALES CDI: s3://bucket/cdi.csv
                ###BEGIN_FILE### kind=SALES_CDI name=sales.csv s3=s3://bucket/cdi.csv truncated=true bytes=10
                header,row
                ###END_FILE###
                TXT: s3://bucket/missing.txt
                """;
        List<HacFilePayload> files = parser.parse(output);
        assertEquals(3, files.size());
        assertEquals("XML", files.get(0).getKind());
        assertEquals("<xml>ok</xml>", files.get(0).getContent());
        assertFalse(files.get(0).isTruncated());
        assertEquals("SALES_CDI", files.get(1).getKind());
        assertTrue(files.get(1).isTruncated());
        assertEquals("header,row", files.get(1).getContent());
        assertEquals("TXT", files.get(2).getKind());
        assertEquals("missing.txt", files.get(2).getName());
        assertTrue(files.get(2).getContent() == null || files.get(2).getContent().isBlank());
        assertEquals("bucket", files.get(0).getS3Bucket());
        assertEquals("folder", files.get(0).getS3Folder());
        assertEquals("folder/order.xml", files.get(0).getS3Key());
    }

    @Test
    void parsesLiveS3LocationFromEnvConfig() {
        String output = """
                XML: s3://uat-lms/xml/shop1/order.xml
                ###S3_LOCATION### kind=XML s3=s3://uat-lms/xml/shop1/order.xml bucket=uat-lms folder=xml/shop1 key=xml/shop1/order.xml endpoint=s3.ap-southeast-1.amazonaws.com file=order.xml
                ###BEGIN_FILE### kind=XML name=order.xml s3=s3://uat-lms/xml/shop1/order.xml bucket=uat-lms folder=xml/shop1 key=xml/shop1/order.xml endpoint=s3.ap-southeast-1.amazonaws.com truncated=false bytes=11
                <Sale/>ok
                ###END_FILE###
                """;
        List<HacFilePayload> files = parser.parse(output);
        assertEquals(1, files.size());
        assertEquals("uat-lms", files.get(0).getS3Bucket());
        assertEquals("xml/shop1", files.get(0).getS3Folder());
        assertEquals("xml/shop1/order.xml", files.get(0).getS3Key());
        assertEquals("s3.ap-southeast-1.amazonaws.com", files.get(0).getS3Endpoint());
    }

    @Test
    void longWrappedHeaderDoesNotSwallowLaterFiles() {
        String output = """
                ###BEGIN_FILE### kind=REFUND_XML name=SALES_mnhbgtfyuiiiiiiiiiiiiiiiiiiiiiiiii
                iiiiiii.txt s3=s3://bucket/sales.xml truncated=false bytes=11
                <Sale/>ok
                ###END_FILE###
                ###BEGIN_FILE### kind=TXT name=SALES_short.txt s3=s3://bucket/sales.txt truncated=false bytes=9
                SALE|abc
                ###END_FILE###
                ###BEGIN_FILE### kind=SALES_CDI name=CDI_TSC_ETL_SALES.csv s3=s3://bucket/cdi.csv truncated=false bytes=10
                a,b
                1,2
                ###END_FILE###
                """;
        List<HacFilePayload> files = parser.parse(output);
        assertEquals(3, files.size());
        assertEquals("REFUND_XML", files.get(0).getKind());
        assertEquals("<Sale/>ok", files.get(0).getContent().trim());
        assertFalse(files.get(0).getName().contains("SALE|"));
        assertEquals("TXT", files.get(1).getKind());
        assertEquals("SALE|abc", files.get(1).getContent().trim());
        assertEquals("SALES_CDI", files.get(2).getKind());
    }

    @Test
    void parsesMasterAndMerchantSalesCsv() {
        String output = """
                MASTER SALES: generated://master_sales_report/C1.csv
                ###BEGIN_FILE### kind=MASTER_SALES name=MasterSalesReport.csv s3=generated://master_sales_report/C1.csv truncated=false bytes=20
                Order Number,Gross Amount
                CE1,10.00
                ###END_FILE###
                MERCHANT SALES: generated://merchant_master_sales_report/C1.csv
                ###BEGIN_FILE### kind=MERCHANT_SALES name=MerchantSalesReport.csv s3=generated://merchant_master_sales_report/C1.csv truncated=false bytes=11
                Order Number
                CE1
                ###END_FILE###
                """;
        List<HacFilePayload> files = parser.parse(output);
        assertEquals(2, files.size());
        assertEquals("MASTER_SALES", files.get(0).getKind());
        assertEquals("MasterSalesReport.csv", files.get(0).getName());
        assertTrue(files.get(0).getContent().contains("Gross Amount"));
        assertEquals("generated://master_sales_report/C1.csv", files.get(0).getS3());
        assertEquals("MERCHANT_SALES", files.get(1).getKind());
        assertTrue(files.get(1).getContent().contains("CE1"));
    }

    @Test
    void keepsSpacesInSalesTxtNameInsteadOfCommaOrUnderscore() {
        String output = """
                TXT: s3://s3-lms-test/lms/sales_txt/2027/SALES_VPN%20store%20data%20123_888_9037_2611251752.txt
                ###S3_LOCATION### kind=TXT s3=s3://s3-lms-test/lms/sales_txt/2027/SALES_VPN%20store%20data%20123_888_9037_2611251752.txt bucket=s3-lms-test folder=lms/sales_txt/2027 key=lms/sales_txt/2027/SALES_VPN%20store%20data%20123_888_9037_2611251752.txt file=SALES_VPN%20store%20data%20123_888_9037_2611251752.txt
                ###BEGIN_FILE### kind=TXT name=SALES_VPN%20store%20data%20123_888_9037_2611251752.txt s3=s3://s3-lms-test/lms/sales_txt/2027/SALES_VPN%20store%20data%20123_888_9037_2611251752.txt file=SALES_VPN%20store%20data%20123_888_9037_2611251752.txt truncated=false bytes=4
                1|ok
                ###END_FILE###
                """;
        HacFilePayload file = parser.parse(output).get(0);
        assertEquals("SALES_VPN store data 123_888_9037_2611251752.txt", file.getName());
        assertEquals("lms/sales_txt/2027/SALES_VPN store data 123_888_9037_2611251752.txt", file.getS3Key());
        assertEquals("lms/sales_txt/2027", file.getS3Folder());
        assertFalse(file.getName().contains(","));
        assertFalse(file.getS3Key().contains(","));
    }

    @Test
    void restoresLegacyCommaAndUnderscoreMarkers() {
        assertEquals(
                "SALES_VPN store data 123_888_9037_2611251752.txt",
                HacFileOutputParser.decodeAttr("SALES_VPN,store,data,123_888_9037_2611251752.txt"));
        assertEquals(
                "SALES_VPN store data 123_888_9037_2611251752.txt",
                HacFileOutputParser.decodeAttr("SALES_VPN_store_data_123_888_9037_2611251752.txt"));
        assertEquals(
                "lms/sales_txt/2027/SALES_VPN store data 123.txt",
                HacFileOutputParser.decodeAttr("lms/sales_txt/2027/SALES_VPN,store,data,123.txt"));
    }
}
