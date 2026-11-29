package com.htv.identity.application.usecase;

import com.htv.identity.application.port.PublicKeySet;
import org.springframework.stereotype.Service;

/** Trả JWKS để Gateway và service kiểm chữ ký access token. */
@Service
public class GetPublicKeysUseCase {

    private final PublicKeySet keys;

    public GetPublicKeysUseCase(PublicKeySet keys) {
        this.keys = keys;
    }

    public String execute() {
        return keys.toJson();
    }
}
