"""
db.py
=====
Capa de acceso a datos para el motor Python.
Usa psycopg (v3) con upserts idempotentes — el pipeline puede correr
muchas veces al día sin duplicar nada.
"""
 
from __future__ import annotations
 
import os
from contextlib import contextmanager
from typing import Optional
 
import psycopg
from psycopg.rows import dict_row
 
 
def _dsn() -> str:
    return (
        f"host={os.getenv('DB_HOST', 'localhost')} "
        f"port={os.getenv('DB_PORT', '5432')} "
        f"dbname={os.getenv('DB_NAME', 'mundial')} "
        f"user={os.getenv('DB_USER', 'mundial')} "
        f"password={os.getenv('DB_PASSWORD', 'mundial_secret')}"
    )
 
 
@contextmanager
def conexion():
    """Context manager que entrega una conexión con commit/rollback automático."""
    conn = psycopg.connect(_dsn(), row_factory=dict_row)
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()
 
 
# ------------------------------------------------------------------
#  EQUIPOS
# ------------------------------------------------------------------
def upsert_equipo(
    conn,
    nombre: str,
    elo_inicial: float,
    api_team_id: Optional[int] = None,
    codigo_fifa: Optional[str] = None,
    confederacion: Optional[str] = None,
    logo_url: Optional[str] = None,
) -> int:
    """Inserta o actualiza un equipo. Devuelve su id interno.
    Si el equipo ya existe, NO pisa el elo_actual (solo metadatos)."""
    row = conn.execute(
        """
        INSERT INTO equipos (nombre, elo_inicial, elo_actual, api_team_id,
                             codigo_fifa, confederacion, logo_url)
        VALUES (%s, %s, %s, %s, %s, %s, %s)
        ON CONFLICT (nombre) DO UPDATE SET
            api_team_id    = COALESCE(EXCLUDED.api_team_id, equipos.api_team_id),
            codigo_fifa    = COALESCE(EXCLUDED.codigo_fifa, equipos.codigo_fifa),
            confederacion  = COALESCE(EXCLUDED.confederacion, equipos.confederacion),
            logo_url       = COALESCE(EXCLUDED.logo_url, equipos.logo_url),
            actualizado_en = now()
        RETURNING id
        """,
        (nombre, elo_inicial, elo_inicial, api_team_id,
         codigo_fifa, confederacion, logo_url),
    ).fetchone()
    return row["id"]
 
 
def get_elo(conn, equipo_id: int) -> float:
    row = conn.execute(
        "SELECT elo_actual FROM equipos WHERE id = %s", (equipo_id,)
    ).fetchone()
    return float(row["elo_actual"])
 
 
def set_elo(conn, equipo_id: int, nuevo_elo: float) -> None:
    conn.execute(
        "UPDATE equipos SET elo_actual = %s, actualizado_en = now() WHERE id = %s",
        (nuevo_elo, equipo_id),
    )
 
 
def registrar_historial_elo(conn, equipo_id, partido_id, antes, despues) -> None:
    conn.execute(
        """INSERT INTO historial_elo (equipo_id, partido_id, elo_antes, elo_despues, delta)
           VALUES (%s, %s, %s, %s, %s)""",
        (equipo_id, partido_id, antes, despues, despues - antes),
    )
 
 
# ------------------------------------------------------------------
#  PARTIDOS
# ------------------------------------------------------------------
def upsert_partido(
    conn, api_fixture_id, local_id, visitante_id, fecha,
    ronda=None, estadio=None, ciudad=None,
    estado="PROGRAMADO", goles_local=None, goles_visitante=None,
) -> int:
    resultado_real = None
    if goles_local is not None and goles_visitante is not None:
        resultado_real = (
            "L" if goles_local > goles_visitante
            else "V" if goles_local < goles_visitante
            else "E"
        )
    row = conn.execute(
        """
        INSERT INTO partidos (api_fixture_id, equipo_local_id, equipo_visitante_id,
                             fecha, ronda, estadio, ciudad, estado,
                             goles_local, goles_visitante, resultado_real)
        VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
        ON CONFLICT (api_fixture_id) DO UPDATE SET
            estado          = EXCLUDED.estado,
            goles_local     = EXCLUDED.goles_local,
            goles_visitante = EXCLUDED.goles_visitante,
            resultado_real  = EXCLUDED.resultado_real,
            actualizado_en  = now()
        RETURNING id
        """,
        (api_fixture_id, local_id, visitante_id, fecha, ronda, estadio, ciudad,
         estado, goles_local, goles_visitante, resultado_real),
    ).fetchone()
    return row["id"]
 
 
