package com.htv.identity.infrastructure.security;

import com.htv.identity.application.port.MfaChallengeStore;
import com.htv.shared.common.BusinessException;
import com.htv.shared.common.CommonErrorCode;
import com.nimbusds.jose.util.JSONObjectUtils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.ParseException;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Bước nhập mã MFA trong Redis. Khóa là SHA-256 của mã bước (mã gốc chỉ client giữ). Hai khóa cùng TTL: nội dung
 * (lấy-và-xóa bằng GETDEL nên chỉ dùng được một lần) và bộ đếm lần sai (INCR).
 *
 * <p>Khác giới hạn đăng nhập: Redis lỗi thì TỪ CHỐI (503). Không lưu được bước thì không có cách an toàn nào để cho
 * người dùng vào mà không kiểm mã.
 */
final class RedisMfaChallengeStore implements MfaChallengeStore {

    private static final Logger LOG = LoggerFactory.getLogger(RedisMfaChallengeStore.class);
    private static final String PREFIX = "iam:mfa:challenge:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;

    RedisMfaChallengeStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String create(Challenge c, Duration ttl) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("u", c.userId().toString());
        body.put("p", c.purpose().name());
        body.put("c", c.channel());
        body.put("i", c.ipAddress());
        body.put("a", c.userAgent());
        run(() -> redis.opsForValue().set(key(id), JSONObjectUtils.toJSONString(body), ttl));
        return id;
    }

    @Override
    public Optional<Challenge> find(String challengeId) {
        if (!wellFormed(challengeId)) {
            return Optional.empty();
        }
        String body = run(() -> redis.opsForValue().get(key(challengeId)));
        String failures = body == null ? null : run(() -> redis.opsForValue().get(failKey(challengeId)));
        return parse(body, failures);
    }

    @Override
    public int recordFailure(String challengeId) {
        if (!wellFormed(challengeId)) {
            return 0;
        }
        String key = key(challengeId);
        Long ttl = run(() -> redis.getExpire(key));
        if (ttl == null || ttl <= 0) {
            return 0;
        }
        Long count = run(() -> redis.opsForValue().increment(failKey(challengeId)));
        run(() -> redis.expire(failKey(challengeId), Duration.ofSeconds(ttl)));
        return count == null ? 0 : count.intValue();
    }

    @Override
    public Optional<Challenge> consume(String challengeId) {
        if (!wellFormed(challengeId)) {
            return Optional.empty();
        }
        String body = run(() -> redis.opsForValue().getAndDelete(key(challengeId)));
        String failures = body == null ? null : run(() -> redis.opsForValue().getAndDelete(failKey(challengeId)));
        return parse(body, failures);
    }

    @Override
    public void delete(String challengeId) {
        if (wellFormed(challengeId)) {
            run(() -> redis.delete(java.util.List.of(key(challengeId), failKey(challengeId))));
        }
    }

    private static Optional<Challenge> parse(String body, String failures) {
        if (body == null) {
            return Optional.empty();
        }
        try {
            Map<String, Object> m = JSONObjectUtils.parse(body);
            return Optional.of(new Challenge(UUID.fromString((String) m.get("u")), Purpose.valueOf((String) m.get("p")),
                    (String) m.get("c"), (String) m.get("i"), (String) m.get("a"),
                    failures == null ? 0 : Integer.parseInt(failures)));
        } catch (ParseException | RuntimeException e) {
            LOG.warn("Unreadable MFA challenge: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Mã bước là 43 ký tự base64url; mọi thứ khác bị bỏ qua mà không chạm Redis. */
    private static boolean wellFormed(String id) {
        return id != null && id.length() == 43 && id.chars().allMatch(ch -> Character.isLetterOrDigit(ch) || ch == '-' || ch == '_');
    }

    private static String key(String id) {
        return PREFIX + sha256(id);
    }

    private static String failKey(String id) {
        return PREFIX + sha256(id) + ":fail";
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T run(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            LOG.warn("MFA challenge store unavailable: {}", e.getClass().getSimpleName());
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE, "mfa challenge store", e);
        }
    }

    private static void run(Runnable call) {
        run(() -> {
            call.run();
            return null;
        });
    }
}
