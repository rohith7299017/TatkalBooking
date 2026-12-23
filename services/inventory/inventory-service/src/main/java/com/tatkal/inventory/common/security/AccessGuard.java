package com.tatkal.inventory.common.security;

import com.tatkal.inventory.common.exception.ApiException;
import com.tatkal.inventory.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;

public final class AccessGuard {

    private AccessGuard() {
    }

    public static CurrentUser requireUser(HttpServletRequest request) {
        Object attr = request.getAttribute(CurrentUser.REQUEST_ATTRIBUTE);
        if (attr instanceof CurrentUser user && user.userId() != null && !user.userId().isBlank()) {
            return user;
        }
        throw new ApiException(ErrorCode.FORBIDDEN, "Authentication required");
    }

    public static CurrentUser requireAdmin(HttpServletRequest request) {
        CurrentUser user = requireUser(request);
        if (!user.hasRole("ADMIN")) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Admin role is required");
        }
        return user;
    }
}
