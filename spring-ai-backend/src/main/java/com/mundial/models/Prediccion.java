package com.mundial.models;

import jakarta.persistence.*;
import java.math.BigDecimal;

/**
 * Predicción 1X2 asociada a un partido. Mapea la tabla {@code predicciones}.
 */
@Entity
@Table(name = "predicciones")
public class Prediccion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "partido_id", nullable = false, unique = true)
    private Partido partido;

    @Column(name = "prob_local", nullable = false)
    private BigDecimal probLocal;

    @Column(name = "prob_empate", nullable = false)
    private BigDecimal probEmpate;

    @Column(name = "prob_visitante", nullable = false)
    private BigDecimal probVisitante;

    @Column(name = "xg_local", nullable = false)
    private BigDecimal xgLocal;

    @Column(name = "xg_visitante", nullable = false)
    private BigDecimal xgVisitante;

    @Column(name = "marcador_probable")
    private String marcadorProbable;

    @Column(name = "resultado_predicho", nullable = false)
    private String resultadoPredicho;

    @Column(name = "acierto_1x2")
    private Boolean acierto1x2;

    @Column(name = "acierto_marcador")
    private Boolean aciertoMarcador;

    @Column(name = "brier_score")
    private BigDecimal brierScore;

    // --- getters / setters ---
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }

    public Partido getPartido() { return partido; }
    public void setPartido(Partido partido) { this.partido = partido; }

    public BigDecimal getProbLocal() { return probLocal; }
    public void setProbLocal(BigDecimal probLocal) { this.probLocal = probLocal; }

    public BigDecimal getProbEmpate() { return probEmpate; }
    public void setProbEmpate(BigDecimal probEmpate) { this.probEmpate = probEmpate; }

    public BigDecimal getProbVisitante() { return probVisitante; }
    public void setProbVisitante(BigDecimal probVisitante) { this.probVisitante = probVisitante; }

    public BigDecimal getXgLocal() { return xgLocal; }
    public void setXgLocal(BigDecimal xgLocal) { this.xgLocal = xgLocal; }

    public BigDecimal getXgVisitante() { return xgVisitante; }
    public void setXgVisitante(BigDecimal xgVisitante) { this.xgVisitante = xgVisitante; }

    public String getMarcadorProbable() { return marcadorProbable; }
    public void setMarcadorProbable(String marcadorProbable) { this.marcadorProbable = marcadorProbable; }

    public String getResultadoPredicho() { return resultadoPredicho; }
    public void setResultadoPredicho(String resultadoPredicho) { this.resultadoPredicho = resultadoPredicho; }

    public Boolean getAcierto1x2() { return acierto1x2; }
    public void setAcierto1x2(Boolean acierto1x2) { this.acierto1x2 = acierto1x2; }

    public Boolean getAciertoMarcador() { return aciertoMarcador; }
    public void setAciertoMarcador(Boolean aciertoMarcador) { this.aciertoMarcador = aciertoMarcador; }

    public BigDecimal getBrierScore() { return brierScore; }
    public void setBrierScore(BigDecimal brierScore) { this.brierScore = brierScore; }
}
