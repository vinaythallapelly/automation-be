package com.automationhub.commerce.rewards;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RewardsUserStore {

    private static final Path FILE = Paths.get("artifacts", "rewards-inspector", "users.json");
    private final ObjectMapper objectMapper;
    private final Object lock = new Object();

    public List<SavedUser> list() {
        synchronized (lock) {
            return new ArrayList<>(load());
        }
    }

    public SavedUser remember(String email, String ciamUid, String cardNumber) {
        if (!StringUtils.hasText(email) && !StringUtils.hasText(ciamUid) && !StringUtils.hasText(cardNumber)) {
            return null;
        }
        synchronized (lock) {
            List<SavedUser> users = load();
            SavedUser match = find(users, email, ciamUid, cardNumber);
            if (match == null) {
                match = new SavedUser();
                users.add(0, match);
            } else {
                users.remove(match);
                users.add(0, match);
            }
            if (StringUtils.hasText(email)) {
                match.setEmail(email.trim());
            }
            if (StringUtils.hasText(ciamUid)) {
                match.setCiamUid(ciamUid.trim());
            }
            if (StringUtils.hasText(cardNumber)) {
                match.setCardNumber(cardNumber.trim());
            }
            match.setUpdatedAt(Instant.now().toString());
            save(users);
            return match;
        }
    }

    public void delete(String key) {
        if (!StringUtils.hasText(key)) {
            return;
        }
        String needle = key.trim();
        synchronized (lock) {
            List<SavedUser> users = load();
            users.removeIf(user -> needle.equalsIgnoreCase(user.getEmail())
                    || needle.equalsIgnoreCase(user.getCiamUid())
                    || needle.equalsIgnoreCase(user.getCardNumber()));
            save(users);
        }
    }

    private SavedUser find(List<SavedUser> users, String email, String ciamUid, String cardNumber) {
        return users.stream().filter(user ->
                (StringUtils.hasText(ciamUid) && ciamUid.equalsIgnoreCase(user.getCiamUid()))
                        || (StringUtils.hasText(email) && email.equalsIgnoreCase(user.getEmail()))
                        || (StringUtils.hasText(cardNumber) && cardNumber.equalsIgnoreCase(user.getCardNumber()))
        ).findFirst().orElse(null);
    }

    private List<SavedUser> load() {
        try {
            if (Files.exists(FILE)) {
                List<SavedUser> users = objectMapper.readValue(FILE.toFile(), new TypeReference<>() { });
                return users == null ? new ArrayList<>() : users;
            }
        } catch (Exception ex) {
            log.warn("Could not read rewards inspector users: {}", ex.getMessage());
        }
        return new ArrayList<>();
    }

    private void save(List<SavedUser> users) {
        try {
            Files.createDirectories(FILE.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(FILE.toFile(), users);
        } catch (Exception ex) {
            log.warn("Could not write rewards inspector users: {}", ex.getMessage());
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SavedUser {
        private String email;
        private String ciamUid;
        private String cardNumber;
        private String updatedAt;
    }
}
