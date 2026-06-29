package com.mundial.dto;

/**
 * Una fila de la tabla de posiciones de un grupo: estadísticas reales
 * acumuladas de una selección según los partidos ya finalizados.
 *
 * Solo cuenta partidos FINALIZADOS — es la tabla real, no proyectada.
 */
public record PosicionDTO(
        String equipo,
        int puntos,
        int jugados,
        int ganados,
        int empatados,
        int perdidos,
        int golesFavor,
        int golesContra,
        int diferencia
) {}
