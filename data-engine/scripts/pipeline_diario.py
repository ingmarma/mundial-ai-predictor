"""
pipeline_diario.py
==================
Orquestador del motor de datos. Ejecuta, en orden:
 
  1. INGESTA   — baja fixtures de API-Football (o semilla) y los upsertea.
  2. EVALUACIÓN — partidos ya finalizados: actualiza Elo + califica predicciones.
  3. PREDICCIÓN — partidos futuros sin predicción: genera la "foto" 1X2.
 
Idempotente: correrlo N veces al día no rompe nada.
Pensado para un cron:  0 */6 * * *  docker compose run --rm data-engine
"""
 
from __future__ import annotations
 
import sys
from datetime import datetime, timezone
 
import db
import elo_engine as elo
from api_client import ApiFootballClient
 
# Mapea el status corto de API-Football a nuestro estado interno.
STATUS_MAP = {
    "NS": "PROGRAMADO", "TBD": "PROGRAMADO",
    "1H": "EN_VIVO", "2H": "EN_VIVO", "HT": "EN_VIVO", "ET": "EN_VIVO", "LIVE": "EN_VIVO",
    "FT": "FINALIZADO", "AET": "FINALIZADO", "PEN": "FINALIZADO",
}
 
 
def log(msg: str) -> None:
    print(f"[{datetime.now(timezone.utc):%H:%M:%S}] {msg}")
 
 
# ------------------------------------------------------------------
def paso_ingesta(conn, client) -> int:
    log("== PASO 1: INGESTA ==")
    fixtures = client.fixtures()
    n = 0
    for fx in fixtures:
        teams = fx["teams"]
        local_nombre = teams["home"]["name"]
        visit_nombre = teams["away"]["name"]
 
        local_id = db.upsert_equipo(
            conn, local_nombre, elo.elo_para(local_nombre),
            api_team_id=teams["home"]["id"])
        visit_id = db.upsert_equipo(
            conn, visit_nombre, elo.elo_para(visit_nombre),
            api_team_id=teams["away"]["id"])
 
        estado = STATUS_MAP.get(fx["fixture"]["status"]["short"], "PROGRAMADO")
        partido_id = db.upsert_partido(
            conn,
            api_fixture_id=fx["fixture"]["id"],
            local_id=local_id, visitante_id=visit_id,
            fecha=fx["fixture"]["date"],
            ronda=fx["league"]["round"],
            estadio=fx["fixture"]["venue"]["name"],
            ciudad=fx["fixture"]["venue"]["city"],
            estado=estado,
            goles_local=fx["goals"]["home"],
            goles_visitante=fx["goals"]["away"],
        )
        # Guardar goleadores si el partido terminó y la fuente los trae
        scorers = fx.get("scorers", {})
        if scorers.get("home") or scorers.get("away"):
            db.guardar_goles(
                conn, partido_id, local_id, visit_id,
                scorers.get("home", []), scorers.get("away", []))
        n += 1
    log(f"   {n} partidos ingestados/actualizados.")
    return n
 
 
