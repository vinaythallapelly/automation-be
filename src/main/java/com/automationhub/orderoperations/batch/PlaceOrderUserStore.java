package com.automationhub.orderoperations.batch;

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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class PlaceOrderUserStore {

    private static final Path FILE = Paths.get("artifacts", "place-order", "users.json");
    private static final Map<String, String> SEED = new LinkedHashMap<>();

    static {
        SEED.put("v9vi99@gmail.com", "04Feb1998");
        SEED.put("thallapellyvinay2022@gmail.com", "05May1998");
        SEED.put("pandari@yopmail.com", "Vicky@118");
        SEED.put("ramu.konda@cjsstechnologies.com", "Ramu@9133");
    }

    private final ObjectMapper objectMapper;
    private final Object lock = new Object();

    public List<PublicUser> list() {
        synchronized (lock) {
            return load().stream().map(PublicUser::from).toList();
        }
    }

    public Optional<StoredUser> find(String email) {
        if (!StringUtils.hasText(email)) {
            return Optional.empty();
        }
        String key = email.trim().toLowerCase();
        synchronized (lock) {
            return load().stream()
                    .filter(user -> key.equalsIgnoreCase(user.getEmail()))
                    .findFirst();
        }
    }

    public PublicUser upsert(String email, String password, String accessToken) {
        if (!StringUtils.hasText(email)) {
            throw new IllegalArgumentException("Email is required");
        }
        synchronized (lock) {
            List<StoredUser> users = load();
            StoredUser match = users.stream()
                    .filter(user -> email.trim().equalsIgnoreCase(user.getEmail()))
                    .findFirst()
                    .orElse(null);
            if (match == null) {
                if (!StringUtils.hasText(password) && !StringUtils.hasText(accessToken)) {
                    throw new IllegalArgumentException("Password or OCC token is required for a new user");
                }
                match = new StoredUser();
                match.setEmail(email.trim());
                users.add(match);
            }
            if (StringUtils.hasText(password)) {
                match.setPassword(password);
            }
            if (accessToken != null) {
                match.setAccessToken(accessToken.trim());
            }
            save(users);
            return PublicUser.from(match);
        }
    }

    public void delete(String email) {
        if (!StringUtils.hasText(email)) {
            return;
        }
        synchronized (lock) {
            List<StoredUser> users = load();
            users.removeIf(user -> email.trim().equalsIgnoreCase(user.getEmail()));
            save(users);
        }
    }

    private List<StoredUser> load() {
        try {
            if (Files.exists(FILE)) {
                List<StoredUser> users = objectMapper.readValue(FILE.toFile(), new TypeReference<>() {
                });
                return seedMissing(users == null ? new ArrayList<>() : users);
            }
        } catch (Exception ex) {
            log.warn("Could not read place-order users: {}", ex.getMessage());
        }
        return seedMissing(new ArrayList<>());
    }

    private List<StoredUser> seedMissing(List<StoredUser> users) {
        boolean changed = false;
        for (Map.Entry<String, String> seed : SEED.entrySet()) {
            boolean present = users.stream().anyMatch(user -> seed.getKey().equalsIgnoreCase(user.getEmail()));
            if (present) {
                continue;
            }
            StoredUser user = new StoredUser();
            user.setEmail(seed.getKey());
            user.setPassword(seed.getValue());
            users.add(user);
            changed = true;
        }
        if (changed || !Files.exists(FILE)) {
            save(users);
        }
        return users;
    }

    private void save(List<StoredUser> users) {
        try {
            Files.createDirectories(FILE.getParent());
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(FILE.toFile(), users);
        } catch (Exception ex) {
            log.warn("Could not write place-order users: {}", ex.getMessage());
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StoredUser {
        private String email;
        private String password;
        private String accessToken;
    }

    @Getter
    @Setter
    public static class PublicUser {
        private String email;
        private boolean hasPassword;
        private boolean hasToken;

        static PublicUser from(StoredUser user) {
            PublicUser view = new PublicUser();
            view.setEmail(user.getEmail());
            view.setHasPassword(StringUtils.hasText(user.getPassword()));
            view.setHasToken(StringUtils.hasText(user.getAccessToken()));
            return view;
        }
    }
}
