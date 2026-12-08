package com.tatkal.inventory_service.common.security;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

@Component
public class AccessGuard {

    /** For endpoints that need a logged-in user. The user ID comes ONLY from the header, never the body. */
    public CurrentUser requireUser() {
        HttpServletRequest request =
                ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        Object user = request.getAttribute(GatewayHeaderFilter.ATTR);
        if (user == null) {
            // Section 12 has no code for this case; reusing the auth-service code (confirm with your friend).
            throw new com.tatkal.inventory_service.common.exception.ApiException(HttpStatus.UNAUTHORIZED, "TOKEN_INVALID", "Authentication required");
        }
        return (CurrentUser) user;
    }

    public CurrentUser requireAdmin() {
        CurrentUser user = requireUser();
        if (!user.isAdmin()) {
            throw new com.tatkal.inventory_service.common.exception.ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have permission to access this resource");
        }
        return user;
    }
}