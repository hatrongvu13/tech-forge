// File sinh tự động bởi clients/contract/tools/gen_android.py. KHÔNG sửa tay.
package com.htv.techforge.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ChangeStatusRequestStatus {
    @SerialName("ACTIVE") ACTIVE,
    @SerialName("INACTIVE") INACTIVE,
    @SerialName("LOCKED") LOCKED,
    UNKNOWN
}

@Serializable
enum class LoginResponseStatus {
    @SerialName("AUTHENTICATED") AUTHENTICATED,
    @SerialName("MFA_REQUIRED") MFA_REQUIRED,
    @SerialName("MFA_ENROLLMENT_REQUIRED") MFA_ENROLLMENT_REQUIRED,
    UNKNOWN
}

@Serializable
enum class MfaStatusResponseState {
    @SerialName("NONE") NONE,
    @SerialName("PENDING") PENDING,
    @SerialName("ACTIVE") ACTIVE,
    UNKNOWN
}

@Serializable
enum class OrderViewStatus {
    @SerialName("NEW") NEW,
    @SerialName("PAID") PAID,
    @SerialName("CANCELLED") CANCELLED,
    UNKNOWN
}

@Serializable
enum class UserResponseStatus {
    @SerialName("ACTIVE") ACTIVE,
    @SerialName("INACTIVE") INACTIVE,
    @SerialName("LOCKED") LOCKED,
    @SerialName("DELETED") DELETED,
    UNKNOWN
}

@Serializable
data class AssignRoleRequest(
    val roleId: String,
    val from: String? = null,
    val to: String? = null
)

@Serializable
data class AssignmentResponse(
    val assignmentId: String
)

@Serializable
data class AuditLogResponse(
    val action: String,
    val createdAt: String,
    val id: String,
    val actorId: String? = null,
    val detail: String? = null,
    val entityId: String? = null,
    val entityType: String? = null,
    val ipAddress: String? = null
)

@Serializable
data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String
)

@Serializable
data class ChangeStatusRequest(
    val version: Long,
    val status: ChangeStatusRequestStatus = ChangeStatusRequestStatus.UNKNOWN
)

@Serializable
data class CodeRequest(
    val code: String
)

@Serializable
data class CreateOrderRequest(
    val currency: String,
    val totalAmount: Double
)

@Serializable
data class CreateRoleRequest(
    val code: String,
    val name: String,
    val description: String? = null,
    val mfaRequired: Boolean? = null,
    val permissions: List<String>? = null
)

@Serializable
data class CreateUserRequest(
    val password: String,
    val username: String,
    val email: String? = null,
    val fullName: String? = null,
    val mfaRequired: Boolean? = null,
    val phone: String? = null
)

@Serializable
data class CursorPageAuditLogResponse(
    val items: List<AuditLogResponse>,
    val nextCursor: String? = null
)

@Serializable
data class CursorPageOrderView(
    val items: List<OrderView>,
    val nextCursor: String? = null
)

@Serializable
data class CursorPageUserResponse(
    val items: List<UserResponse>,
    val nextCursor: String? = null
)

@Serializable
data class DisableMfaRequest(
    val code: String,
    val password: String
)

@Serializable
data class EnrolledLoginResponse(
    val login: LoginResponse,
    val recoveryCodes: List<String>
)

@Serializable
data class EnrollmentResponse(
    val expiresAt: String,
    val otpauthUri: String,
    val secret: String
)

@Serializable
data class LoginRequest(
    val password: String,
    val username: String
)

@Serializable
data class LoginResponse(
    val accessToken: String? = null,
    val challengeExpiresIn: Long? = null,
    val challengeId: String? = null,
    val expiresIn: Long? = null,
    val methods: List<String>? = null,
    val refreshToken: String? = null,
    val status: LoginResponseStatus = LoginResponseStatus.UNKNOWN,
    val tokenType: String? = null
)

@Serializable
data class MeResponse(
    val id: String,
    val permissions: List<String>,
    val username: String,
    val email: String? = null,
    val fullName: String? = null
)

@Serializable
data class MfaChallengeRequest(
    val challengeId: String
)

@Serializable
data class MfaEnrollConfirmRequest(
    val challengeId: String,
    val code: String
)

@Serializable
data class MfaRequirementRequest(
    val required: Boolean,
    val version: Long
)

@Serializable
data class MfaStatusResponse(
    val recoveryCodesLeft: Long,
    val required: Boolean,
    val requiredByRoles: List<String>,
    val requiredByUser: Boolean,
    val systemEnabled: Boolean,
    val confirmedAt: String? = null,
    val lastUsedAt: String? = null,
    val state: MfaStatusResponseState = MfaStatusResponseState.UNKNOWN
)

@Serializable
data class MfaVerifyRequest(
    val challengeId: String,
    val code: String? = null,
    val recoveryCode: String? = null
)

@Serializable
data class OrderView(
    val code: String,
    val createdAt: String,
    val currency: String,
    val id: String,
    val totalAmount: Double,
    val status: OrderViewStatus = OrderViewStatus.UNKNOWN
)

@Serializable
data class PasswordRequest(
    val password: String
)

@Serializable
data class PermissionResponse(
    val active: Boolean,
    val code: String,
    val description: String? = null,
    val serviceName: String? = null
)

@Serializable
data class RecoveryCodesResponse(
    val codes: List<String>
)

@Serializable
data class RefreshRequest(
    val refreshToken: String? = null
)

@Serializable
data class ReplacePermissionsRequest(
    val permissions: List<String>,
    val version: Long
)

@Serializable
data class RoleAssignmentResponse(
    val active: Boolean,
    val assignmentId: String,
    val from: String,
    val roleId: String,
    val assignedBy: String? = null,
    val roleCode: String? = null,
    val roleName: String? = null,
    val to: String? = null
)

@Serializable
data class RoleResponse(
    val activeUsers: Long,
    val code: String,
    val id: String,
    val mfaRequired: Boolean,
    val name: String,
    val permissions: List<String>,
    val systemRole: Boolean,
    val version: Long,
    val description: String? = null
)

@Serializable
data class SessionResponse(
    val amr: String,
    val createdAt: String,
    val current: Boolean,
    val expiresAt: String,
    val id: String,
    val channel: String? = null,
    val ipAddress: String? = null,
    val userAgent: String? = null
)

@Serializable
data class SetPasswordRequest(
    val password: String
)

@Serializable
data class TokenResponse(
    val accessToken: String,
    val expiresIn: Long,
    val tokenType: String,
    val refreshToken: String? = null
)

@Serializable
data class UpdateProfileRequest(
    val email: String? = null,
    val fullName: String? = null,
    val phone: String? = null
)

@Serializable
data class UpdateRoleRequest(
    val mfaRequired: Boolean,
    val name: String,
    val version: Long,
    val description: String? = null
)

@Serializable
data class UpdateUserRequest(
    val version: Long,
    val email: String? = null,
    val fullName: String? = null,
    val phone: String? = null
)

@Serializable
data class UserDetailResponse(
    val roles: List<RoleAssignmentResponse>,
    val user: UserResponse
)

@Serializable
data class UserResponse(
    val createdAt: String,
    val id: String,
    val mfaRequired: Boolean,
    val username: String,
    val version: Long,
    val email: String? = null,
    val fullName: String? = null,
    val phone: String? = null,
    val status: UserResponseStatus = UserResponseStatus.UNKNOWN
)
