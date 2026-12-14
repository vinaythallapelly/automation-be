package com.automationhub.commerce;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OccProductFallbackTest {

    @Test
    void detectsClassificationMappingFailure() {
        assertTrue(OccProductFallback.isClassificationMappingFailure(
                "400 { \"errors\" : [ { \"type\" : \"NullPointerError\" } ] }"));
        assertTrue(OccProductFallback.isClassificationMappingFailure(
                "400 { \"errors\" : [ { \"message\" : \"Cannot invoke ClassAttributeAssignmentModel.getClassificationClass()\", \"type\" : \"NullPointerError\" } ] }"));
        assertTrue(OccProductFallback.isClassificationMappingFailure(
                "400 { \"errors\" : [ { \"message\" : \"Cannot invoke \\\"de.hybris.platform.catalog.model.classification.ClassAttributeAssignmentModel.getClassificationClass()\\\" because the return value of \\\"de.hybris.platform.classification.features.Feature.getClassAttributeAssignment()\\\" is null\", \"t…"));
        assertFalse(OccProductFallback.isClassificationMappingFailure(
                "400 { \"errors\" : [ { \"message\" : \"Product with code 'mp00066164' not found!\", \"type\" : \"UnknownIdentifierError\" } ] }"));
        assertFalse(OccProductFallback.isClassificationMappingFailure(
                "400 { \"errors\" : [ { \"message\" : \"Cannot invoke ScheduledFlightModel.getFlightNumber() because source is null\", \"type\" : \"NullPointerError\" } ] }"));
    }

    @Test
    void extractsProductCodesFromImageUrls() {
        assertEquals(
                List.of("mp00066165"),
                OccProductFallback.productCodesInText(
                        "https://changiairport.scene7.com/is/image/changiairportstage/iDeal Of Swedenmp00066165mp00066165TEST_SHOPmaster1"));
        assertEquals(List.of(), OccProductFallback.productCodesInText(""));
    }
}
