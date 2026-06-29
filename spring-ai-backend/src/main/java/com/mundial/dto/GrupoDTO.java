package com.mundial.dto;

import java.util.List;

/**
 * Un grupo del Mundial con su tabla de posiciones ya ordenada
 * (por puntos, luego diferencia de gol, luego goles a favor).
 */
public record GrupoDTO(
        String grupo,                 // "A", "B", ...
        List<PosicionDTO> posiciones  // ordenadas de 1° a último
) {}
