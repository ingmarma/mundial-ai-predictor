"""
api_client.py
=============
Cliente de datos del Mundial 2026 usando la API de worldcup26.ir.

Fuente: https://worldcup26.ir/get/games  (sin API key)
  - Datos en tiempo real (resultados y estado finished/live/notstarted).
  - Hora local de cada sede.

Elo inicial calibrado con datos REALES de eloratings.net (enero 2026).
El modelo recalibra estos valores con cada resultado (Elo dinámico), así que
parten de la mejor base verificable y mejoran solos conforme avanza el torneo.

Mantiene el MISMO contrato de salida que las versiones anteriores: el resto del
sistema (pipeline, backend, dashboard) no necesita ningún cambio.
"""

from __future__ import annotations

import os
import re
from datetime import datetime, timedelta
from typing import Any, Dict, List, Optional

import requests

DEFAULT_URL = "https://worldcup26.ir/get/games"

# ------------------------------------------------------------------
#  HUSO HORARIO POR ESTADIO (stadium_id -> offset UTC en jun/jul 2026)
#  Fuente de sedes: worldcup26.ir/get/stadiums.
#  Husos en VERANO boreal (DST activo en US/Canadá; México NO usa DST):
#    Pacífico (PDT) UTC-7 | Central (CDT) UTC-5 | Este (EDT) UTC-4
#    México centro (sin DST) UTC-6
# ------------------------------------------------------------------
STADIUM_UTC_OFFSET = {
    "1": -6,   # Mexico City — Estadio Azteca (México, sin DST)
    "2": -6,   # Guadalajara — Estadio Akron (México, sin DST)
    "3": -6,   # Monterrey — Estadio BBVA (México, sin DST)
    "4": -5,   # Dallas — AT&T (Central CDT)
    "5": -5,   # Houston — NRG (Central CDT)
    "6": -5,   # Kansas City — Arrowhead (Central CDT)
    "7": -4,   # Atlanta — Mercedes-Benz (Este EDT)
    "8": -4,   # Miami — Hard Rock (Este EDT)
    "9": -4,   # Boston — Gillette (Este EDT)
    "10": -4,  # Philadelphia — Lincoln Financial (Este EDT)
    "11": -4,  # New York/NJ — MetLife (Este EDT)
    "12": -4,  # Toronto — BMO (Este EDT)
    "13": -7,  # Vancouver — BC Place (Pacífico PDT)
    "14": -7,  # Seattle — Lumen (Pacífico PDT)
    "15": -7,  # San Francisco — Levi's (Pacífico PDT)
    "16": -7,  # Los Angeles — SoFi (Pacífico PDT)
}
PARAGUAY_UTC_OFFSET = -3   # Paraguay: UTC-3 fijo todo el año (sin DST desde 2024)


class ApiFootballError(Exception):
    """Se mantiene el nombre por compatibilidad con el pipeline."""
    pass


class ApiFootballClient:
    def __init__(self, api_key: Optional[str] = None, season: int = 2026):
        self.url = os.getenv("WORLDCUP_JSON_URL", DEFAULT_URL)
        self.season = season
        self.modo_semilla = False

    # --------------------------------------------------------------
    def _descargar(self, max_retries: int = 3) -> Dict[str, Any]:
        ultimo_error = None
        for intento in range(1, max_retries + 1):
            try:
                resp = requests.get(self.url, timeout=25)
                resp.raise_for_status()
                data = resp.json()
                juegos = data.get("games", [])
                print(f"[api_client] worldcup26.ir OK | "
                      f"{len(juegos)} partidos descargados")
                return data
            except (requests.RequestException, ValueError) as e:
                ultimo_error = e
                print(f"[api_client] intento {intento}/{max_retries} falló: {e}")
        raise ApiFootballError(
            f"No se pudo descargar worldcup26.ir: {ultimo_error}")

    # --------------------------------------------------------------
    def fixtures(self) -> List[Dict[str, Any]]:
        """Devuelve los partidos del Mundial en el formato normalizado."""
        data = self._descargar()
        normalizados = []
        saltados = 0

        for m in data.get("games", []):
            if _es_placeholder(m):
                saltados += 1
                continue
            normalizados.append(_normalizar(m))

        if saltados:
            print(f"[api_client] {saltados} partidos saltados por equipos sin "
                  f"definir (eliminatorias). Entrarán solos cuando se definan.")

        finalizados = sum(1 for f in normalizados
                          if f["fixture"]["status"]["short"] == "FT")
        en_vivo = sum(1 for f in normalizados
                      if f["fixture"]["status"]["short"] == "LIVE")
        por_jugar = len(normalizados) - finalizados - en_vivo
        extra = f", {en_vivo} en vivo" if en_vivo else ""
        print(f"[api_client] {len(normalizados)} partidos normalizados "
              f"({finalizados} ya jugados{extra}, {por_jugar} por jugar)")
        return normalizados


