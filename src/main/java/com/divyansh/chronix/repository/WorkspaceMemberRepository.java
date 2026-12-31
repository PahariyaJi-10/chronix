package com.divyansh.chronix.repository;

import com.divyansh.chronix.entity.WorkspaceMember;
import com.divyansh.chronix.entity.WorkspaceRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WorkspaceMemberRepository
        extends JpaRepository<WorkspaceMember, Long> {

    Optional<WorkspaceMember> findByWorkspaceIdAndUserId(
            Long workspaceId, Long userId
    );

    List<WorkspaceMember> findByUserId(Long userId);

    long countByWorkspaceId(Long workspaceId);

    boolean existsByWorkspaceIdAndUserId(Long workspaceId, Long userId);

    boolean existsByWorkspaceIdAndUserIdAndRole(
            Long workspaceId, Long userId, WorkspaceRole role
    );
}