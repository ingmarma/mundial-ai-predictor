package com.mundial.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

/**
 * Consultas agregadas sobre la tabla de goles.
 * Las consultas reales son nativas y devuelven proyecciones.
 */
public interface GolRepository extends JpaRepository<com.mundial.models.Gol, Integer> {

    /**
     * Tabla de goleadores: jugador, su selección y total de goles.
     * Unifica variantes del mismo jugador agrupando por APELLIDO + equipo
     * (la fuente a veces escribe "Vinícius Júnior" y otras "V. Júnior").
     * Muestra el nombre más largo del grupo. Excluye autogoles.
     */
    @Query(value = """
        WITH goles_norm AS (
            SELECT
                g.jugador AS jugador,
                e.nombre  AS equipo,
                e.id      AS equipo_id,
                lower(split_part(g.jugador, ' ',
                      array_length(string_to_array(g.jugador, ' '), 1))) AS apellido
            FROM goles g
            JOIN equipos e ON e.id = g.equipo_id
            WHERE g.en_contra = FALSE
        )
        SELECT
            (SELECT gn2.jugador FROM goles_norm gn2
             WHERE gn2.apellido = gn.apellido AND gn2.equipo_id = gn.equipo_id
             ORDER BY length(gn2.jugador) DESC LIMIT 1) AS jugador,
            gn.equipo AS equipo,
            COUNT(*)  AS goles
        FROM goles_norm gn
        GROUP BY gn.apellido, gn.equipo_id, gn.equipo
        ORDER BY goles DESC, jugador ASC
        """, nativeQuery = true)
    List<Object[]> tablaGoleadores();

    /**
     * Goles de un partido, marcados como del equipo local (L) o visitante (V).
     * Devuelve filas [lado, jugador, minuto, en_contra], ordenadas por minuto.
     */
    @Query(value = """
        SELECT CASE WHEN g.equipo_id = p.equipo_local_id THEN 'L' ELSE 'V' END AS lado,
               g.jugador   AS jugador,
               g.minuto    AS minuto,
               g.en_contra AS enContra
        FROM goles g
        JOIN partidos p ON p.id = g.partido_id
        WHERE g.partido_id = :partidoId
        ORDER BY
            NULLIF(regexp_replace(g.minuto, '[^0-9].*$', ''), '')::int NULLS LAST
        """, nativeQuery = true)
    List<Object[]> golesDePartido(Integer partidoId);
}