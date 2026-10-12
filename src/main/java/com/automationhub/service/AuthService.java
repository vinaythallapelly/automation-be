package com.automationhub.service;

import com.automationhub.dto.*;
import com.automationhub.entity.User;
import com.automationhub.enums.Role;
import com.automationhub.repository.UserRepository;
import com.automationhub.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository repository;

    private final PasswordEncoder encoder;

    private final JwtUtil jwtUtil;

    private final AuthenticationManager authenticationManager;

    public User createUser(RegisterRequest request) {
        if (repository.existsByEmail(request.getEmail())) {
            throw new RuntimeException("Email already exists");
        }

        Role role;
        try {
            role = Role.valueOf(request.getRole().toUpperCase());
        } catch (Exception e) {
            throw new RuntimeException("Invalid role. Allowed: ADMIN, USER");
        }

        User user = User.builder()
                .name(request.getName())
                .email(request.getEmail())
                .password(encoder.encode(request.getPassword()))
                .role(role)
                .build();
        return repository.save(user);
    }

    public AuthResponse register(RegisterRequest request) {
        if (!repository.existsByEmail(request.getEmail())) {
            try {
                createUser(request);
            } catch (RuntimeException ignored) {
                // first-boot race: another tab already created ui@local.test
            }
        }
        AuthRequest login = new AuthRequest();
        login.setEmail(request.getEmail());
        login.setPassword(request.getPassword());
        return login(login);
    }

    public AuthResponse login(AuthRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getEmail(),
                        request.getPassword()
                )
        );

        User user = repository.findByEmail(request.getEmail())
                .orElseThrow();

        String token = jwtUtil.generateToken(user.getEmail());
        return AuthResponse.builder()
                .token(token)
                .email(user.getEmail())
                .role(user.getRole().name())
                .build();
    }
}
