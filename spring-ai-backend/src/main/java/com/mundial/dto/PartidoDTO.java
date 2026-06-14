package com.mundial.dto;

import com.mundial.models.Partido;
import com.mundial.models.Prediccion;

import java.math.BigDecimal;

/**
 * Vista enriquecida de un partido para el frontend: combina datos del partido,
 * la predicción y (cuando se pide) la narrativa generada por IA.
 */
public record PartidoDTO(
        Integer id,
        String local,
        String visitante,
        String localLogo,
        String visitanteLogo,
        String fecha,
        String ronda,
        String estado,
        BigDecimal eloLocal,
        BigDecimal eloVisitante,
        // Predicción
        BigDecimal probLocal,
        BigDecimal probEmpate,
        BigDecimal probVisitante,
        String marcadorProbable,
        String resultadoPredicho,
        // Realidad (si finalizó)
        Integer golesLocal,
        Integer golesVisitante,
        String resultadoReal,
        Boolean acierto1x2,
        // Narrativa IA (opcional)
        String narrativa
) {
    public static PartidoDTO de(Partido p, String narrativa) {
        Prediccion pr = p.getPrediccion();
        return new PartidoDTO(
                p.getId(),
                p.getLocal().getNombre(),
                p.getVisitante().getNombre(),
                p.getLocal().getLogoUrl(),
                p.getVisitante().getLogoUrl(),
                p.getFecha() != null ? p.getFecha().toString() : null,
                p.getRonda(),
                p.getEstado(),
                p.getLocal().getEloActual(),
                p.getVisitante().getEloActual(),
                pr != null ? pr.getProbLocal() : null,
                pr != null ? pr.getProbEmpate() : null,
                pr != null ? pr.getProbVisitante() : null,
                pr != null ? pr.getMarcadorProbable() : null,
                pr != null ? pr.getResultadoPredicho() : null,
                p.getGolesLocal(),
                p.getGolesVisitante(),
                p.getResultadoReal(),
                pr != null ? pr.getAcierto1x2() : null,
                narrativa
        );
    }

    public static PartidoDTO de(Partido p) {
        return de(p, null);
    }
}
