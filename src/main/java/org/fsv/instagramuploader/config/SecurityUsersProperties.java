package org.fsv.instagramuploader.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties("app.security")
public record SecurityUsersProperties(Map<String, Account> users) {

    public SecurityUsersProperties {
        users = users == null ? Map.of() : Map.copyOf(users);
    }

    @Override
    public Map<String, Account> users() {
        return Map.copyOf(users);
    }

    public record Account(String password, String role) {
    }
}
