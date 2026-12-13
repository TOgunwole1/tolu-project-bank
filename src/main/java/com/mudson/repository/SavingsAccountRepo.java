package com.mudson.repository;

import com.mudson.entity.SavingsAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repository for SavingsAccount. Spring Data generates the implementation from the method names.
 * Inherited from JpaRepository: save, findById, findAll, deleteById, count, ...
 */
public interface SavingsAccountRepo extends JpaRepository<SavingsAccount, Long> {

    /** All savings accounts owned by a user ("user.id" in the entity). */
    List<SavingsAccount> findByUserId(Long userId);

    Optional<SavingsAccount> findByAccountNumber(String accountNumber);

    Boolean existsByAccountNumber(String accountNumber);

    /**
     * Find an account by id, locking the row (SELECT ... FOR UPDATE)
     * so concurrent deposits/withdrawals can't overwrite each other.
     * Must be called inside a transaction. For a plain read use findById.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM SavingsAccount a WHERE a.id = :id")
    Optional<SavingsAccount> findByIdForUpdate(@Param("id") Long id);

    /** Same as findByAccountNumber, but locks the row. Must be called inside a transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM SavingsAccount a WHERE a.accountNumber = :accountNumber")
    Optional<SavingsAccount> findByAccountNumberForUpdate(@Param("accountNumber") String accountNumber);
}
