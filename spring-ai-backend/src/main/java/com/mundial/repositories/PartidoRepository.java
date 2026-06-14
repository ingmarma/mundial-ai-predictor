package com.mundial.repositories;

import com.mundial.models.Partido;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface PartidoRepository extends JpaRepository<Partido, Integer> {

    List<Partido> findByEstadoOrderByFechaAsc(String estado);

    @Query("SELECT p FROM Partido p ORDER BY p.fecha ASC")
    List<Partido> findAllOrderByFecha();

    @Query("SELECT p FROM Partido p WHERE p.prediccion IS NOT NULL ORDER BY p.fecha ASC")
    List<Partido> findConPrediccion();
}
