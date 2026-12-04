package com.proyecto.fitpro.tenant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface TenantMembershipRepository extends JpaRepository<TenantMembership, Long> {

    String ACTIVE_MEMBERSHIPS = """
        select membership from TenantMembership membership
        join fetch membership.tenant gym
        join membership.identity account
        where account.id = :identityId
          and account.credentialVersion = :credentialVersion
          and account.status = :identityStatus
          and gym.status = :tenantStatus
          and membership.status = :membershipStatus
        """;

    @Query(ACTIVE_MEMBERSHIPS + " and gym.slug = :slug")
    Optional<TenantMembership> findAuthorizedMembership(
        long identityId, long credentialVersion, String slug, GlobalIdentity.Status identityStatus,
        Tenant.Status tenantStatus, TenantMembership.Status membershipStatus
    );

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query(ACTIVE_MEMBERSHIPS + " and gym.slug = :slug")
    Optional<TenantMembership> lockAuthorizedMembership(
        long identityId, long credentialVersion, String slug, GlobalIdentity.Status identityStatus,
        Tenant.Status tenantStatus, TenantMembership.Status membershipStatus
    );

    @Query(ACTIVE_MEMBERSHIPS + " order by gym.slug")
    List<TenantMembership> findAvailableMemberships(
        long identityId, long credentialVersion, GlobalIdentity.Status identityStatus,
        Tenant.Status tenantStatus, TenantMembership.Status membershipStatus
    );

    boolean existsByIdentity_IdAndTenant_Id(long identityId, long tenantId);
}
