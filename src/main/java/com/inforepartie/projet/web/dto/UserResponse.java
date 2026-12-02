package com.inforepartie.projet.web.dto;

import com.inforepartie.projet.domain.entity.Role;

public record UserResponse(
        String username,
        String email,
        Role role
) {
}
