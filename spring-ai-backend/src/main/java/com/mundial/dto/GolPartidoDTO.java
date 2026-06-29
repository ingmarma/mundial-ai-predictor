package com.mundial.dto;

/**
 * Un gol dentro de un partido, para mostrar quién marcó y en qué minuto.
 * lado = "L" (local) o "V" (visitante), ya resuelto por el backend.
 */
public record GolPartidoDTO(
        String lado,
        String jugador,
        String minuto,
        boolean enContra
) {}
