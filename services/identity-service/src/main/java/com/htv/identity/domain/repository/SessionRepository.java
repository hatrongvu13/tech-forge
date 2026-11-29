package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.UserSessionEntity;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository {

    UserSessionEntity save(UserSessionEntity session);

    Optional<UserSessionEntity> findById(UUID id);
}
