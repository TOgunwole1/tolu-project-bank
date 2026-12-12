package com.mudson.service;

import com.mudson.entity.Login;

import java.util.Optional;

public interface LoginService {
    Optional<Login> findByUsername(String username);
    boolean existsByUsername(String username);
    Login save(Login login);
    boolean authenticate(String username, String rawPassword);
}
