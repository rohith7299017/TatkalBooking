package com.tatkal.inventory.common.security;

import java.util.Set;

public record CurrentUser(String userId, Set<String> roles) {

    public static final String REQUEST_ATTRIBUTE = "com.tatkal.inventory.currentUser";

    public boolean hasRole(String role) {
        if (role == null || roles == null) {
            return false;
        }
        return roles.contains(role.toUpperCase());
    }
}
