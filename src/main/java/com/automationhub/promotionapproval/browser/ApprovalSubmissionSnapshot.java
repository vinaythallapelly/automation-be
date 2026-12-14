package com.automationhub.promotionapproval.browser;

/**
 * Visible Approval-tab fields after Maker submit (ISCCR-23944 Req 5).
 */
public record ApprovalSubmissionSnapshot(
        String requestId,
        boolean submittedStatus,
        boolean makerPresent,
        boolean recipientPresent,
        String rawText
) {
    public String excerpt() {
        String body = rawText == null ? "" : rawText.replaceAll("\\s+", " ").trim();
        return body.substring(0, Math.min(body.length(), 800));
    }
}
