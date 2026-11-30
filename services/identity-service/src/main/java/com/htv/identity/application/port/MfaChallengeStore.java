package com.htv.identity.application.port;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Bước "nhập mã" sau khi mật khẩu đúng (dùng chung giữa các instance, tự hết hạn). Chỉ lưu băm của mã bước: lộ kho
 * này không dùng lại được bước nào.
 */
public interface MfaChallengeStore {

    /** @return mã bước gốc (chỉ trả cho client một lần) */
    String create(Challenge challenge, Duration ttl);

    Optional<Challenge> find(String challengeId);

    /** Ghi một lần nhập sai. @return số lần sai đến giờ (0 nếu bước đã mất) */
    int recordFailure(String challengeId);

    /**
     * Lấy và xóa trong một thao tác: chỉ một yêu cầu dùng được bước này, kể cả khi hai yêu cầu đến cùng lúc.
     *
     * @return rỗng nếu bước đã hết hạn hoặc đã có yêu cầu khác dùng
     */
    Optional<Challenge> consume(String challengeId);

    void delete(String challengeId);

    /**
     * @param purpose {@link Purpose#VERIFY}: nhập mã của factor đã có; {@link Purpose#ENROLL}: bị bắt buộc nhưng chưa
     *                đăng ký, chỉ dùng được cho hai API đăng ký
     * @param channel kênh của lần đăng nhập ("web" hay native): bước phải hoàn tất trên cùng kênh
     */
    record Challenge(UUID userId, Purpose purpose, String channel, String ipAddress, String userAgent, int failures) {
    }

    enum Purpose {
        VERIFY,
        ENROLL
    }
}
