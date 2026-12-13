package com.mudson.repository;

import com.mudson.entity.CheckingAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repository for CheckingAccount. Spring Data generates the implementation from the method names.
 * Inherited from JpaRepository: save, findById, findAll, deleteById, count, ...
 */
public interface CheckingAccountRepo extends JpaRepository<CheckingAccount, Long> {

    /** All checking accounts owned by a user ("user.id" in the entity). */
    List<CheckingAccount> findByUserId(Long userId);

    Optional<CheckingAccount> findByAccountNumber(String accountNumber);

    Boolean existsByAccountNumber(String accountNumber);

    /**
     * Find an account by id, locking the row (SELECT ... FOR UPDATE)
     * so concurrent deposits/withdrawals can't overwrite each other.
     * Must be called inside a transaction. For a plain read use findById.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM CheckingAccount a WHERE a.id = :id")
    Optional<CheckingAccount> findByIdForUpdate(@Param("id") Long id);

    /** Same as findByAccountNumber, but locks the row. Must be called inside a transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM CheckingAccount a WHERE a.accountNumber = :accountNumber")
    Optional<CheckingAccount> findByAccountNumberForUpdate(@Param("accountNumber") String accountNumber);
}
