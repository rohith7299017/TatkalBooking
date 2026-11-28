package com.tatkal.auth_service.service;

import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ResponseStatus;

import com.tatkal.auth_service.dto.LoginRequestDTO;
import com.tatkal.auth_service.dto.LoginResponseDTO;
import com.tatkal.auth_service.dto.RegisterRequestDTO;
import com.tatkal.auth_service.dto.RegisterResponseDTO;
import com.tatkal.auth_service.entity.Role;
import com.tatkal.auth_service.entity.User;
import com.tatkal.auth_service.repositories.UserRepository;

@Service 
public class AuthService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository ur, PasswordEncoder pe){
        this.userRepository = ur;
        this.passwordEncoder = pe;
    }

    @Transactional 
    public RegisterResponseDTO register(RegisterRequestDTO requestDTO) throws EmailAlreadyExistsException{
        String normalizedEmail = requestDTO.email().trim().toLowerCase(Locale.ROOT);
        
        if(userRepository.existsByEmail(normalizedEmail)){
            throw new EmailAlreadyExistsException(normalizedEmail);
        }
        User user = new User();
        user.setName(requestDTO.name());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(requestDTO.password()));
        user.setPhone(requestDTO.phone());
        user.setRole(Role.PASSENGER);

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
            throw new EmailAlreadyExistsException(normalizedEmail);
        }
    }


    public LoginResponseDTO login(LoginRequestDTO requestDTO) throws InvalidPasswordException{
        if(!passwordEncoder.matches(requestDTO.password(), userRepository.findByEmail(requestDTO.email()).getPasswordHash())){
            throw new InvalidPasswordException();
        }

        return new LoginResponseDTO();
    }
}



@ResponseStatus(HttpStatus.CONFLICT)
class EmailAlreadyExistsException extends Exception{
    public EmailAlreadyExistsException(String message){
        super("email already exists" + message);
    }
}

@ResponseStatus(HttpStatus.CONFLICT)
class InvalidPasswordException extends Exception{
    public InvalidPasswordException(){
        super("Wrong Password");
    }
}

