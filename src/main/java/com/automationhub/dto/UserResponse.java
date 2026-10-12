package com.automationhub.dto;

import com.automationhub.entity.User;
import com.automationhub.enums.Role;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class UserResponse {

    private String id;
    private String email;
    private String name;
    private String role;

    public static UserResponse from(User user) {
        Role role = user.getRole();
        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .role(role != null ? role.name() : Role.USER.name())
                .build();
    }
}
