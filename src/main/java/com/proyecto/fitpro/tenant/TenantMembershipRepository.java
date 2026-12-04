package com.proyecto.fitpro.tenant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface TenantMembershipRepository extends JpaRepository<TenantMembership, Long> {

    @Query("""
        select membership from TenantMembership membership
        join fetch membership.tenant gym
        join membership.identity account
        where account.id = :identityId
          and account.status = :identityStatus
          and gym.slug = :slug
          and gym.status = :tenantStatus
          and membership.status = :membershipStatus
        """)
    Optional<TenantMembership> findAuthorizedMembership(
        long identityId, String slug, GlobalIdentity.Status identityStatus,
        Tenant.Status tenantStatus, TenantMembership.Status membershipStatus
    );
}
