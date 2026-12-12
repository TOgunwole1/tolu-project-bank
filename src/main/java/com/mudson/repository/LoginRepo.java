package com.mudson.repository;

import com.mudson.entity.Login;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LoginRepo extends JpaRepository<Login, Long> {
    Optional<Login> findByUsername(String username);
    boolean existsByUsername(String username);
}
