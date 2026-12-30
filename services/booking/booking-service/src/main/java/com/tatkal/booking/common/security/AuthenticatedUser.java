package com.tatkal.booking.common.security;

import java.util.Set;

/**
 * Immutable representation of the caller identity passed by the API Gateway.
 * This service trusts these headers because /api/** is reachable only through the gateway.
 */
public record AuthenticatedUser(
        String userId,
        Set<String> roles,
        String email) {

    public static final String ROLE_ADMIN = "ADMIN";

    public AuthenticatedUser {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }

    public boolean isAdmin() {
        return roles.contains(ROLE_ADMIN);
    }
}
