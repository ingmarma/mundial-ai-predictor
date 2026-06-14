"""
elo_engine.py
=============
Motor matemático del Mundial AI Predictor.

Combina dos modelos:
  1. ELO dinámico  -> mide la fuerza relativa de cada selección.
  2. POISSON       -> convierte la diferencia de Elo en goles esperados (xG)
                      y de ahí en probabilidades 1X2 + marcador más probable.

Diseñado para ser importado por el pipeline o ejecutado en modo --selftest.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Dict, Tuple

from scipy.stats import poisson

# ------------------------------------------------------------------
#  PARÁMETROS DEL MODELO
# ------------------------------------------------------------------
K_FACTOR = 40            # Sensibilidad del Elo. Mundial/copa: alto (pocos partidos).
HOME_ADVANTAGE = 65      # Puntos Elo extra para el "local". En Mundial neutral,
                         # se aplica solo si un equipo juega de local real (sede).
ELO_DIVISOR = 400        # Constante clásica de la escala Elo.

# Promedio de goles por equipo en una selección de Mundial (~1.35 por lado).
# Calibra la "altura" de la curva de Poisson.
BASE_GOLES = 1.35
# Cuánto traduce 100 pts de ventaja Elo en goles esperados extra.
ELO_A_GOLES = 0.45 / 100  # ~0.45 goles por cada 100 pts de diferencia


@dataclass
class Prediccion:
    prob_local: float
    prob_empate: float
    prob_visitante: float
    xg_local: float
    xg_visitante: float
    marcador_probable: str
    resultado_predicho: str  # 'L' | 'E' | 'V'


# ------------------------------------------------------------------
#  1. ELO — probabilidad esperada y actualización
# ------------------------------------------------------------------
def prob_esperada(elo_a: float, elo_b: float, ventaja_local: float = 0.0) -> float:
    """Probabilidad esperada (escala Elo) de que A puntúe frente a B.
    Incluye empate como 0.5 implícito de la fórmula logística."""
    return 1.0 / (1.0 + 10 ** (-((elo_a + ventaja_local) - elo_b) / ELO_DIVISOR))


def actualizar_elo(
    elo_local: float,
    elo_visitante: float,
    goles_local: int,
    goles_visitante: int,
    es_sede_local: bool = False,
) -> Tuple[float, float, float]:
    """Devuelve (nuevo_elo_local, nuevo_elo_visitante, delta_local).

    Usa el resultado real (1 victoria, 0.5 empate, 0 derrota) y ajusta el
    K-factor por margen de goles (goleadas mueven más el rating)."""
    ventaja = HOME_ADVANTAGE if es_sede_local else 0.0
    esperado_local = prob_esperada(elo_local, elo_visitante, ventaja)

    if goles_local > goles_visitante:
        real_local = 1.0
    elif goles_local < goles_visitante:
        real_local = 0.0
    else:
        real_local = 0.5

    # Multiplicador por margen de goles (estilo FIFA/World Football Elo).
    diff = abs(goles_local - goles_visitante)
    if diff <= 1:
        mult = 1.0
    elif diff == 2:
        mult = 1.5
    else:
        mult = (11 + diff) / 8.0

    k = K_FACTOR * mult
    delta = k * (real_local - esperado_local)

    return elo_local + delta, elo_visitante - delta, delta


# ------------------------------------------------------------------
#  2. POISSON — de Elo a probabilidades 1X2
# ------------------------------------------------------------------
def goles_esperados(
    elo_local: float, elo_visitante: float, es_sede_local: bool = False
) -> Tuple[float, float]:
    """Convierte la diferencia de Elo en goles esperados (lambda) por lado."""
    ventaja = HOME_ADVANTAGE if es_sede_local else 0.0
    diff = (elo_local + ventaja) - elo_visitante

    xg_local = max(0.25, BASE_GOLES + diff * ELO_A_GOLES)
    xg_visitante = max(0.25, BASE_GOLES - diff * ELO_A_GOLES)
    return round(xg_local, 2), round(xg_visitante, 2)


def predecir(
    elo_local: float,
    elo_visitante: float,
    es_sede_local: bool = False,
    max_goles: int = 8,
) -> Prediccion:
    """Genera la predicción 1X2 completa usando una matriz de Poisson."""
    xg_l, xg_v = goles_esperados(elo_local, elo_visitante, es_sede_local)

    # Matriz de probabilidad conjunta P(local=i, visitante=j)
    p_local = p_empate = p_visit = 0.0
    mejor_prob = -1.0
    mejor_marcador = "0-0"

    for i in range(max_goles + 1):
        for j in range(max_goles + 1):
            p = poisson.pmf(i, xg_l) * poisson.pmf(j, xg_v)
            if i > j:
                p_local += p
            elif i == j:
                p_empate += p
            else:
                p_visit += p
            if p > mejor_prob:
                mejor_prob = p
                mejor_marcador = f"{i}-{j}"

    # Normalizar (la cola > max_goles deja un residuo mínimo)
    total = p_local + p_empate + p_visit
    p_local, p_empate, p_visit = p_local / total, p_empate / total, p_visit / total

    resultado = max(
        (("L", p_local), ("E", p_empate), ("V", p_visit)), key=lambda x: x[1]
    )[0]

    return Prediccion(
        prob_local=round(p_local, 4),
        prob_empate=round(p_empate, 4),
        prob_visitante=round(p_visit, 4),
        xg_local=xg_l,
        xg_visitante=xg_v,
        marcador_probable=mejor_marcador,
        resultado_predicho=resultado,
    )


# ------------------------------------------------------------------
#  3. EVALUACIÓN — qué tan buena fue la predicción
# ------------------------------------------------------------------
def brier_score_1x2(pred: Prediccion, resultado_real: str) -> float:
    """Brier multiclase para 1X2. 0 = perfecto, 2 = pésimo. Menor es mejor."""
    reales = {
        "L": (1, 0, 0),
        "E": (0, 1, 0),
        "V": (0, 0, 1),
    }[resultado_real]
    probs = (pred.prob_local, pred.prob_empate, pred.prob_visitante)
    return round(sum((p - r) ** 2 for p, r in zip(probs, reales)), 4)


# ------------------------------------------------------------------
#  RATINGS ELO INICIALES — calibrados con datos REALES de eloratings.net
#  (snapshot enero 2026). Solo las 48 selecciones del Mundial 2026.
#  - Top 20: valores EXACTOS publicados por eloratings.net.
#  - Resto: estimado por su posición en rankings reales (NBC/ESPN/Fox 48-1),
#    en rango Elo coherente. El modelo recalibra todos con cada resultado.
#  Nombres EXACTOS según los entrega la fuente worldcup26.ir.
# ------------------------------------------------------------------
ELO_INICIAL: Dict[str, float] = {
    # Top 20 — valores exactos de eloratings.net
    "Spain": 2171, "Argentina": 2113, "France": 2063, "England": 2042,
    "Colombia": 1998, "Brazil": 1979, "Portugal": 1976, "Netherlands": 1959,
    "Croatia": 1933, "Ecuador": 1933, "Norway": 1922, "Germany": 1910,
    "Switzerland": 1897, "Uruguay": 1890, "Turkey": 1880, "Japan": 1879,
    "Senegal": 1869, "Belgium": 1849,
    # Resto de las 48 — estimado por ranking real, ajustable por el modelo
    "Morocco": 1860, "USA": 1820, "United States": 1820, "Mexico": 1800,
    "Iran": 1790,
    "Australia": 1770, "Egypt": 1760, "Ivory Coast": 1755, "Sweden": 1750,
    "Austria": 1745, "Algeria": 1740, "Tunisia": 1730, "Scotland": 1715,
    "Czech Republic": 1710, "Bosnia and Herzegovina": 1700, "Paraguay": 1700,
    "Ghana": 1690, "Saudi Arabia": 1680, "Panama": 1670, "Qatar": 1660,
    "Iraq": 1660, "Democratic Republic of the Congo": 1670,
    "Uzbekistan": 1640, "South Africa": 1640, "New Zealand": 1620,
    "Cape Verde": 1620, "Jordan": 1610, "Haiti": 1600, "Curaçao": 1580,
    "Canada": 1730,
    # Alias por si la fuente varía la grafía
    "South Korea": 1530, "Korea Republic": 1530, "DR Congo": 1670,
    "Curacao": 1580,
}


def elo_para(nombre: str) -> float:
    """Elo inicial de una selección; 1500 por defecto si no está en la lista.

    El valor por defecto es deliberadamente medio: si una selección no apareciera
    con su nombre exacto, arranca neutral y el modelo la ajusta con sus resultados.
    """
    return ELO_INICIAL.get(nombre, 1500.0)


# ------------------------------------------------------------------
#  SELF-TEST
# ------------------------------------------------------------------
if __name__ == "__main__":
    print("=" * 60)
    print("SELF-TEST — Motor Elo + Poisson")
    print("=" * 60)

    arg, fra = elo_para("Argentina"), elo_para("France")
    pred = predecir(arg, fra)
    print(f"\nArgentina ({arg}) vs Francia ({fra})  [revancha QAT2022]")
    print(f"  P(Arg): {pred.prob_local:.1%}  "
          f"P(Empate): {pred.prob_empate:.1%}  "
          f"P(Fra): {pred.prob_visitante:.1%}")
    print(f"  xG: {pred.xg_local} - {pred.xg_visitante}")
    print(f"  Marcador más probable: {pred.marcador_probable}")
    assert abs(pred.prob_local + pred.prob_empate + pred.prob_visitante - 1.0) < 1e-6
    print("  [OK] Las probabilidades suman 1.0")

    sau, arg2 = elo_para("Saudi Arabia"), elo_para("Argentina")
    pred2 = predecir(sau, arg2)
    print(f"\nArabia Saudita ({sau}) vs Argentina ({arg2})")
    print(f"  P(KSA): {pred2.prob_local:.1%}  "
          f"P(Empate): {pred2.prob_empate:.1%}  "
          f"P(Arg): {pred2.prob_visitante:.1%}")
    assert pred2.prob_visitante > pred2.prob_local, "El favorito debe ser Argentina"
    print("  [OK] El modelo identifica al favorito correctamente")

    # Simular la sorpresa real: Arabia 2-1 Argentina (Qatar 2022)
    n_sau, n_arg, d = actualizar_elo(sau, arg2, 2, 1)
    print(f"\nSimulando la sorpresa: Arabia 2-1 Argentina")
    print(f"  Arabia: {sau} -> {n_sau:.1f}  (Δ +{d:.1f})")
    print(f"  Argentina: {arg2} -> {n_arg:.1f}  (Δ {-d:.1f})")
    assert n_sau > sau and n_arg < arg2
    print("  [OK] El Elo recompensa la sorpresa")

    b = brier_score_1x2(pred2, "L")  # predijo V, ganó L -> mal Brier
    print(f"\nBrier si Arabia gana (predijimos Argentina): {b}")
    assert b > 1.0, "Una predicción muy equivocada debe dar Brier alto"
    print("  [OK] El Brier score penaliza correctamente\n")

    print("=" * 60)
    print("TODOS LOS TESTS PASARON ✓")
    print("=" * 60)