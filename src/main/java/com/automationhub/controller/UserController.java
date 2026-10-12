package com.automationhub.controller;

import com.automationhub.dto.RegisterRequest;
import com.automationhub.dto.UserResponse;
import com.automationhub.dto.UserUpdateRequest;
import com.automationhub.entity.User;
import com.automationhub.enums.Role;
import com.automationhub.repository.UserRepository;
import com.automationhub.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository repository;
    private final AuthService authService;

    @GetMapping
    public List<UserResponse> getAllUsers() {
        return repository.findAll().stream().map(UserResponse::from).toList();
    }

    @GetMapping("/{id}")
    public UserResponse getUser(@PathVariable String id) {
        return UserResponse.from(repository.findById(id).orElseThrow());
    }

    @PostMapping
    public UserResponse createUser(@RequestBody RegisterRequest request) {
        return UserResponse.from(authService.createUser(request));
    }

    @PutMapping("/{id}")
    public UserResponse updateUser(
            @PathVariable String id,
            @RequestBody UserUpdateRequest request) {

        User user = repository.findById(id).orElseThrow();
        if (request.getName() != null) {
            user.setName(request.getName());
        }
        if (StringUtils.hasText(request.getRole())) {
            user.setRole(Role.valueOf(request.getRole().toUpperCase()));
        }
        return UserResponse.from(repository.save(user));
    }

    @DeleteMapping("/{id}")
    public void deleteUser(@PathVariable String id) {
        repository.deleteById(id);
    }
}
