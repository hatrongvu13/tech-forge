package com.htv.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.htv.api.model.CursorPage;
import com.htv.identity.application.dto.RoleView;
import com.htv.identity.application.dto.UserDetailView;
import com.htv.identity.application.dto.UserView;
import com.htv.identity.application.port.PasswordHasher;
import com.htv.identity.application.usecase.ChangeUserRolesUseCase;
import com.htv.identity.application.usecase.GetUserPermissionsUseCase;
import com.htv.identity.application.usecase.ManageRolesUseCase;
import com.htv.identity.application.usecase.ManageUserRolesUseCase;
import com.htv.identity.application.usecase.ManageUsersUseCase;
import com.htv.identity.application.usecase.QueryUsersUseCase;
import com.htv.identity.domain.IdentityErrorCode;
import com.htv.identity.domain.enums.UserStatus;
import com.htv.identity.domain.event.RolePermissionsChanged;
import com.htv.identity.domain.event.UserStatusChanged;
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
import com.htv.identity.domain.repository.PermissionQueryRepository.SuperAdminGrant;
import com.htv.identity.domain.repository.RolePermissionRepository;
import com.htv.identity.domain.repository.RoleRepository;
import com.htv.identity.domain.repository.RoleRepository.RoleSummary;
import com.htv.identity.domain.repository.SessionRepository;
import com.htv.identity.domain.repository.UserRepository;
import com.htv.identity.domain.repository.UserRoleAssignmentRepository;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import com.htv.shared.common.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Luật quản trị của Phase 7: cấp dưới, super admin cuối, version, và các thao tác thêm/sửa/xóa người dùng và role.
 * Dùng mock, không cần DB.
 */
class AdminManagementTest {

    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final UUID caller = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();

