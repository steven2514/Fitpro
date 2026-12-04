package com.proyecto.fitpro.repository;

import com.proyecto.fitpro.model.Clase;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface ClaseRepository extends JpaRepository<Clase, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select clase from Clase clase where clase.idClase = :id")
    Optional<Clase> lockById(Integer id);

    @Query("select count(cliente) from Clase clase join clase.clientes cliente where clase.idClase = :id")
    long countInscritos(Integer id);
    long countByEntrenador_IdEntrenador(Integer idEntrenador);
    List<Clase> findByEntrenador_IdEntrenador(Integer idEntrenador);
}
