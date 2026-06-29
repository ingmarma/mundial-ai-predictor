package com.mundial.models;

import jakarta.persistence.*;

/**
 * Un gol anotado en un partido. Mapea la tabla {@code goles}.
 * Entidad mínima: las tablas (goleadores) se consultan vía SQL nativo agregado;
 * esta clase existe para que Spring Data JPA tenga un tipo de referencia.
 */
@Entity
@Table(name = "goles")
public class Gol {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "partido_id", nullable = false)
    private Integer partidoId;

    @Column(name = "equipo_id", nullable = false)
    private Integer equipoId;

    @Column(nullable = false)
    private String jugador;

    private String minuto;

    @Column(name = "en_contra", nullable = false)
    private boolean enContra;

    public Integer getId() { return id; }
    public Integer getPartidoId() { return partidoId; }
    public Integer getEquipoId() { return equipoId; }
    public String getJugador() { return jugador; }
    public String getMinuto() { return minuto; }
    public boolean isEnContra() { return enContra; }
}