    private final UserRepository users = mock(UserRepository.class);
    private final PermissionQueryRepository queries = mock(PermissionQueryRepository.class);
    private final GetUserPermissionsUseCase permissions = mock(GetUserPermissionsUseCase.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final SessionRepository sessions = mock(SessionRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final AdminGuard guard = new AdminGuard(users, queries, permissions, clock);
    private final SuperAdminGuard superAdmins = new SuperAdminGuard(queries, clock);

    private final UserEntity targetUser = user(target, "target");

    private static <T> T withId(T entity, UUID id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private UserEntity user(UUID id, String username) {
        UserEntity u = withId(UserEntity.register(username, null, null, null), id);
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private static ErrorCode codeOf(Runnable action) {
        try {
            action.run();
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
        throw new AssertionError("expected BusinessException");
    }

    private void callerHolds(String... codes) {
        when(permissions.execute(caller)).thenReturn(Set.of(codes));
    }

    private void targetHolds(String... codes) {
        when(queries.findHeldPermissionCodes(target, NOW)).thenReturn(Set.of(codes));
    }

    private String lastAuditAction() {
        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(log.capture());
        return log.getValue().getAction();
    }

    // ================================================================ luật cấp dưới

    @Test
    void subordinateMeansTheCallerCoversEverythingTheTargetHolds() {
        callerHolds("user:*", "order:*");
        targetHolds("order:read");
        assertThat(guard.manageable(caller, target)).isSameAs(targetUser);

        targetHolds("order:read", "billing:pay");
        assertThat(codeOf(() -> guard.manageable(caller, target))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);

        // super admin quản lý được mọi người, kể cả super admin khác (D1)
        callerHolds("*");
        targetHolds("*");
        assertThatCode(() -> guard.manageable(caller, target)).doesNotThrowAnyException();
    }

    @Test
    void nobodyManagesThemselvesAndDeletedUsersDoNotExist() {
        user(caller, "me");
        callerHolds("*");
        assertThat(codeOf(() -> guard.manageable(caller, caller))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);

        targetUser.changeStatus(UserStatus.DELETED);
        assertThat(codeOf(() -> guard.manageable(caller, target))).isEqualTo(IdentityErrorCode.USER_NOT_FOUND);
        assertThat(codeOf(() -> guard.manageable(caller, UUID.randomUUID()))).isEqualTo(IdentityErrorCode.USER_NOT_FOUND);
    }

    @Test
    void aLockedSuperAdminKeepsTheirRankSoAWeakAdminCannotUnlockThem() {
        // findHeldPermissionCodes không xét trạng thái: người bị khóa vẫn "giữ" quyền của mình khi so cấp bậc
        targetUser.changeStatus(UserStatus.LOCKED);
        targetHolds("*");
        callerHolds("user:*");
        assertThat(codeOf(() -> guard.manageable(caller, target))).isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);
    }

    // ================================================================ super admin cuối

    private final UUID superRole = UUID.randomUUID();

    private void superAdmins(SuperAdminGrant... grants) {
        when(queries.findSuperAdminGrants(NOW)).thenReturn(List.of(grants));
    }

    @Test
    void theLastSuperAdminCannotBeRemovedInAnyWay() {
        UUID assignment = UUID.randomUUID();
        superAdmins(new SuperAdminGrant(target, superRole, assignment));

        assertThat(codeOf(() -> superAdmins.keepOneWithoutUser(target))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        assertThat(codeOf(() -> superAdmins.keepOneWithoutAssignment(assignment))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        assertThat(codeOf(() -> superAdmins.keepOneWithoutRole(superRole))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        // thao tác không đụng tới super admin thì không bị chặn
        assertThatCode(() -> superAdmins.keepOneWithoutUser(UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void withTwoSuperAdminsOneCanGo() {
        superAdmins(new SuperAdminGrant(target, superRole, UUID.randomUUID()),
                new SuperAdminGrant(caller, superRole, UUID.randomUUID()));
        assertThatCode(() -> superAdmins.keepOneWithoutUser(target)).doesNotThrowAnyException();
        // nhưng bỏ * khỏi role duy nhất thì cả hai cùng mất
        assertThat(codeOf(() -> superAdmins.keepOneWithoutRole(superRole))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        // hai lần gán của cùng một người không tính là hai super admin
        UUID a1 = UUID.randomUUID();
        superAdmins(new SuperAdminGrant(target, superRole, a1), new SuperAdminGrant(target, UUID.randomUUID(), UUID.randomUUID()));
        assertThatCode(() -> superAdmins.keepOneWithoutAssignment(a1)).doesNotThrowAnyException();
        assertThat(codeOf(() -> superAdmins.keepOneWithoutUser(target))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
    }

    // ================================================================ gán / thu hồi role (luật mới)

    private final RoleRepository roles = mock(RoleRepository.class);
    private final UserRoleAssignmentRepository assignments = mock(UserRoleAssignmentRepository.class);
    private final ChangeUserRolesUseCase changeRoles = mock(ChangeUserRolesUseCase.class);
    private final ManageUserRolesUseCase manageUserRoles =
            new ManageUserRolesUseCase(roles, assignments, queries, guard, superAdmins, changeRoles, audit);

    @Test
    void assigningRolesFollowsTheSubordinateRule() {
        UUID role = UUID.randomUUID();
        when(roles.findById(role)).thenReturn(Optional.of(withId(RoleEntity.create("READER", "Reader", null), role)));
        callerHolds("user:assign-role", "order:*");

        user(caller, "me");
        assertThat(codeOf(() -> manageUserRoles.assign(caller, null, caller, role, null, null)))
                .isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);
        targetHolds("billing:pay");
        assertThat(codeOf(() -> manageUserRoles.assign(caller, null, target, role, null, null)))
                .isEqualTo(IdentityErrorCode.NOT_SUBORDINATE);
        verify(changeRoles, never()).assign(any(), any(), any(), any(), any());
    }

    @Test
    void revokingTheLastSuperAdminAssignmentIsRefused() {
        UserRoleAssignmentEntity a = withId(UserRoleAssignmentEntity.assign(target, superRole, NOW.minusSeconds(60), null, caller),
                UUID.randomUUID());
        when(assignments.findById(a.getId())).thenReturn(Optional.of(a));
        when(queries.findActivePermissionCodesOfRole(superRole)).thenReturn(Set.of("*"));
        callerHolds("*");
        targetHolds("*");
        superAdmins(new SuperAdminGrant(target, superRole, a.getId()));

        assertThat(codeOf(() -> manageUserRoles.revoke(caller, null, target, a.getId())))
                .isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        verify(changeRoles, never()).end(any(), any());
    }

    // ================================================================ sửa, đổi trạng thái, mật khẩu, xóa người dùng

    private final CredentialRepository credentials = mock(CredentialRepository.class);
    private final PasswordHasher hasher = mock(PasswordHasher.class);
    private final MfaEngine mfaEngine = mock(MfaEngine.class);
    private final ManageUsersUseCase manageUsers = new ManageUsersUseCase(users, credentials, assignments, sessions,
            hasher, guard, superAdmins, audit, events, mfaEngine, clock);

    @Test
    void updatesTheProfileWhenTheVersionMatches() {
        callerHolds("user:*");
        UserView view = manageUsers.updateProfile(caller, "10.0.0.1", target,
                new ManageUsersUseCase.Profile("t@x.test", "+84 90 123", " Tèo ", 0));
        assertThat(view.email()).isEqualTo("t@x.test");
        assertThat(view.fullName()).isEqualTo("Tèo");
        assertThat(lastAuditAction()).isEqualTo("USER_UPDATED");

        assertThat(codeOf(() -> manageUsers.updateProfile(caller, null, target,
                new ManageUsersUseCase.Profile(null, null, null, 7)))).isEqualTo(IdentityErrorCode.VERSION_CONFLICT);
        assertThat(codeOf(() -> manageUsers.updateProfile(caller, null, target,
                new ManageUsersUseCase.Profile(null, "call me", null, 0)))).isEqualTo(CommonErrorCode.INVALID_REQUEST);
    }

    @Test
    void duplicateEmailOrAConcurrentEditIsAConflict() {
        callerHolds("user:*");
        doThrow(new DataIntegrityViolationException("ux_iam_user_email")).when(users).flush();
        assertThat(codeOf(() -> manageUsers.updateProfile(caller, null, target,
                new ManageUsersUseCase.Profile("dup@x.test", null, null, 0)))).isEqualTo(IdentityErrorCode.USER_ALREADY_EXISTS);

        doThrow(new OptimisticLockingFailureException("stale")).when(users).flush();
        assertThat(codeOf(() -> manageUsers.updateProfile(caller, null, target,
                new ManageUsersUseCase.Profile(null, null, null, 0)))).isEqualTo(IdentityErrorCode.VERSION_CONFLICT);
    }

    @Test
    void lockingRevokesSessionsEvictsPermissionsAndIsAudited() {
        callerHolds("user:*");
        UserView view = manageUsers.changeStatus(caller, "10.0.0.1", target, "LOCKED", 0);

        assertThat(view.status()).isEqualTo("LOCKED");
        verify(sessions).revokeAllOfUser(eq(target), isNull(), eq(NOW));
        verify(events).publishEvent(new UserStatusChanged(target));
        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit).save(log.capture());
        assertThat(log.getValue().getAction()).isEqualTo("USER_STATUS_CHANGED");
        assertThat(log.getValue().getDetail()).isEqualTo("status ACTIVE->LOCKED");
    }

    @Test
    void reactivatingDoesNotRevokeSessionsAndSameStatusIsANoOp() {
        callerHolds("user:*");
        targetUser.changeStatus(UserStatus.LOCKED);
        manageUsers.changeStatus(caller, null, target, "ACTIVE", 0);
        verify(sessions, never()).revokeAllOfUser(any(), any(), any());

        manageUsers.changeStatus(caller, null, target, "ACTIVE", 0);
        verify(audit, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    void onlyActiveInactiveAndLockedCanBeSet() {
        callerHolds("user:*");
        for (String bad : new String[] {"DELETED", "active", "", null, "GONE"}) {
            assertThat(codeOf(() -> manageUsers.changeStatus(caller, null, target, bad, 0)))
                    .as(String.valueOf(bad)).isEqualTo(IdentityErrorCode.INVALID_STATUS_TRANSITION);
        }
    }

    @Test
    void lockingTheLastSuperAdminIsRefused() {
        callerHolds("*");
        targetHolds("*");
        superAdmins(new SuperAdminGrant(target, superRole, UUID.randomUUID()));
        assertThat(codeOf(() -> manageUsers.changeStatus(caller, null, target, "INACTIVE", 0)))
                .isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        assertThat(codeOf(() -> manageUsers.delete(caller, null, target))).isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        assertThat(targetUser.getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void settingAPasswordHashesItRevokesSessionsAndNeverLogsIt() {
        callerHolds("user:*");
        UserCredentialEntity credential = UserCredentialEntity.local(target, "$2a$old");
        when(credentials.findLocalByUserId(target)).thenReturn(Optional.of(credential));
        when(hasher.hash("correct horse battery")).thenReturn("$2a$new");

        manageUsers.setPassword(caller, null, target, "correct horse battery");

        assertThat(credential.getPasswordHash()).isEqualTo("$2a$new");
        assertThat(credential.getPasswordVersion()).isEqualTo(2);
        verify(sessions).revokeAllOfUser(target, null, NOW);
        ArgumentCaptor<AuditLogEntity> log = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(audit).save(log.capture());
        assertThat(log.getValue().getDetail()).isNull();

        assertThat(codeOf(() -> manageUsers.setPassword(caller, null, target, "short")))
                .isEqualTo(IdentityErrorCode.INVALID_PASSWORD);
    }

    @Test
    void deleteIsSoftAndEndsOnlyEffectiveAssignments() {
        callerHolds("*");
        UserRoleAssignmentEntity current = UserRoleAssignmentEntity.assign(target, UUID.randomUUID(), NOW.minusSeconds(60), null, caller);
        UserRoleAssignmentEntity future = UserRoleAssignmentEntity.assign(target, UUID.randomUUID(), NOW.plusSeconds(60), null, caller);
        when(assignments.findByUserId(target)).thenReturn(List.of(current, future));

        manageUsers.delete(caller, null, target);

        assertThat(targetUser.getStatus()).isEqualTo(UserStatus.DELETED);
        assertThat(current.getEffectiveTo()).isEqualTo(NOW);
        assertThat(future.getEffectiveTo()).isNull();
        verify(sessions).revokeAllOfUser(target, null, NOW);
        assertThat(lastAuditAction()).isEqualTo("USER_DELETED");
        verify(mfaEngine).remove(target);
        // đã xóa thì như không tồn tại
        assertThat(codeOf(() -> manageUsers.delete(caller, null, target))).isEqualTo(IdentityErrorCode.USER_NOT_FOUND);
    }

    // ================================================================ đọc người dùng

    private final QueryUsersUseCase queryUsers = new QueryUsersUseCase(users, assignments, roles, guard, clock);

    @Test
    void listsUsersByCursorAndValidatesFilters() {
        UserEntity a = user(UUID.randomUUID(), "a");
        UserEntity b = user(UUID.randomUUID(), "b");
        UserEntity c = user(UUID.randomUUID(), "c");
        when(users.findPage(any(), isNull(), eq(3))).thenReturn(List.of(a, b, c));

        CursorPage<UserView> page = queryUsers.list(new QueryUsersUseCase.Query(" al ", "LOCKED", null, null, 2));

        assertThat(page.items()).extracting(UserView::username).containsExactly("a", "b");
        assertThat(page.nextCursor()).isEqualTo(b.getId().toString());
        ArgumentCaptor<UserRepository.UserFilter> filter = ArgumentCaptor.forClass(UserRepository.UserFilter.class);
        verify(users).findPage(filter.capture(), isNull(), eq(3));
        assertThat(filter.getValue().query()).isEqualTo("al");
        assertThat(filter.getValue().status()).isEqualTo(UserStatus.LOCKED);

        assertThat(codeOf(() -> queryUsers.list(new QueryUsersUseCase.Query(null, "WHO", null, null, null))))
                .isEqualTo(CommonErrorCode.INVALID_REQUEST);
        assertThat(codeOf(() -> queryUsers.list(new QueryUsersUseCase.Query(null, null, null, "not-a-uuid", null))))
                .isEqualTo(CommonErrorCode.INVALID_REQUEST);
        assertThat(codeOf(() -> queryUsers.list(new QueryUsersUseCase.Query("x".repeat(101), null, null, null, null))))
                .isEqualTo(CommonErrorCode.INVALID_REQUEST);
    }

    @Test
    void detailShowsAssignmentsWithRoleCodes() {
        UUID role = UUID.randomUUID();
        when(roles.findById(role)).thenReturn(Optional.of(withId(RoleEntity.create("READER", "Reader", null), role)));
        UserRoleAssignmentEntity ended = UserRoleAssignmentEntity.assign(target, role, NOW.minusSeconds(120), NOW.minusSeconds(60), caller);
        UserRoleAssignmentEntity live = UserRoleAssignmentEntity.assign(target, role, NOW.minusSeconds(30), null, caller);
        when(assignments.findByUserId(target)).thenReturn(List.of(live, ended));

        UserDetailView detail = queryUsers.get(target);

        assertThat(detail.user().username()).isEqualTo("target");
        assertThat(detail.roles()).extracting(r -> r.roleCode() + ":" + r.active()).containsExactly("READER:true", "READER:false");
    }

    // ================================================================ role

    private final RolePermissionRepository rolePermissions = mock(RolePermissionRepository.class);
    private final PermissionCatalogRepository catalog = mock(PermissionCatalogRepository.class);
    private final ManageRolesUseCase manageRoles = new ManageRolesUseCase(roles, rolePermissions, catalog, queries,
            assignments, guard, superAdmins, audit, events, clock);
    private final UUID roleId = UUID.randomUUID();

    private RoleEntity role(String code, String... permissionCodes) {
        RoleEntity r = withId(RoleEntity.create(code, code, null), roleId);
        when(roles.findById(roleId)).thenReturn(Optional.of(r));
        when(queries.findActivePermissionCodesOfRole(roleId)).thenReturn(Set.of(permissionCodes));
        when(roles.findAllWithPermissions(NOW)).thenReturn(List.of(new RoleSummary(roleId, code, code, null,
                r.isSystemRole(), r.isMfaRequired(), r.getVersion(), 0, List.of(permissionCodes))));
        return r;
    }

    private PermissionEntity permission(String code) {
        PermissionEntity p = withId(PermissionEntity.declare(code, null, "svc"), UUID.randomUUID());
        when(catalog.findByCode(code)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void updatesARoleTheCallerCovers() {
        RoleEntity r = role("READER", "order:read");
        callerHolds("order:*");

        RoleView view = manageRoles.update(caller, null, roleId, new ManageRolesUseCase.Update("Đọc đơn", "mô tả", true, 0));

        assertThat(r.getName()).isEqualTo("Đọc đơn");
        assertThat(r.isMfaRequired()).isTrue();
        assertThat(view.code()).isEqualTo("READER");
        assertThat(codeOf(() -> manageRoles.update(caller, null, roleId, new ManageRolesUseCase.Update("x", null, false, 3))))
                .isEqualTo(IdentityErrorCode.VERSION_CONFLICT);

        callerHolds("user:read");
        assertThat(codeOf(() -> manageRoles.update(caller, null, roleId, new ManageRolesUseCase.Update("x", null, false, 0))))
                .isEqualTo(IdentityErrorCode.PRIVILEGE_ESCALATION);
    }

    @Test
    void replacingPermissionsNeedsOldAndNewAndEvictsTheCache() {
        role("READER", "order:read");
        permission("order:create");
        callerHolds("order:*");

        manageRoles.replacePermissions(caller, null, roleId, List.of("order:create", "order:create"), 0);

        verify(rolePermissions).deleteAllOfRole(roleId);
        verify(rolePermissions).save(any(RolePermissionEntity.class));
        verify(roles).bumpVersion(any());
        verify(events).publishEvent(new RolePermissionsChanged(roleId));
        assertThat(lastAuditAction()).isEqualTo("ROLE_PERMISSIONS_REPLACED");

        // bớt một quyền mình không có (role mạnh hơn mình) cũng bị chặn
        role("MIXED", "billing:pay");
        assertThat(codeOf(() -> manageRoles.replacePermissions(caller, null, roleId, List.of(), 0)))
                .isEqualTo(IdentityErrorCode.PRIVILEGE_ESCALATION);
        // quyền không có trong danh mục
        when(catalog.findByCode("nope:x")).thenReturn(Optional.empty());
        assertThat(codeOf(() -> manageRoles.replacePermissions(caller, null, roleId, List.of("nope:x"), 0)))
                .isEqualTo(IdentityErrorCode.UNKNOWN_PERMISSION);
    }

    @Test
    void systemRolesKeepTheirPermissionsAndCannotBeDeleted() {
        RoleEntity r = role("SUPER_ADMIN", "*");
        ReflectionTestUtils.setField(r, "systemRole", true);
        callerHolds("*");
        assertThat(codeOf(() -> manageRoles.replacePermissions(caller, null, roleId, List.of(), 0)))
                .isEqualTo(IdentityErrorCode.SYSTEM_ROLE_IMMUTABLE);
        assertThat(codeOf(() -> manageRoles.delete(caller, null, roleId))).isEqualTo(IdentityErrorCode.SYSTEM_ROLE_IMMUTABLE);
    }

    @Test
    void droppingStarFromTheOnlySuperAdminRoleIsRefused() {
        role("ROOT", "*");
        callerHolds("*");
        superAdmins(new SuperAdminGrant(target, roleId, UUID.randomUUID()));
        assertThat(codeOf(() -> manageRoles.replacePermissions(caller, null, roleId, List.of(), 0)))
                .isEqualTo(IdentityErrorCode.LAST_SUPER_ADMIN);
        verify(rolePermissions, never()).deleteAllOfRole(any());
    }

    @Test
    void aConcurrentReplaceIsAConflict() {
        role("READER", "order:read");
        callerHolds("order:*");
        doThrow(new OptimisticLockingFailureException("stale")).when(roles).bumpVersion(any());
        assertThat(codeOf(() -> manageRoles.replacePermissions(caller, null, roleId, List.of(), 0)))
                .isEqualTo(IdentityErrorCode.VERSION_CONFLICT);
    }

    @Test
    void deletesOnlyUnusedRoles() {
        RoleEntity r = role("OLD", "order:read");
        callerHolds("order:*");
        when(assignments.existsUnexpiredByRoleId(roleId, NOW)).thenReturn(true);
        assertThat(codeOf(() -> manageRoles.delete(caller, null, roleId))).isEqualTo(IdentityErrorCode.ROLE_IN_USE);
        verify(roles, never()).delete(any());

        when(assignments.existsUnexpiredByRoleId(roleId, NOW)).thenReturn(false);
        manageRoles.delete(caller, null, roleId);
        verify(assignments).deleteExpiredByRoleId(roleId, NOW);
        verify(rolePermissions).deleteAllOfRole(roleId);
        verify(roles).delete(r);
        assertThat(lastAuditAction()).isEqualTo("ROLE_DELETED");

        assertThat(codeOf(() -> manageRoles.delete(caller, null, UUID.randomUUID()))).isEqualTo(IdentityErrorCode.ROLE_NOT_FOUND);
    }
}
