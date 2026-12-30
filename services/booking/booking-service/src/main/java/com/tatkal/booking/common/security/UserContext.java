package com.tatkal.booking.common.security;

import com.tatkal.booking.common.error.ApiException;
import com.tatkal.booking.common.error.ErrorCode;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Helper for reading the authenticated caller attached by GatewayHeaderFilter.
 */
public final class UserContext {

    public static final String REQUEST_ATTRIBUTE = "tatkal.authenticatedUser";

    private UserContext() {
    }

    public static AuthenticatedUser requireUser(HttpServletRequest request) {
        Object attr = request.getAttribute(REQUEST_ATTRIBUTE);
        if (attr instanceof AuthenticatedUser user) {
            return user;
        }
        throw new ApiException(ErrorCode.FORBIDDEN, "Missing authenticated user context");
    }
}
