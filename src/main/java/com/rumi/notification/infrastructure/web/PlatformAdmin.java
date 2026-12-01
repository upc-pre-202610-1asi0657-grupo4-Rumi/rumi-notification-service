package com.rumi.notification.infrastructure.web;

import java.util.UUID;

/**
 * A PLATFORM_ADMIN of Rumi, from the headers of the gateway (T10e). The gateway already keeps the platform SMS for
 * that role; this service checks it again (defence in depth): no identity is 401, any other role is 403.
 */
record PlatformAdmin(UUID userId) {

    static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

    static PlatformAdmin from(String userIdHeader, String roleHeader) {
        if (userIdHeader == null || userIdHeader.isBlank() || roleHeader == null || roleHeader.isBlank()) {
            throw new MissingGatewayIdentityException();
        }
        UUID userId;
        try {
            userId = UUID.fromString(userIdHeader.trim());
        } catch (IllegalArgumentException malformed) {
            throw new MissingGatewayIdentityException();
        }
        if (!PLATFORM_ADMIN.equals(roleHeader.trim())) {
            throw new PlatformAccessDeniedException("Only an Admin Rumi sends platform SMS");
        }
        return new PlatformAdmin(userId);
    }
}