def guardar_goles(conn, partido_id, equipo_local_id, equipo_visitante_id,
                  scorers_home, scorers_away) -> int:
    """Inserta los goles de un partido. Idempotente: el UNIQUE de la tabla
    evita duplicar el mismo gol al re-correr el pipeline.
 
    scorers_home / scorers_away: listas de dicts {jugador, minuto, en_contra}.
    Un autogol se atribuye al equipo que lo metió en su propia portería; en la
    fuente ya viene listado bajo el equipo que se beneficia del gol, con la marca
    en_contra=True, de modo que NO cuente para la tabla de goleadores.
    """
    n = 0
    for equipo_id, lista in ((equipo_local_id, scorers_home),
                             (equipo_visitante_id, scorers_away)):
        for g in lista:
            conn.execute(
                """
                INSERT INTO goles (partido_id, equipo_id, jugador, minuto, en_contra)
                VALUES (%s,%s,%s,%s,%s)
                ON CONFLICT (partido_id, equipo_id, jugador, minuto) DO NOTHING
                """,
                (partido_id, equipo_id, g["jugador"], g.get("minuto", ""),
                 g.get("en_contra", False)),
            )
            n += 1
    return n
 
 
def partidos_pendientes_de_predecir(conn):
    """Partidos PROGRAMADOS que aún no tienen predicción."""
    return conn.execute(
        """
        SELECT p.id, p.equipo_local_id, p.equipo_visitante_id,
               el.nombre AS local, ev.nombre AS visitante,
               el.elo_actual AS elo_local, ev.elo_actual AS elo_visitante
        FROM partidos p
        JOIN equipos el ON el.id = p.equipo_local_id
        JOIN equipos ev ON ev.id = p.equipo_visitante_id
        LEFT JOIN predicciones pr ON pr.partido_id = p.id
        WHERE pr.id IS NULL AND p.estado = 'PROGRAMADO'
        ORDER BY p.fecha
        """
    ).fetchall()
 
 
def partidos_finalizados_sin_procesar(conn):
    """Partidos FINALIZADOS cuyo Elo todavía no se actualizó.
    Se detecta por ausencia de fila en historial_elo para ese partido.
    Trae LEFT JOIN con predicciones: puede o no existir una predicción previa."""
    return conn.execute(
        """
        SELECT p.id, p.goles_local, p.goles_visitante, p.resultado_real,
               p.equipo_local_id, p.equipo_visitante_id,
               pr.id AS pred_id, pr.resultado_predicho, pr.marcador_probable,
               pr.prob_local, pr.prob_empate, pr.prob_visitante
        FROM partidos p
        LEFT JOIN predicciones pr ON pr.partido_id = p.id
        WHERE p.estado = 'FINALIZADO'
          AND NOT EXISTS (
              SELECT 1 FROM historial_elo h WHERE h.partido_id = p.id
          )
        ORDER BY p.fecha
        """
    ).fetchall()
 
 
# ------------------------------------------------------------------
#  PREDICCIONES
# ------------------------------------------------------------------
def guardar_prediccion(conn, partido_id, pred, elo_local, elo_visitante) -> None:
    conn.execute(
        """
        INSERT INTO predicciones
            (partido_id, prob_local, prob_empate, prob_visitante,
             xg_local, xg_visitante, marcador_probable,
             elo_local_snapshot, elo_visitante_snapshot, resultado_predicho)
        VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
        ON CONFLICT (partido_id) DO NOTHING
        """,
        (partido_id, pred.prob_local, pred.prob_empate, pred.prob_visitante,
         pred.xg_local, pred.xg_visitante, pred.marcador_probable,
         elo_local, elo_visitante, pred.resultado_predicho),
    )
 
 
def evaluar_prediccion(conn, pred_id, acierto_1x2, acierto_marcador, brier) -> None:
    conn.execute(
        """UPDATE predicciones
           SET acierto_1x2 = %s, acierto_marcador = %s, brier_score = %s
           WHERE id = %s""",
        (acierto_1x2, acierto_marcador, brier, pred_id),
    )