# ------------------------------------------------------------------
def paso_procesar_finalizados(conn) -> int:
    """Para cada partido finalizado no procesado:
       1. Si no había predicción previa, genera una RETROACTIVA con el Elo
          actual (antes de actualizarlo) — así la demo muestra el ciclo completo.
       2. Actualiza el Elo de ambos equipos con el resultado real.
       3. Califica la predicción (acierto 1X2, marcador, Brier)."""
    log("== PASO 2: PROCESAR FINALIZADOS (Elo + evaluación) ==")
    pendientes = db.partidos_finalizados_sin_procesar(conn)
    n = 0
    for p in pendientes:
        elo_local = db.get_elo(conn, p["equipo_local_id"])
        elo_visit = db.get_elo(conn, p["equipo_visitante_id"])
 
        # 1) ¿Falta la predicción? Generarla retroactivamente con el Elo PRE-partido.
        if p["pred_id"] is None:
            pred_retro = elo.predecir(elo_local, elo_visit)
            db.guardar_prediccion(conn, p["id"], pred_retro, elo_local, elo_visit)
            fila = conn.execute(
                """SELECT id AS pred_id, resultado_predicho, marcador_probable,
                          prob_local, prob_empate, prob_visitante
                   FROM predicciones WHERE partido_id = %s""", (p["id"],)
            ).fetchone()
            p = {**p, **fila}
 
        # 2) Actualizar Elo con el resultado real
        nuevo_l, nuevo_v, delta = elo.actualizar_elo(
            elo_local, elo_visit, p["goles_local"], p["goles_visitante"])
        db.set_elo(conn, p["equipo_local_id"], nuevo_l)
        db.set_elo(conn, p["equipo_visitante_id"], nuevo_v)
        db.registrar_historial_elo(conn, p["equipo_local_id"], p["id"], elo_local, nuevo_l)
        db.registrar_historial_elo(conn, p["equipo_visitante_id"], p["id"], elo_visit, nuevo_v)
 
        # 3) Calificar la predicción
        acierto_1x2 = (p["resultado_predicho"] == p["resultado_real"])
        marcador_real = f"{p['goles_local']}-{p['goles_visitante']}"
        acierto_marcador = (p["marcador_probable"] == marcador_real)
        pred = elo.Prediccion(
            prob_local=float(p["prob_local"]), prob_empate=float(p["prob_empate"]),
            prob_visitante=float(p["prob_visitante"]), xg_local=0, xg_visitante=0,
            marcador_probable=p["marcador_probable"],
            resultado_predicho=p["resultado_predicho"])
        brier = elo.brier_score_1x2(pred, p["resultado_real"])
        db.evaluar_prediccion(conn, p["pred_id"], acierto_1x2, acierto_marcador, brier)
 
        check = "✓" if acierto_1x2 else "✗"
        log(f"   {check} partido #{p['id']}: pred={p['resultado_predicho']} "
            f"real={p['resultado_real']} | Brier={brier} | ΔElo_local={delta:+.1f}")
        n += 1
    log(f"   {n} partidos procesados.")
    return n
 
 
# ------------------------------------------------------------------
def paso_prediccion(conn) -> int:
    log("== PASO 3: PREDICCIÓN DE PARTIDOS FUTUROS ==")
    pendientes = db.partidos_pendientes_de_predecir(conn)
    n = 0
    for p in pendientes:
        elo_l = float(p["elo_local"])
        elo_v = float(p["elo_visitante"])
        pred = elo.predecir(elo_l, elo_v)
        db.guardar_prediccion(conn, p["id"], pred, elo_l, elo_v)
        log(f"   {p['local']} vs {p['visitante']}: "
            f"{pred.prob_local:.0%}/{pred.prob_empate:.0%}/{pred.prob_visitante:.0%} "
            f"-> {pred.marcador_probable} ({pred.resultado_predicho})")
        n += 1
    log(f"   {n} predicciones generadas.")
    return n
 
 
# ------------------------------------------------------------------
def resumen_metricas(conn) -> None:
    row = conn.execute(
        """
        SELECT
            COUNT(*) FILTER (WHERE acierto_1x2 IS NOT NULL)        AS evaluadas,
            COUNT(*) FILTER (WHERE acierto_1x2 IS TRUE)            AS aciertos_1x2,
            COUNT(*) FILTER (WHERE acierto_marcador IS TRUE)      AS aciertos_marcador,
            ROUND(AVG(brier_score) FILTER (WHERE acierto_1x2 IS NOT NULL), 4) AS brier_medio
        FROM predicciones
        """
    ).fetchone()
    log("== MÉTRICAS GLOBALES ==")
    if row["evaluadas"]:
        acc = 100 * row["aciertos_1x2"] / row["evaluadas"]
        log(f"   Partidos evaluados : {row['evaluadas']}")
        log(f"   Aciertos 1X2       : {row['aciertos_1x2']} ({acc:.0f}%)")
        log(f"   Marcadores exactos : {row['aciertos_marcador']}")
        log(f"   Brier medio        : {row['brier_medio']}  (menor = mejor)")
    else:
        log("   Aún no hay partidos evaluados.")
 
 
# ------------------------------------------------------------------
def main() -> int:
    log("======= PIPELINE DIARIO MUNDIAL AI PREDICTOR =======")
    client = ApiFootballClient()
    try:
        with db.conexion() as conn:
            paso_ingesta(conn, client)
            paso_procesar_finalizados(conn)
            paso_prediccion(conn)
            resumen_metricas(conn)
        log("======= PIPELINE COMPLETADO OK =======")
        return 0
    except Exception as e:
        log(f"!! ERROR FATAL: {e}")
        return 1
 
 
if __name__ == "__main__":
    sys.exit(main())