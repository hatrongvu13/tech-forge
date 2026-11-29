package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.UserTokenEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TokenRepository {

    UserTokenEntity save(UserTokenEntity token);

    Optional<UserTokenEntity> findByHash(String tokenHash);

    /** Thu hồi một token nếu nó còn hiệu lực, trong một câu lệnh duy nhất. Trả 1 nếu thành công, 0 nếu đã bị thu hồi. */
    int revokeIfActive(UUID tokenId, Instant at);

    /** Thu hồi mọi token chưa thu hồi của phiên. Trả số token bị thu hồi. */
    int revokeAllOfSession(UUID sessionId, Instant at);
}
