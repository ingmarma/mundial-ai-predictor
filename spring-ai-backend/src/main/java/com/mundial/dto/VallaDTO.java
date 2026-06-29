package com.mundial.dto;

/**
 * Fila de la tabla "valla menos vencida": goles en contra por selección,
 * solo de partidos FINALIZADOS. Se calcula al vuelo.
 */
public record VallaDTO(
        String equipo,
        int jugados,
        int golesEnContra,
        int vallasInvictas   // partidos sin recibir goles (clean sheets)
) {}
