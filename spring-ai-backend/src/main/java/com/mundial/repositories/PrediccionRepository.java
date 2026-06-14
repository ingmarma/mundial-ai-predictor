package com.mundial.repositories;

import com.mundial.models.Prediccion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PrediccionRepository extends JpaRepository<Prediccion, Integer> {

    /**
     * Métricas globales de precisión, vía SQL nativo (FILTER es propio de PostgreSQL).
     * Devuelve un array: [evaluadas, aciertos1x2, aciertosMarcador, brierMedio].
     */
    @Query(value = """
        SELECT
            COUNT(*) FILTER (WHERE acierto_1x2 IS NOT NULL)   AS evaluadas,
            COUNT(*) FILTER (WHERE acierto_1x2 IS TRUE)       AS aciertos_1x2,
            COUNT(*) FILTER (WHERE acierto_marcador IS TRUE)  AS aciertos_marcador,
            COALESCE(AVG(brier_score) FILTER (WHERE acierto_1x2 IS NOT NULL), 0) AS brier_medio
        FROM predicciones
        """, nativeQuery = true)
    Object[] metricasGlobales();
}