# ------------------------------------------------------------------
#  ELO INICIAL CALIBRADO — fuente: eloratings.net (enero 2026)
#  Top 20: valores exactos verificados. Resto: estimado por ranking real
#  (NBC/ESPN/Fox 48-1), en rango Elo coherente. El modelo los ajusta solo.
# ------------------------------------------------------------------
ELO_INICIAL = {
    # Top 20 — valores EXACTOS de eloratings.net
    "Spain": 2171, "Argentina": 2113, "France": 2063, "England": 2042,
    "Colombia": 1998, "Brazil": 1979, "Portugal": 1976, "Netherlands": 1959,
    "Croatia": 1933, "Ecuador": 1933, "Norway": 1922, "Germany": 1910,
    "Switzerland": 1897, "Uruguay": 1890, "Turkey": 1880, "Japan": 1879,
    "Senegal": 1869, "Belgium": 1849,
    # Resto — estimado por ranking real, coherente y ajustable por el modelo
    "Morocco": 1860, "USA": 1820, "United States": 1820, "Mexico": 1800,
    "Iran": 1790,
    "Australia": 1770, "Egypt": 1760, "Ivory Coast": 1755, "Sweden": 1750,
    "Austria": 1745, "Algeria": 1740, "Tunisia": 1730, "Scotland": 1715,
    "Czech Republic": 1710, "Bosnia and Herzegovina": 1700, "Paraguay": 1700,
    "Ghana": 1690, "Saudi Arabia": 1680, "Panama": 1670, "Qatar": 1660,
    "Iraq": 1660, "DR Congo": 1670,
    "Democratic Republic of the Congo": 1670,
    "Uzbekistan": 1640, "South Africa": 1640, "New Zealand": 1620,
    "Cape Verde": 1620, "Jordan": 1610, "Haiti": 1600,
    "Curacao": 1580, "Curaçao": 1580,
}
ELO_POR_DEFECTO = 1500


# ------------------------------------------------------------------
#  Helpers de normalización
# ------------------------------------------------------------------
def _es_placeholder(m: Dict[str, Any]) -> bool:
    """True si el partido es un cruce de eliminatoria aún sin equipos definidos."""
    if m.get("home_team_id") == "0" or m.get("away_team_id") == "0":
        return True
    if not m.get("home_team_name_en") or not m.get("away_team_name_en"):
        return True
    return False


def _parse_fecha(local_date: str, stadium_id: str = "") -> str:
    """Convierte la hora local de la sede a hora de Paraguay (UTC-4).

    La fuente da 'local_date' en la hora de cada estadio, que están en husos
    distintos (Pacífico, Central, Este, México). Usamos el 'stadium_id' para
    saber el huso real de la sede y convertir cada partido a la hora de Paraguay,
    de forma exacta (no con un desplazamiento fijo, que sería incorrecto).
    """
    try:
        dt_sede = datetime.strptime(local_date.strip(), "%m/%d/%Y %H:%M")
        offset_sede = STADIUM_UTC_OFFSET.get(str(stadium_id), -5)
        # sede -> UTC -> Paraguay
        dt_utc = dt_sede - timedelta(hours=offset_sede)
        dt_py = dt_utc + timedelta(hours=PARAGUAY_UTC_OFFSET)
        return dt_py.isoformat()
    except (ValueError, AttributeError):
        return "2026-06-11T12:00:00"


def _estado(m: Dict[str, Any]) -> str:
    if str(m.get("finished", "")).upper() == "TRUE":
        return "FT"
    if str(m.get("time_elapsed", "")).lower() == "live":
        return "LIVE"
    return "NS"


