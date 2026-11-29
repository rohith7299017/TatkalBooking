package com.tatkal.auth_service.service;

import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.tatkal.auth_service.dto.LoginRequestDTO;
import com.tatkal.auth_service.dto.LoginResponseDTO;
import com.tatkal.auth_service.dto.RegisterRequestDTO;
import com.tatkal.auth_service.dto.RegisterResponseDTO;
import com.tatkal.auth_service.entity.Role;
import com.tatkal.auth_service.entity.User;
import com.tatkal.auth_service.exception.EmailAlreadyExistsException;
import com.tatkal.auth_service.exception.InvalidCredentialsException;
import com.tatkal.auth_service.repository.UserRepository;
import com.tatkal.auth_service.security.JwtService;

@Service 
public class AuthService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService){
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional 
    public RegisterResponseDTO register(RegisterRequestDTO requestDTO){
        String normalizedEmail = requestDTO.email().trim().toLowerCase(Locale.ROOT);
        
        if(userRepository.existsByEmail(normalizedEmail)){
            throw new EmailAlreadyExistsException("email already exists");
        }
        User user = new User();
        user.setName(requestDTO.name());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(requestDTO.password()));
        user.setPhone(requestDTO.phone());
        user.setRole(Role.PASSENGER);
        user.setEnabled(true);

        try{
            User savedUser = userRepository.saveAndFlush(user);
            return new RegisterResponseDTO(
                savedUser.getId(),
                savedUser.getName(),
                savedUser.getEmail(),
                savedUser.getRole()
            );
        }
        catch(DataIntegrityViolationException  e){
            throw new EmailAlreadyExistsException("email already exists");
        }
    }


    public LoginResponseDTO login(LoginRequestDTO requestDTO) throws InvalidCredentialsException{
        String normalizedEmail = requestDTO.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(normalizedEmail).orElseThrow(() -> new InvalidCredentialsException());
        if(passwordEncoder.matches(requestDTO.password(),user.getPasswordHash()) == false || user.isEnabled() == false){
            throw new InvalidCredentialsException();
        }
        String accessToken = jwtService.generateAccessToken(user);
        return new LoginResponseDTO(
            accessToken,
            null,
            "Bearer",
            jwtService.getAccessTokenTtlSeconds()
        );
    }
}


