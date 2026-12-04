package com.proyecto.fitpro.tenant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface GlobalIdentityRepository extends JpaRepository<GlobalIdentity, Long> {

    Optional<GlobalIdentity> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from GlobalIdentity account where account.email = :email")
    Optional<GlobalIdentity> lockByEmail(String email);

    boolean existsByIdAndStatusAndCredentialVersion(long id, GlobalIdentity.Status status, long credentialVersion);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from GlobalIdentity account where account.id = :id")
    Optional<GlobalIdentity> lockById(long id);
}
