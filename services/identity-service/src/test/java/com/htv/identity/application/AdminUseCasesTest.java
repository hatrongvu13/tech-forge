package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.identity.application.dto.RoleView;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.application.usecase.ChangeUserRolesUseCase;
import com.htv.identity.application.usecase.CreateRoleUseCase;
import com.htv.identity.application.usecase.CreateUserUseCase;
import com.htv.identity.application.usecase.GetUserPermissionsUseCase;
import com.htv.identity.application.usecase.ManageUserRolesUseCase;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.model.audit.AuditLogEntity;
import com.htv.identity.domain.model.authorization.PermissionEntity;
import com.htv.identity.domain.model.authorization.RoleEntity;
import com.htv.identity.domain.model.authorization.RolePermissionEntity;
import com.htv.identity.domain.model.authorization.UserRoleAssignmentEntity;
import com.htv.identity.domain.model.identity.UserCredentialEntity;
import com.htv.identity.domain.model.identity.UserEntity;
import com.htv.identity.domain.repository.AuditLogRepository;
import com.htv.identity.domain.repository.CredentialRepository;
import com.htv.identity.domain.repository.PermissionCatalogRepository;
import com.htv.identity.domain.repository.PermissionQueryRepository;
import com.htv.identity.domain.repository.RolePermissionRepository;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import com.htv.shared.common.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/** Tạo người dùng, tạo role, gán/thu hồi role, và luật chống leo thang đặc quyền. Dùng mock, không cần DB. */
class AdminUseCasesTest {

    private final UUID caller = UUID.randomUUID();
    private final GetUserPermissionsUseCase callerPermissions = mock(GetUserPermissionsUseCase.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    private static ErrorCode codeOf(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
        throw new AssertionError("expected BusinessException");
    }

    // ============================================================= tạo người dùng

    private final UserRepository users = mock(UserRepository.class);
    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final PasswordHasher hasher = mock(PasswordHasher.class);
    private final CreateUserUseCase createUser = new CreateUserUseCase(users, credentials, audit, hasher);

    private CreateUserUseCase.Command user(String username, String password) {
        return new CreateUserUseCase.Command(username, password, "a@b.test", null, "Alice", false);
    }

    @Test
    void createsAUserWithAHashedPasswordAndNoRolesAndAuditsIt() {
        when(users.findByUsername("alice")).thenReturn(Optional.empty());
        when(users.save(any())).thenAnswer(i -> withId(i.getArgument(0)));
        when(hasher.hash("correct horse battery")).thenReturn("$2a$hash");

        UserView view = createUser.execute(caller, "10.0.0.1", user("  alice ", "correct horse battery"));

        assertThat(view.username()).isEqualTo("alice");
        assertThat(view.status()).isEqualTo("ACTIVE");
        ArgumentCaptor<UserCredentialEntity> credential = ArgumentCaptor.forClass(UserCredentialEntity.class);
        verify(credentials).save(credential.capture());
        assertThat(credential.getValue().getPasswordHash()).isEqualTo("$2a$hash").isNotEqualTo("correct horse battery");
        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit).save(log.capture());
        assertThat(log.getValue().getAction()).isEqualTo("USER_CREATED");
        assertThat(log.getValue().getUserId()).isEqualTo(caller);
        assertThat(view.toString()).doesNotContain("correct horse battery").doesNotContain("$2a$hash");
    }

    @Test
    void rejectsWeakPasswordsBeforeTouchingTheDatabase() {
        for (String bad : new String[] {null, "short", "elevenchars", "a".repeat(73)}) {
            assertThat(codeOf(() -> createUser.execute(caller, null, user("alice", bad))))
                    .isEqualTo(IdentityErrorCode.INVALID_PASSWORD);
        }
        assertThat(codeOf(() -> createUser.execute(caller, null, user("alicealicealice", "ALICEALICEALICE"))))
                .isEqualTo(IdentityErrorCode.INVALID_PASSWORD); // trùng tên đăng nhập, không phân biệt hoa thường
        verify(users, never()).save(any());
    }

    @Test
    void rejectsInvalidUsernames() {
        for (String bad : new String[] {null, "", "ab", "has space", "evil;drop", "x".repeat(101)}) {
            assertThat(codeOf(() -> createUser.execute(caller, null, user(bad, "correct horse battery"))))
                    .isEqualTo(CommonErrorCode.INVALID_REQUEST);
        }
    }

