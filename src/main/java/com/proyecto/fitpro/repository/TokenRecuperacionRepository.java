package com.proyecto.fitpro.repository;

import com.proyecto.fitpro.model.TokenRecuperacion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface TokenRecuperacionRepository extends JpaRepository<TokenRecuperacion, Integer> {
    Optional<TokenRecuperacion> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select token from TokenRecuperacion token where token.tokenHash = :tokenHash")
    Optional<TokenRecuperacion> lockByTokenHash(String tokenHash);
    List<TokenRecuperacion> findByTipoUsuarioAndIdUsuarioAndUsadoFalse(TokenRecuperacion.TipoUsuario tipo, Integer idUsuario);
}
