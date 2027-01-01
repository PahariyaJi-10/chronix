package com.divyansh.chronix.dto.auth;

public record RegisterResponse(
        Long userId,
        String email,
        String displayName,
        Long workspaceId,
        String workspaceName,
        String role
) {
}