-- ============================================================
--  MUNDIAL AI PREDICTOR — Esquema de Base de Datos
--  PostgreSQL 16
-- ============================================================
 
-- Extensión opcional para RAG futuro (vectores). No falla si no está disponible.
-- CREATE EXTENSION IF NOT EXISTS vector;
 
-- ------------------------------------------------------------
--  EQUIPOS / SELECCIONES
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS equipos (
    id              SERIAL PRIMARY KEY,
    api_team_id     INTEGER UNIQUE,                 -- id en API-Football (para upserts)
    nombre          VARCHAR(100) NOT NULL UNIQUE,
    codigo_fifa     VARCHAR(3),                     -- ARG, BRA, FRA...
    confederacion   VARCHAR(20),                    -- CONMEBOL, UEFA, etc.
    elo_actual      NUMERIC(7,2) NOT NULL DEFAULT 1500.00,
    elo_inicial     NUMERIC(7,2) NOT NULL DEFAULT 1500.00,
    logo_url        TEXT,
    creado_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_en  TIMESTAMPTZ NOT NULL DEFAULT now()
);
 
-- ------------------------------------------------------------
--  PARTIDOS
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS partidos (
    id                  SERIAL PRIMARY KEY,
    api_fixture_id      INTEGER UNIQUE,             -- id en API-Football
    equipo_local_id     INTEGER NOT NULL REFERENCES equipos(id),
    equipo_visitante_id INTEGER NOT NULL REFERENCES equipos(id),
    fecha               TIMESTAMPTZ NOT NULL,
    ronda               VARCHAR(50),                -- "Group Stage - 1", "Round of 16"...
    estadio             VARCHAR(120),
    ciudad              VARCHAR(80),
    estado              VARCHAR(20) NOT NULL DEFAULT 'PROGRAMADO',
                        -- PROGRAMADO | EN_VIVO | FINALIZADO
    goles_local         INTEGER,
    goles_visitante     INTEGER,
    -- Resultado real derivado: 'L' local, 'E' empate, 'V' visitante
    resultado_real      CHAR(1),
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_en      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_equipos_distintos CHECK (equipo_local_id <> equipo_visitante_id)
);
 
CREATE INDEX IF NOT EXISTS idx_partidos_fecha   ON partidos(fecha);
CREATE INDEX IF NOT EXISTS idx_partidos_estado  ON partidos(estado);
 
-- ------------------------------------------------------------
--  PREDICCIONES  (una por partido; la "foto" antes del pitido inicial)
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS predicciones (
    id                  SERIAL PRIMARY KEY,
    partido_id          INTEGER NOT NULL REFERENCES partidos(id) ON DELETE CASCADE,
    -- Probabilidades 1X2 (suman ~1.0)
    prob_local          NUMERIC(5,4) NOT NULL,
    prob_empate         NUMERIC(5,4) NOT NULL,
    prob_visitante      NUMERIC(5,4) NOT NULL,
    -- Goles esperados (modelo Poisson)
    xg_local            NUMERIC(4,2) NOT NULL,
    xg_visitante        NUMERIC(4,2) NOT NULL,
    -- Marcador más probable
    marcador_probable   VARCHAR(7),                 -- "2-1"
    -- Snapshot de Elo al momento de predecir
    elo_local_snapshot  NUMERIC(7,2),
    elo_visitante_snapshot NUMERIC(7,2),
    -- Resultado predicho (mayor probabilidad): 'L' | 'E' | 'V'
    resultado_predicho  CHAR(1) NOT NULL,
    -- Evaluación (se llena cuando el partido finaliza)
    acierto_1x2         BOOLEAN,                    -- ¿acertó L/E/V?
    acierto_marcador    BOOLEAN,                    -- ¿acertó marcador exacto?
    brier_score         NUMERIC(6,4),               -- calidad probabilística
    creado_en           TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(partido_id)
);
 
-- ------------------------------------------------------------
--  HISTORIAL ELO  (auditoría: cómo evoluciona cada selección)
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS historial_elo (
    id              SERIAL PRIMARY KEY,
    equipo_id       INTEGER NOT NULL REFERENCES equipos(id),
    partido_id      INTEGER REFERENCES partidos(id),
    elo_antes       NUMERIC(7,2) NOT NULL,
    elo_despues     NUMERIC(7,2) NOT NULL,
    delta           NUMERIC(7,2) NOT NULL,
    fecha           TIMESTAMPTZ NOT NULL DEFAULT now()
);
 
CREATE INDEX IF NOT EXISTS idx_historial_equipo ON historial_elo(equipo_id);
 
-- ------------------------------------------------------------
--  VISTA: panel comparativo predicción vs realidad
-- ------------------------------------------------------------
CREATE OR REPLACE VIEW v_predicciones_vs_realidad AS
SELECT
    p.id                         AS partido_id,
    el.nombre                    AS local,
    ev.nombre                    AS visitante,
    p.fecha,
    p.ronda,
    p.estado,
    pr.prob_local,
    pr.prob_empate,
    pr.prob_visitante,
    pr.marcador_probable,
    pr.resultado_predicho,
    p.goles_local,
    p.goles_visitante,
    p.resultado_real,
    pr.acierto_1x2,
    pr.acierto_marcador,
    pr.brier_score
FROM partidos p
JOIN equipos el ON el.id = p.equipo_local_id
JOIN equipos ev ON ev.id = p.equipo_visitante_id
LEFT JOIN predicciones pr ON pr.partido_id = p.id
ORDER BY p.fecha;
 
-- ------------------------------------------------------------
--  GOLES  (un registro por gol anotado; alimenta tabla de goleadores)
--  Se llena desde los 'scorers' de la fuente de datos.
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS goles (
    id              SERIAL PRIMARY KEY,
    partido_id      INTEGER NOT NULL REFERENCES partidos(id) ON DELETE CASCADE,
    equipo_id       INTEGER NOT NULL REFERENCES equipos(id),
    jugador         VARCHAR(100) NOT NULL,
    minuto          VARCHAR(12),                -- "67'", "90'+5'"
    en_contra       BOOLEAN NOT NULL DEFAULT FALSE,  -- autogol: no cuenta al goleador
    creado_en       TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- evita duplicar el mismo gol al re-correr el pipeline (idempotencia)
    UNIQUE(partido_id, equipo_id, jugador, minuto)
);
 
CREATE INDEX IF NOT EXISTS idx_goles_jugador ON goles(jugador);
CREATE INDEX IF NOT EXISTS idx_goles_partido ON goles(partido_id);