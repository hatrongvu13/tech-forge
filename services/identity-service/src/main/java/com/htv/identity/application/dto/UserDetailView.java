package com.htv.identity.application.dto;

import java.util.List;

/** Chi tiết một người dùng: thông tin và mọi lần gán role (mới nhất trước). */
public record UserDetailView(UserView user, List<AssignmentView> roles) {

    public UserDetailView {
        roles = List.copyOf(roles);
    }
}
