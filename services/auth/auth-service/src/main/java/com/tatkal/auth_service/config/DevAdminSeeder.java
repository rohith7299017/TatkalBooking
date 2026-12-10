package com.tatkal.auth_service.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.tatkal.auth_service.entity.Role;
import com.tatkal.auth_service.entity.User;
import com.tatkal.auth_service.repository.UserRepository;

// DEV ONLY. The @Profile means this bean does not exist in prod, so a production
// deployment can never auto-create an admin from environment variables.
@Component
@Profile("dev")
public class DevAdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevAdminSeeder.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;

    public DevAdminSeeder(UserRepository userRepository,
                          PasswordEncoder passwordEncoder,
                          @Value("${ADMIN_EMAIL:}") String adminEmail,
                          @Value("${ADMIN_PASSWORD:}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminEmail.isBlank() || adminPassword.isBlank()) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set; skipping dev admin creation");
            return;
        }

        String email = adminEmail.trim().toLowerCase();   // same normalization as registration
        if (userRepository.existsByEmail(email)) {
            return;                                        // never overwrite an existing account
        }

        User admin = new User();
        admin.setName("Admin");
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(adminPassword));
        admin.setRole(Role.ADMIN);
        admin.setEnabled(true);
        userRepository.save(admin);

        // Log the email only. The password must never reach a log.
        log.info("Created dev admin account for {}", email);
    }
}