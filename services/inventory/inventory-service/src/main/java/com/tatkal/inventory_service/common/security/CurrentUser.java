package com.tatkal.inventory_service.common.security;

import java.util.Set;

public record CurrentUser(long userId, Set<String> roles) {
    public boolean isAdmin() { return roles.contains("ADMIN"); }
}