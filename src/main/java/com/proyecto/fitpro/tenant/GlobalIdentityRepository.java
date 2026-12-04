package com.proyecto.fitpro.tenant;

import org.springframework.data.jpa.repository.JpaRepository;

interface GlobalIdentityRepository extends JpaRepository<GlobalIdentity, Long> {}
