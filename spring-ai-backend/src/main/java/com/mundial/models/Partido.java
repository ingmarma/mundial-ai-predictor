package com.mundial.models;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * Partido del Mundial. Mapea la tabla {@code partidos}.
 */
@Entity
@Table(name = "partidos")
public class Partido {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "api_fixture_id")
    private Integer apiFixtureId;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "equipo_local_id", nullable = false)
    private Equipo local;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "equipo_visitante_id", nullable = false)
    private Equipo visitante;

    @Column(nullable = false)
    private OffsetDateTime fecha;

    private String ronda;
    private String estadio;
    private String ciudad;

    @Column(nullable = false)
    private String estado;

    @Column(name = "goles_local")
    private Integer golesLocal;

    @Column(name = "goles_visitante")
    private Integer golesVisitante;

    @Column(name = "resultado_real")
    private String resultadoReal;

    @OneToOne(mappedBy = "partido", fetch = FetchType.EAGER)
    private Prediccion prediccion;

    // --- getters / setters ---
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Integer getApiFixtureId() { return apiFixtureId; }
    public void setApiFixtureId(Integer apiFixtureId) { this.apiFixtureId = apiFixtureId; }

    public Equipo getLocal() { return local; }
    public void setLocal(Equipo local) { this.local = local; }

    public Equipo getVisitante() { return visitante; }
    public void setVisitante(Equipo visitante) { this.visitante = visitante; }

    public OffsetDateTime getFecha() { return fecha; }
    public void setFecha(OffsetDateTime fecha) { this.fecha = fecha; }

    public String getRonda() { return ronda; }
    public void setRonda(String ronda) { this.ronda = ronda; }

    public String getEstadio() { return estadio; }
    public void setEstadio(String estadio) { this.estadio = estadio; }

    public String getCiudad() { return ciudad; }
    public void setCiudad(String ciudad) { this.ciudad = ciudad; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }

    public Integer getGolesLocal() { return golesLocal; }
    public void setGolesLocal(Integer golesLocal) { this.golesLocal = golesLocal; }

    public Integer getGolesVisitante() { return golesVisitante; }
    public void setGolesVisitante(Integer golesVisitante) { this.golesVisitante = golesVisitante; }

    public String getResultadoReal() { return resultadoReal; }
    public void setResultadoReal(String resultadoReal) { this.resultadoReal = resultadoReal; }

    public Prediccion getPrediccion() { return prediccion; }
    public void setPrediccion(Prediccion prediccion) { this.prediccion = prediccion; }
}
