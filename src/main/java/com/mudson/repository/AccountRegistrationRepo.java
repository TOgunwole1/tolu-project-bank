package com.mudson.repository;

import com.mudson.entity.AccountRegistration;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for account_registry. The id is the account number,
 * so existsById(number) says whether any checking or savings account already uses it.
 */
public interface AccountRegistrationRepo extends JpaRepository<AccountRegistration, String> {
}
