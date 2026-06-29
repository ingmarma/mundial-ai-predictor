package com.mundial.dto;

/**
 * Fila de la tabla de goleadores: jugador, su selección y total de goles.
 * Los autogoles no se cuentan (se filtran en la consulta).
 */
public record GoleadorDTO(
        String jugador,
        String equipo,
        int goles
) {}
