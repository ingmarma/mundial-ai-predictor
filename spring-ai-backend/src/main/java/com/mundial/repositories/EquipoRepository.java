package com.mundial.repositories;

import com.mundial.models.Equipo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EquipoRepository extends JpaRepository<Equipo, Integer> {

    List<Equipo> findAllByOrderByEloActualDesc();
}
