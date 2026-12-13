package com.mudson.repository;

import com.mudson.entity.TransactionLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TransactionLogRepo extends JpaRepository<TransactionLog, Long> {
    List<TransactionLog> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** One account's transactions, newest first. */
    List<TransactionLog> findByAccountNumberOrderByCreatedAtDesc(String accountNumber);
}
