package com.mundial.models;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Selección nacional. Mapea la tabla {@code equipos}.
 */
@Entity
@Table(name = "equipos")
public class Equipo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "api_team_id")
    private Integer apiTeamId;

    @Column(nullable = false, unique = true)
    private String nombre;

    @Column(name = "codigo_fifa", length = 3)
    private String codigoFifa;

    private String confederacion;

    @Column(name = "elo_actual", nullable = false)
    private BigDecimal eloActual;

    @Column(name = "elo_inicial", nullable = false)
    private BigDecimal eloInicial;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "actualizado_en")
    private OffsetDateTime actualizadoEn;

    // --- getters / setters ---
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Integer getApiTeamId() { return apiTeamId; }
    public void setApiTeamId(Integer apiTeamId) { this.apiTeamId = apiTeamId; }

    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }

    public String getCodigoFifa() { return codigoFifa; }
    public void setCodigoFifa(String codigoFifa) { this.codigoFifa = codigoFifa; }

    public String getConfederacion() { return confederacion; }
    public void setConfederacion(String confederacion) { this.confederacion = confederacion; }

    public BigDecimal getEloActual() { return eloActual; }
    public void setEloActual(BigDecimal eloActual) { this.eloActual = eloActual; }

    public BigDecimal getEloInicial() { return eloInicial; }
    public void setEloInicial(BigDecimal eloInicial) { this.eloInicial = eloInicial; }

    public String getLogoUrl() { return logoUrl; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }

    public OffsetDateTime getActualizadoEn() { return actualizadoEn; }
    public void setActualizadoEn(OffsetDateTime actualizadoEn) { this.actualizadoEn = actualizadoEn; }
}
