package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.UserEntity;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository {

    UserEntity save(UserEntity user);

    Optional<UserEntity> findById(UUID id);

    /** Tìm không phân biệt hoa thường (khớp index {@code lower(username)}). */
    Optional<UserEntity> findByUsername(String username);

    boolean existsAny();
}
