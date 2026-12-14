package com.automationhub.config;

import com.automationhub.automation.run.TestRun;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class UatCredentialResolver {

    private final UatProperties uatProperties;

    public UatCredentialResolver(UatProperties uatProperties) {
        this.uatProperties = uatProperties;
    }

    public String httpBasicUser(TestRun run) {
        return first(
                run != null ? run.getHttpBasicUser() : null,
                uatProperties.getStorefront().getHttpBasicUser(),
                uatProperties.getStorefront().getUsername()
        );
    }

    public String httpBasicPassword(TestRun run) {
        return first(
                run != null ? run.getHttpBasicPassword() : null,
                uatProperties.getStorefront().getHttpBasicPassword(),
                uatProperties.getStorefront().getPassword()
        );
    }

    public String storefrontUser(TestRun run) {
        return first(
                run != null ? run.getStorefrontUsername() : null,
                uatProperties.getStorefront().getUsername()
        );
    }

    public String storefrontPassword(TestRun run) {
        return first(
                run != null ? run.getStorefrontPassword() : null,
                uatProperties.getStorefront().getPassword()
        );
    }

    public String hacUser(TestRun run) {
        return first(
                run != null ? run.getHacUsername() : null,
                uatProperties.getHac().getUsername()
        );
    }

    public String hacPassword(TestRun run) {
        return first(
                run != null ? run.getHacPassword() : null,
                uatProperties.getHac().getPassword()
        );
    }

    public String backofficeUser(TestRun run) {
        return first(
                run != null ? run.getBackofficeUsername() : null,
                uatProperties.getBackoffice().getUsername()
        );
    }

    public String backofficePassword(TestRun run) {
        return first(
                run != null ? run.getBackofficePassword() : null,
                uatProperties.getBackoffice().getPassword()
        );
    }

    public String makerUser(String override) {
        return first(override, uatProperties.getBackoffice().getMakerUsername(), "emp.promomaker");
    }

    public String makerPassword(String user, String override) {
        return first(override, uatProperties.getBackoffice().getMakerPassword(), impexPassword(user));
    }

    public String ownerUser(String override) {
        return first(override, uatProperties.getBackoffice().getOwnerUsername(), "emp.promoowner");
    }

    public String ownerPassword(String user, String override) {
        return first(override, uatProperties.getBackoffice().getOwnerPassword(), impexPassword(user));
    }

    /**
     * Local ImpEx users from promotion_approval_local_users.impex use password = uid.
     */
    public String impexPassword(String user) {
        if (StringUtils.hasText(user) && user.startsWith("emp.promo")) {
            return user;
        }
        return "";
    }

    private String first(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return "";
    }
}
