import type { components } from './schema';

/** Kiểu dữ liệu lấy từ hợp đồng OpenAPI (sinh bằng `npm run gen`). Không khai báo tay ở chỗ khác. */
export type OrderView = components['schemas']['OrderView'];
export type OrderStatus = OrderView['status'];
export type CursorPageOrderView = components['schemas']['CursorPageOrderView'];
export type MeResponse = components['schemas']['MeResponse'];
export type TokenResponse = components['schemas']['TokenResponse'];
export type CreateOrderRequest = components['schemas']['CreateOrderRequest'];
export type LoginResponse = components['schemas']['LoginResponse'];
export type EnrollmentResponse = components['schemas']['EnrollmentResponse'];
export type EnrolledLoginResponse = components['schemas']['EnrolledLoginResponse'];
export type MfaStatusResponse = components['schemas']['MfaStatusResponse'];
export type RecoveryCodesResponse = components['schemas']['RecoveryCodesResponse'];
export type UserResponse = components['schemas']['UserResponse'];
export type UserDetailResponse = components['schemas']['UserDetailResponse'];
export type CursorPageUserResponse = components['schemas']['CursorPageUserResponse'];
