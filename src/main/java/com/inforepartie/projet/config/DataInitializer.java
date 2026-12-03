package com.inforepartie.projet.config;

import com.inforepartie.projet.domain.entity.Role;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private static final String ADMIN_USERNAME = "admin";
    private static final String ADMIN_EMAIL = "admin@gmail.com";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    @Value("${app.admin.password}")
    private String adminPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepository.existsByUsername(ADMIN_USERNAME)) {
            return;
        }
        if(adminPassword == null || adminPassword.isBlank()){
            throw new IllegalStateException("Admin password must be set in application properties");
        }
        User user = new com.inforepartie.projet.domain.entity.User();
        user.setUsername(ADMIN_USERNAME);
        user.setEmail(ADMIN_EMAIL);
        user.setPasswordHash(passwordEncoder.encode(adminPassword));
        user.setRole(Role.ADMIN);
        userRepository.save(user);
    }
}
