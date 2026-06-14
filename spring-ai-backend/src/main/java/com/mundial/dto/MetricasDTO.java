package com.mundial.dto;

/**
 * Métricas agregadas de desempeño del modelo predictivo.
 */
public record MetricasDTO(
        long partidosEvaluados,
        long aciertos1x2,
        long aciertosMarcador,
        double precision1x2,     // porcentaje 0-100
        double brierMedio
) {}
