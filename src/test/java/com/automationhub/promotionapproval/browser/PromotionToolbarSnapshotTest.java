package com.automationhub.promotionapproval.browser;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromotionToolbarSnapshotTest {

    @Test
    void makerCouponShowsSubmitHidesPublish() {
        PromotionToolbarSnapshot snap = PromotionToolbarSnapshot.from(
                "Save\nSubmit for approval\nUnpublish",
                "");
        assertTrue(snap.submitForApproval());
        assertFalse(snap.publish());
        assertFalse(snap.approveAndPublish());
        snap.expectMakerCoupon();
    }

    @Test
    void makerCouponFailsIfPublishIconPresent() {
        PromotionToolbarSnapshot snap = PromotionToolbarSnapshot.from(
                "Save\nSubmit for approval",
                "<img src='icons/publishrule.png'/>");
        assertThrows(RuntimeException.class, snap::expectMakerCoupon);
    }

    @Test
    void makerCouponlessShowsPublishNotSubmit() {
        PromotionToolbarSnapshot snap = PromotionToolbarSnapshot.from(
                "Save\nPublish\nClone",
                "title.rulecompilepromotionformoduleaction");
        snap.expectMakerCouponless();
    }

    @Test
    void ownerSubmittedShowsApproveNotSubmit() {
        PromotionToolbarSnapshot snap = PromotionToolbarSnapshot.from(
                "Refresh\nApprove and publish\nReject\nUnpublish",
                "");
        assertTrue(snap.approveAndPublish());
        assertFalse(snap.submitForApproval());
        snap.expectOwnerSubmitted();
    }

    @Test
    void approveAndPublishDoesNotCountAsPublishIcon() {
        PromotionToolbarSnapshot snap = PromotionToolbarSnapshot.from(
                "Approve & publish",
                "");
        assertTrue(snap.approveAndPublish());
        assertFalse(snap.publish());
    }
}
