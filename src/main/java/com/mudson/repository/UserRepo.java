package com.mudson.repository;

import com.mudson.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repository for User. Spring Data generates the implementation from the method names.
 */
public interface UserRepo extends JpaRepository<User, Long> {

    List<User> findByFirstName(String firstName);

    Boolean existsByEmail(String email);
    Boolean existsByPhone(String phone);
    Boolean existsByAddress(String address);
    Boolean existsByAccountNumber(String accountNumber);

    /**
     * Find a user by id, locking the row (SELECT ... FOR UPDATE)
     * so concurrent deposits/withdrawals on the same account can't overwrite each other.
     * Must be called inside a transaction. For a plain read use findById.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    /** Cheapest possible round trip to the database, for the health check. */
    @Query(value = "SELECT 1", nativeQuery = true)
    Integer ping();
}
