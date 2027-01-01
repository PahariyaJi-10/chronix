
package com.divyansh.chronix.dto.auth;

public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        Long userId,
        String email,
        String displayName,
        Long workspaceId,
        String workspaceName,
        String role
) {}