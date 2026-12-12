package com.mudson.service;

import com.mudson.entity.Login;
import com.mudson.repository.LoginRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class LoginServiceImpl implements LoginService {
    private final LoginRepo loginRepo;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Autowired
    public LoginServiceImpl(LoginRepo loginRepo) {
        this.loginRepo = loginRepo;
    }

    @Override
    public Optional<Login> findByUsername(String username) {
        return loginRepo.findByUsername(username);
    }

    @Override
    public boolean existsByUsername(String username) {
        return loginRepo.existsByUsername(username);
    }

    @Override
    public Login save(Login login) {
        // Hash the password before saving
        login.setPassword(passwordEncoder.encode(login.getPassword()));
        return loginRepo.save(login);
    }

    @Override
    public boolean authenticate(String username, String rawPassword) {
        return loginRepo.findByUsername(username)
                .filter(Login::isEnabled)
                .filter(login -> !login.isLocked())
                .map(login -> passwordEncoder.matches(rawPassword, login.getPassword()))
                .orElse(false);
    }
}
