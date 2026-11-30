package com.htv.identity.application.dto;

import com.htv.identity.domain.model.authorization.PermissionEntity;

/** Một quyền trong danh mục. {@code active = false}: service không còn khai báo, không cấp cho ai. */
public record PermissionView(String code, String description, String serviceName, boolean active) {

    public static PermissionView of(PermissionEntity p) {
        return new PermissionView(p.getCode(), p.getDescription(), p.getServiceName(), p.isActive());
    }
}