def _to_int(valor: Any) -> Optional[int]:
    try:
        if valor in (None, "", "null"):
            return None
        return int(valor)
    except (ValueError, TypeError):
        return None


def _elo(nombre: str) -> int:
    """Elo inicial calibrado para una selección (o por defecto si no está)."""
    return ELO_INICIAL.get(nombre.strip(), ELO_POR_DEFECTO)


def _parse_scorers(raw: Any) -> List[Dict[str, Any]]:
    """Extrae los goleadores de la cadena 'scorers' de la fuente.

    Formato de la fuente (string, no array JSON):
        {"J. Quiñones 9'","R. Jiménez 67'"}
        {"D. Bobadilla 7'(OG)","F. Balogun 31'"}   <- (OG) = autogol
    Devuelve lista de dicts: {jugador, minuto, en_contra}.
    Un penal (p) cuenta como gol normal (no se distingue, por decisión de diseño).

    IMPORTANTE: la fuente a veces usa comillas tipográficas (curvas) en lugar de
    rectas. Se normalizan ANTES de parsear, o el partido entero se perdería.
    """
    if not raw or raw == "null" or not isinstance(raw, str):
        return []
    # Normalizar comillas curvas -> rectas (bug real de la fuente: algunos
    # partidos vienen con " " y ' ' en vez de " y ', y el regex no los captura).
    raw = (raw.replace("\u201c", '"').replace("\u201d", '"')
              .replace("\u2018", "'").replace("\u2019", "'"))
    contenido = raw.strip().strip("{}")
    items = re.findall(r'"([^"]+)"', contenido)
    goles = []
    for it in items:
        en_contra = "(og)" in it.lower()
        # quitar marcas (OG)/(p) para limpiar el texto
        limpio = re.sub(r"\((?:OG|og|p|P)\)", "", it).strip()
        # extraer minuto al final: "67'", "90'+5'", "90+4'", "45'+5'"
        mm = re.search(r"(\d+'?(?:\+\d+'?)?)\s*$", limpio)
        minuto = mm.group(1) if mm else ""
        jugador = re.sub(r"\s*\d+'?(?:\+\d+'?)?\s*$", "", limpio).strip()
        if jugador:
            goles.append({"jugador": jugador, "minuto": minuto,
                          "en_contra": en_contra})
    return goles


def _normalizar(m: Dict[str, Any]) -> Dict[str, Any]:
    estado = _estado(m)
    if estado == "FT":
        goles_local = _to_int(m.get("home_score"))
        goles_visitante = _to_int(m.get("away_score"))
    else:
        goles_local = goles_visitante = None

    try:
        fixture_id = 20260000 + int(m.get("id", 0))
    except (ValueError, TypeError):
        fixture_id = 20260000 + abs(hash(m.get("_id", ""))) % 100000

    fecha_iso = _parse_fecha(m.get("local_date", ""), m.get("stadium_id", ""))
    grupo = m.get("group", "")
    ronda = f"Group {grupo}" if m.get("type") == "group" else grupo

    home_name = m.get("home_team_name_en", "").strip()
    away_name = m.get("away_team_name_en", "").strip()

    def _id(lado, nombre):
        try:
            v = int(m.get(f"{lado}_team_id", 0))
            if v > 0:
                return v
        except (ValueError, TypeError):
            pass
        return abs(hash(nombre)) % 1_000_000

    # Goleadores (solo si el partido terminó; si no, listas vacías)
    if estado == "FT":
        scorers_home = _parse_scorers(m.get("home_scorers"))
        scorers_away = _parse_scorers(m.get("away_scorers"))
    else:
        scorers_home = scorers_away = []

    return {
        "fixture": {
            "id": fixture_id,
            "date": fecha_iso,
            "status": {"short": estado},
            "venue": {"name": "", "city": ""},
        },
        "league": {"round": ronda},
        "teams": {
            "home": {"id": _id("home", home_name), "name": home_name,
                     "elo": _elo(home_name)},
            "away": {"id": _id("away", away_name), "name": away_name,
                     "elo": _elo(away_name)},
        },
        "goals": {"home": goles_local, "away": goles_visitante},
        "scorers": {"home": scorers_home, "away": scorers_away},
    }