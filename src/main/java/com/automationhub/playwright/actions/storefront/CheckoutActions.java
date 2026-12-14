package com.automationhub.playwright.actions.storefront;

import com.automationhub.commerce.bcrs.BcrsTestData;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Storefront checkout/payment from S3CodeMatcher (flight, home delivery, 2C2P OTP).
 */
@Component
public class CheckoutActions {

    public void loginShopper(Page page, BcrsTestData.Checkout checkout) {
        if (checkout == null || !StringUtils.hasText(checkout.getEmail())) {
            throw new RuntimeException("Shopper email missing in bcrs-uat2.json checkout config");
        }
        Locator myAccount = page.locator("[data-selenium-id='myaccount-userLogin-button']");
        myAccount.waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        myAccount.hover();
        Locator signIn = page.locator("[data-test-id='loginAndRegistration']");
        signIn.waitFor(new Locator.WaitForOptions().setTimeout(10_000));
        signIn.click();
        page.waitForURL(url -> url != null && url.contains("changiairport.com"),
                new Page.WaitForURLOptions().setTimeout(30_000));
        page.getByLabel("Email address").fill(checkout.getEmail());
        page.getByLabel("Password*").fill(checkout.getPassword());
        page.locator("input[type='submit'][value='Login']").click();
        page.locator("[data-selenium-id='myaccount-userLogin-button']")
                .waitFor(new Locator.WaitForOptions().setTimeout(50_000));
    }

