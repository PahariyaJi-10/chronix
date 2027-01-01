package com.divyansh.chronix.service.auth;

import com.divyansh.chronix.dto.auth.AuthResponse;
import com.divyansh.chronix.dto.auth.LoginRequest;
import com.divyansh.chronix.dto.auth.RegisterRequest;
import com.divyansh.chronix.dto.auth.RegisterResponse;
import com.divyansh.chronix.entity.AppUser;
import com.divyansh.chronix.entity.Workspace;
import com.divyansh.chronix.entity.WorkspaceMember;
import com.divyansh.chronix.entity.WorkspaceRole;
import com.divyansh.chronix.repository.AppUserRepository;
import com.divyansh.chronix.repository.WorkspaceMemberRepository;
import com.divyansh.chronix.repository.WorkspaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final long expirationSeconds;

    public AuthService(
            AppUserRepository appUserRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMemberRepository workspaceMemberRepository,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            @Value("${chronix.security.jwt.expiration-seconds:3600}")
            long expirationSeconds
    ) {
        this.appUserRepository = appUserRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMemberRepository = workspaceMemberRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.expirationSeconds = expirationSeconds;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {

        String email = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        if (appUserRepository.existsByEmailIgnoreCase(email)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "An account with this email already exists"
            );
        }

        AppUser user = new AppUser();
        user.setEmail(email);
        user.setDisplayName(request.displayName().trim());
        user.setPasswordHash(
                passwordEncoder.encode(request.password())
        );
        user.setEnabled(true);

        Instant now = Instant.now();
        user.setCreatedAt(
                java.time.LocalDateTime.ofInstant(
                        now, java.time.ZoneOffset.UTC
                )
        );
        user.setUpdatedAt(
                java.time.LocalDateTime.ofInstant(
                        now, java.time.ZoneOffset.UTC
                )
        );

        user = appUserRepository.save(user);

        Workspace workspace = new Workspace();
        workspace.setSlug("ws-" + UUID.randomUUID());
        workspace.setName(user.getDisplayName() + "'s Workspace");
        workspace.setSystemWorkspace(false);
        workspace.setCreatedAt(
                java.time.LocalDateTime.ofInstant(
                        now, java.time.ZoneOffset.UTC
                )
        );

        workspace = workspaceRepository.save(workspace);

        WorkspaceMember member = new WorkspaceMember();
        member.setUser(user);
        member.setWorkspace(workspace);
        member.setRole(WorkspaceRole.OWNER);
        member.setJoinedAt(
                java.time.LocalDateTime.ofInstant(
                        now, java.time.ZoneOffset.UTC
                )
        );

        workspaceMemberRepository.save(member);

        return new RegisterResponse(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                workspace.getId(),
                workspace.getName(),
                WorkspaceRole.OWNER.name()
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {

        String email = request.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        AppUser user = appUserRepository
                .findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Invalid email or password"
                ));

        if (!user.isEnabled()
                || !passwordEncoder.matches(
                        request.password(),
                        user.getPasswordHash()
                )) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid email or password"
            );
        }

        List<WorkspaceMember> memberships =
                workspaceMemberRepository.findByUserId(user.getId());

        if (memberships.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "This account does not belong to a workspace"
            );
        }

        WorkspaceMember membership = memberships.get(0);

        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(expirationSeconds);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("chronix")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(user.getEmail())
                .claim("userId", user.getId())
                .claim("email", user.getEmail())
                .build();

        JwsHeader header = JwsHeader
                .with(MacAlgorithm.HS256)
                .build();

        String token = jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();

        Workspace workspace = membership.getWorkspace();

        return new AuthResponse(
                token,
                "Bearer",
                expirationSeconds,
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                workspace.getId(),
                workspace.getName(),
                membership.getRole().name()
        );
    }
}