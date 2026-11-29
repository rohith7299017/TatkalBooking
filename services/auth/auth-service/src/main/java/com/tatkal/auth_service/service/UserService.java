package com.tatkal.auth_service.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import com.tatkal.auth_service.dto.PageResponseDTO;
import com.tatkal.auth_service.dto.UpdateProfileRequestDTO;
import com.tatkal.auth_service.dto.UserResponseDTO;
import com.tatkal.auth_service.entity.User;
import com.tatkal.auth_service.exception.InvalidTokenException;
import com.tatkal.auth_service.repository.UserRepository;

@Service
public class UserService {
    private static final int MAX_PAGE_SIZE = 50;

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getProfile(Long userId) {
        return UserResponseDTO.from(loadActiveUser(userId));
    }

    @Transactional
    public UserResponseDTO updateProfile(Long userId, UpdateProfileRequestDTO request) {
        User user = loadActiveUser(userId);
        user.setName(request.name().trim());
        // PUT semantics: phone is replaced. Blank or null clears it.
        String phone = request.phone();
        user.setPhone(phone == null || phone.isBlank() ? null : phone.trim());
        // updated_at is refreshed by the entity's @PreUpdate hook.
        return UserResponseDTO.from(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public PageResponseDTO<UserResponseDTO> listUsers(int page, int size) {
        // Clamp instead of trusting the caller: negative pages become 0 and
        // size is held between 1 and 50, so ?size=500 can never dump the table.
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    
        // Sorting by id keeps paging stable. Without a sort, rows can repeat or vanish between pages.
        PageRequest request = PageRequest.of(safePage, safeSize, Sort.by("id").ascending());
        return PageResponseDTO.from(userRepository.findAll(request).map(UserResponseDTO::from));
    }
    

    // Reload from the database on every call: the token only proves who the caller WAS
    // when it was issued. The user may have been disabled or removed since.
    private User loadActiveUser(Long userId) {
        return userRepository.findById(userId)
                .filter(User::isEnabled)
                .orElseThrow(InvalidTokenException::new);
    }
}