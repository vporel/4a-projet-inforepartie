package com.inforepartie.projet.web.mapper;

import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.web.dto.UserResponse;
import com.inforepartie.projet.web.dto.UserRegistrationForm;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface UserMapper {

    UserResponse toUserResponse(User user);
}