    public void saveAndContinue(Page page) {
        Locator saveBtn = page.locator(
                "[data-test-id='user_details_form:submit'], [data-test-id='order_info:submit']").first();
        saveBtn.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(20_000));
        page.waitForCondition(saveBtn::isEnabled, new Page.WaitForConditionOptions().setTimeout(20_000));
        saveBtn.scrollIntoViewIfNeeded();
        saveBtn.click();
        page.waitForTimeout(800);
    }

    public void fillFlightDetails(Page page, BcrsTestData.Checkout checkout) {
        Locator dateInput = page.locator("input[aria-label='Date']");
        dateInput.scrollIntoViewIfNeeded();
        dateInput.click();
        int days = checkout.getDaysFromToday() > 0 ? checkout.getDaysFromToday() : 5;
        LocalDate target = LocalDate.now().plusDays(days);
        String ariaLabel = target.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH));
        Locator calendarDay = page.locator(
                "td[role='button'][aria-label='" + ariaLabel + "'][aria-disabled='false']");
        try {
            calendarDay.waitFor(new Locator.WaitForOptions().setTimeout(5_000));
        } catch (RuntimeException ignored) {
            page.locator("button[aria-label*='next' i], button[aria-label*='Next month' i]").first()
                    .click(new Locator.ClickOptions().setTimeout(3_000));
            calendarDay.waitFor(new Locator.WaitForOptions().setTimeout(8_000));
        }
        calendarDay.click();
        selectFlight(page, StringUtils.hasText(checkout.getFlightPrefix()) ? checkout.getFlightPrefix() : "TR");
        Locator confirm = page.locator("button:has-text('CONFIRM FLIGHT')").first();
        confirm.waitFor(new Locator.WaitForOptions().setTimeout(10_000));
        confirm.click();
    }

    public void selectDeliveryOption(Page page) {
        Locator deliveryCards = page.locator(
                "[data-test-id='delivery-mode-desktop']:visible, [data-test-id='delivery-mode-mobile']:visible");
        deliveryCards.first().waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        deliveryCards.first().scrollIntoViewIfNeeded();
        deliveryCards.first().click();
        Locator actionBtn = page.locator("button[data-test-id='saveButtonText']:visible");
        actionBtn.waitFor(new Locator.WaitForOptions().setTimeout(8_000));
        actionBtn.click();
        Locator modal = page.locator("[role='dialog']").filter(
                new Locator.FilterOptions().setHasText("Select Timeslot"));
        if (modal.count() > 0) {
            Locator slots = modal.locator("input[name='availableDates']");
            slots.first().waitFor(new Locator.WaitForOptions().setTimeout(10_000));
            slots.first().check();
            modal.locator("button[data-test-id='continue-Label']").click();
            modal.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN).setTimeout(10_000));
        }
    }

    public void addNewAddress(Page page, BcrsTestData.Checkout checkout) {
        page.locator("[data-test-id='new_address_dialog_disclosure']")
                .waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        page.locator("[data-test-id='new_address_dialog_disclosure']").click();
        page.locator("[data-test-id='new_address:first_name']").fill(checkout.getFirstName());
        page.locator("[data-test-id='new_address:last_name']").fill(checkout.getLastName());
        page.locator("[data-test-id='new_address:postalCode']").fill(checkout.getPostalCode());
        page.locator("[data-test-id='new_address:postalCode-search']").click();
        Locator addressLine1 = page.locator("[data-test-id='new_address:addressLine1']");
        try {
            page.waitForCondition(
                    () -> StringUtils.hasText(addressLine1.inputValue()),
                    new Page.WaitForConditionOptions().setTimeout(5_000));
        } catch (RuntimeException ignored) {
            page.locator("[data-test-id='new_address:block']").fill(checkout.getBlock());
            addressLine1.fill(checkout.getAddressLine1());
            page.locator("[data-test-id='new_address:addressLine2']").fill(checkout.getAddressLine2());
        }
        page.locator("[data-test-id='new_address:unit']").fill(checkout.getUnit());
        page.locator("[data-test-id='new_address:phone_number']").fill(checkout.getPhoneNumber());
        page.locator("[data-test-id='new_address:submit']").click();
        page.locator("[data-test-id='address_submit']").click();
    }

    public void completeCreditCardPayment(Page page, BcrsTestData.Checkout checkout) {
        page.locator("[data-test-id='payment_type:credit_card']")
                .waitFor(new Locator.WaitForOptions().setTimeout(20_000));
        page.locator("[data-test-id='payment_type:credit_card']").check();
        if (!payWithSavedCard(page, checkout)) {
            page.locator("[data-test-id='payment_type:new_credit_card']").click();
            page.locator("[data-test-id='payment-card-name']").fill(checkout.getCardName());
            page.locator("[data-test-id='new_credit_card:number']").fill(checkout.getCardNumber());
            Locator month = page.locator("[data-test-id='payment-card-month']");
            month.fill("3");
            month.press("Enter");
            Locator year = page.locator("[data-test-id='payment-card-year']");
            year.fill("9");
            year.press("Enter");
            page.locator("[data-test-id='payment-card-cvc']").fill(checkout.getCvc());
            Locator saveCard = page.locator("[data-test-id='checkout-payment-card-save']");
            if (saveCard.count() > 0 && !saveCard.isChecked()) {
                saveCard.check();
            }
        }
        Locator place = page.locator("button:has-text('PLACE ORDER')");
        place.waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        place.click();
    }

    /**
     * A later payment uses a card already saved on the customer when the storefront lists one.
     * The new-card form stays in use when no saved card is shown.
     */
    private boolean payWithSavedCard(Page page, BcrsTestData.Checkout checkout) {
        Locator savedCard = page.locator(
                "[data-test-id='payment_type:saved_credit_card'], [data-test-id^='saved_credit_card'], [data-test-id*='saved-card']");
        if (savedCard.count() == 0 || !savedCard.first().isVisible()) {
            return false;
        }
        savedCard.first().click();
        Locator cvc = page.locator("[data-test-id='payment-card-cvc'], [data-test-id*='saved'][data-test-id*='cvc']");
        if (cvc.count() > 0 && cvc.first().isVisible()) {
            cvc.first().fill(checkout.getCvc());
        }
        return true;
    }

    public void completeOtp(Page page, BcrsTestData.Checkout checkout) {
        Locator otpInput = page.locator("input[name='challengeDataEntry']");
        otpInput.waitFor(new Locator.WaitForOptions().setTimeout(60_000));
        otpInput.fill(StringUtils.hasText(checkout.getOtp()) ? checkout.getOtp() : "123456");
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Submit")).click();
    }

    public String waitForOrderConfirmation(Page page) {
        page.waitForURL(
                url -> url != null && (url.contains("/order-confirmation") || url.contains("/order-failed")),
                new Page.WaitForURLOptions().setTimeout(120_000));
        if (page.url().contains("/order-failed")) {
            throw new RuntimeException("Order failed page: " + page.url());
        }
        page.locator("text=Your Order Number:").waitFor(new Locator.WaitForOptions().setTimeout(30_000));
        return page.url();
    }

    private void selectFlight(Page page, String flightPrefix) {
        Locator flightInput = page.locator("input[data-test-id$='flight_number']");
        flightInput.waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        flightInput.click();
        flightInput.fill(flightPrefix);
        page.waitForTimeout(1_200);
        Locator option = page.locator("p:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile(flightPrefix + "\\d+")))
                .first();
        option.waitFor(new Locator.WaitForOptions().setTimeout(15_000));
        option.click();
        page.waitForFunction(
                "() => { const el = document.querySelector('input[data-test-id$=\"flight_number\"]'); return !!(el && el.value && el.value.length > 2); }");
    }
}
