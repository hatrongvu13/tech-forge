package com.htv.identity.application.port;

/** Các khóa công khai dùng để kiểm chữ ký access token (JWKS). Không bao giờ chứa phần khóa riêng. */
public interface PublicKeySet {

    /** JSON theo RFC 7517: {@code {"keys":[...]}}. */
    String toJson();
}
