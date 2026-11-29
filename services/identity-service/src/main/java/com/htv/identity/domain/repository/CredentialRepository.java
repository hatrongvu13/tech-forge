package com.htv.identity.domain.repository;

import com.htv.identity.domain.model.identity.UserCredentialEntity;
import java.util.Optional;
import java.util.UUID;

public interface CredentialRepository {

    UserCredentialEntity save(UserCredentialEntity credential);

    Optional<UserCredentialEntity> findLocalByUserId(UUID userId);
}
