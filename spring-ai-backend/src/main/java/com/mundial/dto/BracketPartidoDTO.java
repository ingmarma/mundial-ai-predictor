package com.mundial.dto;

import java.math.BigDecimal;

/**
 * Un partido de eliminatoria con equipos ya definidos, para el bracket.
 * El frontend lo ubica en el árbol por su "id" (matchId del torneo).
 */
public record BracketPartidoDTO(
        Integer matchId,         // id del partido (= número de match del torneo)
        String ronda,            // R32, R16, QF, SF, FINAL, 3RD
        String local,
        String visitante,
        String estado,           // PROGRAMADO / FINALIZADO / EN_VIVO
        Integer golesLocal,
        Integer golesVisitante,
        BigDecimal probLocal,
        BigDecimal probEmpate,
        BigDecimal probVisitante,
        String marcadorProbable,
        String resultadoPredicho,
        String resultadoReal,    // 'L'/'V'/'E' si finalizó
        String ganador           // nombre del equipo ganador si finalizó, si no null
) {}