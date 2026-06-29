package com.mundial.dto;

/**
 * Datos resaltantes de la jornada / torneo hasta ahora, calculados al vuelo
 * desde los partidos finalizados. Cada campo es una "tarjeta" de estadística.
 */
public record DestacadosDTO(
        int totalGoles,            // goles totales en partidos jugados
        int partidosJugados,
        double promedioGoles,      // goles por partido
        String partidoMasGoles,    // "USA 4-1 Paraguay (5 goles)"
        String mayorGoleada,       // "USA 4-1 Paraguay (+3)"
        String goleadorTop,        // "F. Balogun (2)"
        int vallasInvictas         // total de clean sheets en el torneo
) {}