    @Test
    void duplicateUsernameOrAUniqueConstraintRaceIsAConflict() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(UserEntity.register("alice", null, null, null)));
        assertThat(codeOf(() -> createUser.execute(caller, null, user("alice", "correct horse battery"))))
                .isEqualTo(IdentityErrorCode.USER_ALREADY_EXISTS);

        when(users.findByUsername("bob")).thenReturn(Optional.empty());
        when(users.save(any())).thenThrow(new DataIntegrityViolationException("ux_iam_user_email"));
        assertThat(codeOf(() -> createUser.execute(caller, null, user("bob", "correct horse battery"))))
                .isEqualTo(IdentityErrorCode.USER_ALREADY_EXISTS);
        verify(credentials, never()).save(any());
    }

    // ============================================================= tạo role

    private final RoleRepository roles = mock(RoleRepository.class);
    private final RolePermissionRepository rolePermissions = mock(RolePermissionRepository.class);
    private final PermissionCatalogRepository catalog = mock(PermissionCatalogRepository.class);
    private final CreateRoleUseCase createRole = new CreateRoleUseCase(roles, rolePermissions, catalog, callerPermissions, audit);

    private PermissionEntity permission(String code, boolean active) {
        PermissionEntity p = withId(PermissionEntity.declare(code, null, "svc"));
        if (!active) {
            p.deactivate();
        }
        when(catalog.findByCode(code)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void createsARoleWithTheRequestedPermissions() {
        permission("order:read", true);
        when(callerPermissions.execute(caller)).thenReturn(Set.of("order:*"));
        when(roles.save(any())).thenAnswer(i -> withId(i.getArgument(0)));

        RoleView role = createRole.execute(caller, null,
                new CreateRoleUseCase.Command("ORDER_READER", "Order reader", "xem đơn", false, List.of("order:read", "order:read")));

        assertThat(role.code()).isEqualTo("ORDER_READER");
        assertThat(role.permissions()).containsExactly("order:read"); // trùng được gộp
        assertThat(role.systemRole()).isFalse();
        verify(rolePermissions).save(any(RolePermissionEntity.class));
    }

    @Test
    void aRoleWithNoPermissionsIsValid() {
        when(callerPermissions.execute(caller)).thenReturn(Set.of());
        when(roles.save(any())).thenAnswer(i -> withId(i.getArgument(0)));

        RoleView role = createRole.execute(caller, null, new CreateRoleUseCase.Command("NO_ACCESS", "No access", null, false, null));

        assertThat(role.permissions()).isEmpty();
        verify(rolePermissions, never()).save(any());
    }

    @Test
    void cannotPutPermissionsInARoleThatTheCallerDoesNotHold() {
        permission("order:read", true);
        permission("user:delete", true);
        when(callerPermissions.execute(caller)).thenReturn(Set.of("order:read"));

        assertThat(codeOf(() -> createRole.execute(caller, null,
                new CreateRoleUseCase.Command("POWER", "Power", null, false, List.of("order:read", "user:delete")))))
                .isEqualTo(IdentityErrorCode.PRIVILEGE_ESCALATION);
        verify(roles, never()).save(any());
    }

    @Test
    void unknownOrInactivePermissionsAndBadRoleCodesAreRejected() {
        permission("old:thing", false);
        when(catalog.findByCode("nope:x")).thenReturn(Optional.empty());

        assertThat(codeOf(() -> createRole.execute(caller, null,
                new CreateRoleUseCase.Command("OK_CODE", "n", null, false, List.of("old:thing"))))).isEqualTo(IdentityErrorCode.UNKNOWN_PERMISSION);
        assertThat(codeOf(() -> createRole.execute(caller, null,
                new CreateRoleUseCase.Command("OK_CODE", "n", null, false, List.of("nope:x"))))).isEqualTo(IdentityErrorCode.UNKNOWN_PERMISSION);
        for (String bad : new String[] {"lower", "1ABC", "A", "HAS SPACE", null}) {
            assertThat(codeOf(() -> createRole.execute(caller, null, new CreateRoleUseCase.Command(bad, "n", null, false, List.of()))))
                    .isEqualTo(CommonErrorCode.INVALID_REQUEST);
        }
        assertThat(codeOf(() -> createRole.execute(caller, null, new CreateRoleUseCase.Command("GOOD", " ", null, false, List.of()))))
                .isEqualTo(CommonErrorCode.INVALID_REQUEST);
    }

    @Test
    void duplicateRoleCodeIsAConflict() {
        when(callerPermissions.execute(caller)).thenReturn(Set.of());
        when(roles.existsByCode("DUP")).thenReturn(true);

        assertThat(codeOf(() -> createRole.execute(caller, null, new CreateRoleUseCase.Command("DUP", "n", null, false, List.of()))))
                .isEqualTo(IdentityErrorCode.ROLE_ALREADY_EXISTS);

        when(roles.existsByCode("RACE")).thenReturn(false);
        when(roles.save(any())).thenThrow(new DataIntegrityViolationException("ux_iam_role_code"));
        assertThat(codeOf(() -> createRole.execute(caller, null, new CreateRoleUseCase.Command("RACE", "n", null, false, List.of()))))
                .isEqualTo(IdentityErrorCode.ROLE_ALREADY_EXISTS);
    }

    // ============================================================= gán / thu hồi role

    private final UserRoleAssignmentRepository assignments = mock(UserRoleAssignmentRepository.class);
    private final PermissionQueryRepository queries = mock(PermissionQueryRepository.class);
    private final ChangeUserRolesUseCase changeRoles = mock(ChangeUserRolesUseCase.class);
    private final java.time.Clock clock = java.time.Clock.systemUTC();
    private final AdminGuard guard = new AdminGuard(users, queries, callerPermissions, clock);
    private final SuperAdminGuard superAdmins = new SuperAdminGuard(queries, clock);
    private final ManageUserRolesUseCase manage =
            new ManageUserRolesUseCase(roles, assignments, queries, guard, superAdmins, changeRoles, audit);

    private final UUID targetUser = UUID.randomUUID();
    private final UUID roleId = UUID.randomUUID();

    {
        UserEntity target = withId(UserEntity.register("target", null, null, null));
        ReflectionTestUtils.setField(target, "id", targetUser);
        when(users.findById(targetUser)).thenReturn(Optional.of(target));
    }

    @Test
    void assignsARoleTheCallerFullyCoversAndRecordsWhoAssignedIt() {
        when(roles.findById(roleId)).thenReturn(Optional.of(withId(RoleEntity.create("READER", "Reader", null))));
        when(queries.findActivePermissionCodesOfRole(roleId)).thenReturn(Set.of("order:read"));
        when(callerPermissions.execute(caller)).thenReturn(Set.of("order:*", "user:assign-role"));
        UUID assignmentId = UUID.randomUUID();
        when(changeRoles.assign(eq(targetUser), eq(roleId), isNull(), isNull(), eq(caller))).thenReturn(assignmentId);

        assertThat(manage.assign(caller, "10.0.0.1", targetUser, roleId, null, null)).isEqualTo(assignmentId);

        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit).save(log.capture());
        assertThat(log.getValue().getAction()).isEqualTo("ROLE_ASSIGNED");
    }

    @Test
    void cannotAssignASuperAdminRoleWithoutHoldingEverything() {
        when(roles.findById(roleId)).thenReturn(Optional.of(withId(RoleEntity.create("SUPER_ADMIN", "Super", null))));
        when(queries.findActivePermissionCodesOfRole(roleId)).thenReturn(Set.of("*"));
        when(callerPermissions.execute(caller)).thenReturn(Set.of("user:assign-role", "order:*", "role:read"));

        assertThat(codeOf(() -> manage.assign(caller, null, targetUser, roleId, null, null)))
                .isEqualTo(IdentityErrorCode.PRIVILEGE_ESCALATION);
        verify(changeRoles, never()).assign(any(), any(), any(), any(), any());

        // người giữ "*" thì được
        when(callerPermissions.execute(caller)).thenReturn(Set.of("*"));
        when(changeRoles.assign(any(), any(), any(), any(), any())).thenReturn(UUID.randomUUID());
        assertThatCode(() -> manage.assign(caller, null, targetUser, roleId, null, null)).doesNotThrowAnyException();
    }

    @Test
    void unknownRoleIsNotFound() {
        when(roles.findById(roleId)).thenReturn(Optional.empty());

        assertThat(codeOf(() -> manage.assign(caller, null, targetUser, roleId, Instant.now(), null)))
                .isEqualTo(IdentityErrorCode.ROLE_NOT_FOUND);
    }

    @Test
    void revokeChecksOwnershipAndEscalation() {
        UserRoleAssignmentEntity assignment = withId(UserRoleAssignmentEntity.assign(targetUser, roleId, Instant.now().minusSeconds(60), null, caller));
        UUID id = assignment.getId();
        when(assignments.findById(id)).thenReturn(Optional.of(assignment));
        when(queries.findActivePermissionCodesOfRole(roleId)).thenReturn(Set.of("order:read"));
        when(callerPermissions.execute(caller)).thenReturn(Set.of("order:read"));

        // đúng chủ: thu hồi được
        manage.revoke(caller, null, targetUser, id);
        verify(changeRoles).end(eq(id), isNull());

        // lần gán của người khác: coi như không tồn tại
        assertThat(codeOf(() -> manage.revoke(caller, null, UUID.randomUUID(), id)))
                .isEqualTo(IdentityErrorCode.ASSIGNMENT_NOT_FOUND);
        assertThat(codeOf(() -> manage.revoke(caller, null, targetUser, UUID.randomUUID())))
                .isEqualTo(IdentityErrorCode.ASSIGNMENT_NOT_FOUND);

        // quản trị viên nhỏ không gỡ được role của quản trị viên lớn
        when(queries.findActivePermissionCodesOfRole(roleId)).thenReturn(Set.of("*"));
        assertThat(codeOf(() -> manage.revoke(caller, null, targetUser, id))).isEqualTo(IdentityErrorCode.PRIVILEGE_ESCALATION);
    }

    @Test
    void escalationGuardFollowsTheServerPermissionRules() {
        EscalationGuard.requireCovers(Set.of("*"), List.of("order:read", "*"));
        EscalationGuard.requireCovers(Set.of("order:*"), List.of("order:read", "order:create"));
        EscalationGuard.requireCovers(Set.of("order:read"), List.of());
        assertThatThrownBy(() -> EscalationGuard.requireCovers(Set.of("order:*"), List.of("*")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> EscalationGuard.requireCovers(Set.of("order:read"), List.of("order:create")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> EscalationGuard.requireCovers(Set.of(), List.of("order:read")))
                .isInstanceOf(BusinessException.class);
    }
}
