# Mundial AI Predictor

Plataforma de análisis predictivo para la Copa del Mundo 2026. Calcula
probabilidades de resultado (1X2) con un modelo **Elo dinámico + Poisson**,
las contrasta automáticamente contra el resultado real de cada partido conforme
se juega, y genera narrativa táctica en lenguaje natural mediante un LLM (Ollama
en local; Claude o Gemini en producción) a través de Spring AI.

El sistema predice cada partido **antes** de que se juegue, congela esa predicción
como una "foto" inmutable, y al finalizar el encuentro se autoevalúa con métricas
honestas (acierto 1X2, marcador exacto, Brier score). El objetivo es que el sistema
**demuestre** su precisión midiéndola, no que la afirme.

> Las probabilidades son la salida de un modelo estadístico y no constituyen
> consejo de apuestas.

---

## Características

- **Datos en tiempo real.** Consume la API pública de worldcup26.ir, que actualiza
  resultados y estado de partido (finalizado / en vivo / programado) conforme se
  juegan, sin API key.
- **Elo calibrado con datos reales.** Los ratings iniciales de las 48 selecciones
  provienen de eloratings.net (snapshot enero 2026). El modelo los recalibra con
  cada resultado, así que parte de la mejor base verificable y mejora sola.
- **Modelo Elo + Poisson.** La diferencia de Elo se traduce en goles esperados por
  equipo; con esos parámetros se construye la matriz de marcadores y se derivan las
  probabilidades 1X2 y el marcador más probable.
- **Autoevaluación transparente.** Acierto 1X2, marcador exacto y Brier score por
  partido, agregados en métricas globales.
- **Capa de IA conmutable.** Narrativa táctica generada por LLM, con el proveedor
  seleccionable por variable de entorno y degradación a análisis determinístico si
  el LLM no está disponible.
- **Hora local del usuario.** Cada partido se convierte desde la hora de su sede
  (16 estadios en 4 husos horarios) a la zona horaria configurada.

---

## Arquitectura

```
                      ┌──────────────────┐
  worldcup26.ir ─────▶│   data-engine    │  Python: ingesta + Elo + Poisson
  (tiempo real)       │  (pipeline ETL)  │  idempotente, ejecutable por cron
                      └────────┬─────────┘
                               │ escribe
                               ▼
                      ┌──────────────────┐
                      │   PostgreSQL 16  │  equipos, partidos, predicciones,
                      │   (Docker)       │  historial_elo + vista comparativa
                      └────────┬─────────┘
                               │ lee
                               ▼
                      ┌──────────────────┐      ┌──────────────┐
                      │ spring-ai-backend│─────▶│  LLM activo  │ Ollama / Claude
                      │  REST + Spring AI│◀─────│ (perfil yml) │ / Gemini
                      └────────┬─────────┘      └──────────────┘
                               │ sirve
                               ▼
                      Dashboard web (SPA vanilla)
                      tarjetas 1X2 + predicción vs realidad
```

### Componentes

| Componente | Stack | Estado |
|---|---|---|
| `data-engine` | Python 3.12, psycopg3, scipy | Funcionando contra PostgreSQL real |
| `infra/init.sql` | PostgreSQL 16 | Cargado y validado |
| Modelo Elo + Poisson | scipy.stats | Self-test pasando |
| `spring-ai-backend` | Spring Boot 3.4.5, Spring AI 1.1.5, JPA/Hibernate | Compila y corre en :8080 |
| Dashboard web | HTML/CSS/JS vanilla | Renderiza datos reales |
| Despliegue OCI | Docker Compose | Guía en `docs/DESPLIEGUE_OCI.md` |

---

## El modelo predictivo

### Elo dinámico

Cada selección tiene un rating que sube o baja según resultados. El factor K se
amplifica por el margen de goles (una goleada mueve el rating más que un 1-0,
siguiendo el esquema de World Football Elo). Se incluye una ventaja de localía en
puntos Elo. Parámetros (en `elo_engine.py`):

```
K_FACTOR       = 40     # sensibilidad; alto por ser torneo de pocos partidos
HOME_ADVANTAGE = 65     # puntos Elo de ventaja para el local
ELO_DIVISOR    = 400    # escala Elo clásica
ELO_A_GOLES    = 0.45 / 100   # traducción de diferencia Elo a goles esperados
```

Los ratings iniciales son los de eloratings.net para las 48 selecciones
clasificadas (valores exactos del top 20 publicado; el resto estimado por su
posición en rankings públicos, en rango Elo coherente). El modelo los ajusta con
cada partido, por lo que la calibración inicial converge hacia los valores reales
conforme avanza el torneo.

### Conversión a Poisson

La diferencia de Elo (más localía) se convierte en goles esperados (λ) por equipo.
Con esos λ se construye una matriz de probabilidad conjunta de marcadores, de la
que se derivan las tres probabilidades 1X2 y el marcador más probable.

### Autoevaluación

Al finalizar un partido el pipeline:

1. Actualiza el Elo de ambos equipos con el resultado real.
2. Califica la predicción previamente congelada: acierto 1X2 (sí/no), marcador
   exacto (sí/no) y **Brier score** (calidad probabilística; menor es mejor).

### Nota sobre validación

El acierto 1X2 solo es estadísticamente significativo sobre una muestra amplia.
La literatura sitúa a los modelos Elo+Poisson serios y a las casas de apuestas en
torno al 50–55 % de acierto 1X2 a lo largo de un torneo; el fútbol tiene un techo
de predictibilidad bajo por naturaleza (pocos goles, alto peso del azar). Las cifras
con pocos partidos jugados son ruido, no señal: la métrica gana sentido a partir de
varias decenas de encuentros. El sistema reporta el número real sin inflarlo.

---

## La capa de IA (Spring AI)

`AnalisisMundialService` toma las probabilidades ya calculadas por el modelo y las
**inyecta en un prompt** hacia el LLM activo (*context injection*): el modelo
matemático manda y el LLM solo redacta la narrativa. El LLM nunca produce ni altera
probabilidades.

El proveedor se conmuta por variable de entorno, sin tocar código (perfiles de
Spring en `application.yml`):

```
LLM_PROVIDER=ollama   # local por defecto (Llama 3)
LLM_PROVIDER=claude   # producción (requiere ANTHROPIC_API_KEY)
LLM_PROVIDER=gemini   # producción alternativa (requiere config GCP)
```

Si el LLM no responde, el servicio **degrada** a un análisis determinístico basado
en las cifras del modelo, en vez de romper la respuesta.

---

## API REST

| Método | Endpoint | Devuelve |
|---|---|---|
| GET | `/api/predicciones` | Todos los partidos con su predicción |
| GET | `/api/predicciones/estado/{estado}` | Filtra por PROGRAMADO \| FINALIZADO \| EN_VIVO |
| GET | `/api/predicciones/{id}/analisis` | Narrativa táctica IA de un partido |
| GET | `/api/ranking` | Ranking Elo de selecciones |
| GET | `/api/metricas` | Precisión global del modelo |
| GET | `/actuator/health` | Health check (para OCI/Docker) |

---

## Quickstart local

**Requisitos:** Docker + Docker Compose, JDK 21 y Maven (para el backend).
Opcional: Ollama corriendo en local para la narrativa IA.

El proyecto usa rutas relativas en su `docker-compose.yml`, por lo que los comandos
de Compose se ejecutan desde la raíz del proyecto pasando el archivo de entorno y el
directorio de proyecto explícitamente.

```bash
# 1. Variables de entorno
cp .env.example .env        # edita credenciales de la BD si lo deseas

# 2. Base de datos
docker compose --env-file .env -f infra/docker-compose.yml up -d db

# 3. Pipeline de datos (ingesta worldcup26.ir + Elo + predicciones)
docker compose --env-file .env -f infra/docker-compose.yml run --rm data-engine

# 4. Backend (API + dashboard en :8080)
cd spring-ai-backend
mvn spring-boot:run \
  "-Dspring-boot.run.jvmArguments=-Dspring.datasource.url=jdbc:postgresql://localhost:5432/mundial -Dspring.datasource.username=mundial -Dspring.datasource.password=mundial2026segura"

# 5. Abrir el dashboard
#    http://localhost:8080
```

> En Windows/PowerShell conviene definir un atajo para Compose:
> ```powershell
> function dc { docker compose --env-file .env --project-directory . -f infra/docker-compose.yml @args }
> ```
> y usar `dc up -d db`, `dc run --rm data-engine`, etc.

### Actualización diaria

Durante el torneo, basta con re-ejecutar el pipeline (baja resultados nuevos,
recalibra Elo, re-predice) y reiniciar el backend:

```bash
dc run --rm data-engine        # sin --build si no cambió el código Python
# reiniciar el backend para refrescar el dashboard
```

### Desarrollo del motor Python sin Docker

```bash
cd data-engine
pip install -r requirements.txt
python scripts/elo_engine.py        # self-test del modelo
python scripts/pipeline_diario.py    # pipeline completo
```

---

## Fuente de datos

[worldcup26.ir](https://worldcup26.ir) expone los partidos del Mundial 2026 vía
`GET /get/games` (sin API key), con resultados en tiempo real, estado de partido,
hora local de sede y `stadium_id`. El endpoint `GET /get/stadiums` mapea cada
`stadium_id` a su ciudad, lo que permite convertir la hora de cada partido a la zona
horaria del usuario.

`api_client.py` normaliza esa respuesta a un contrato estable
(`{fixture, league, teams, goals}`), de modo que cambiar de fuente de datos en el
futuro solo requiere reescribir ese único módulo. Los cruces de eliminatoria aún sin
definir (placeholders tipo "Winner Group A") se filtran automáticamente y entran solos
cuando la fuente publica los equipos clasificados.

---

## Estructura del repositorio

```
mundial-ai-predictor/
├── data-engine/                  # Motor Python (Elo, Poisson, ETL)
│   ├── scripts/
│   │   ├── elo_engine.py         # modelo matemático + ratings Elo + self-test
│   │   ├── api_client.py         # cliente worldcup26.ir + conversión horaria
│   │   ├── db.py                 # capa de acceso a datos (psycopg3)
│   │   └── pipeline_diario.py    # orquestador ETL
│   ├── requirements.txt
│   └── Dockerfile
├── spring-ai-backend/            # API REST + IA (Spring Boot)
│   ├── src/main/java/com/mundial/
│   │   ├── config/               # LlmConfig (conmutador de proveedor)
│   │   ├── controllers/          # PrediccionController
│   │   ├── models/               # entidades JPA
│   │   ├── repositories/         # Spring Data JPA
│   │   ├── services/             # AnalisisMundialService + PrediccionService
│   │   └── dto/
│   ├── src/main/resources/
│   │   ├── application.yml        # datasource + perfiles LLM
│   │   ├── prompts/               # plantilla de narrativa táctica
│   │   └── static/index.html      # dashboard web
│   ├── pom.xml
│   └── Dockerfile
├── infra/
│   ├── init.sql                   # esquema de BD
│   └── docker-compose.yml         # orquestación
└── docs/
    ├── DESPLIEGUE_OCI.md          # guía de despliegue a la nube
    └── *.png                      # capturas
```

---

## Decisiones de diseño

- **El esquema lo gobierna `init.sql`, no Hibernate.** El backend corre con
  `ddl-auto: none`: la base de datos es la fuente de verdad del esquema y Hibernate
  no la modifica ni la valida.
- **Contrato de datos estable.** El pipeline consume un formato normalizado
  independiente de la fuente, de modo que la fuente de datos es intercambiable sin
  tocar el modelo, el backend ni el dashboard.
- **Predicción inmutable.** Una vez generada para un partido, la predicción se
  congela; la evaluación posterior nunca la reescribe. Esto garantiza que la métrica
  de precisión sea honesta.
- **Resiliencia sobre vistosidad.** La capa de IA degrada con elegancia: si el LLM
  cae, el usuario sigue recibiendo un análisis útil derivado del modelo.

---

## Roadmap

- [ ] Despliegue a OCI con cron diario (guía en `docs/DESPLIEGUE_OCI.md`)
- [ ] Acumular la muestra del torneo y comparar la precisión contra las cuotas de
      cierre del mercado como línea base
- [ ] Endpoint y vista para la fase eliminatoria (entra automáticamente al
      definirse los cruces)

---

## Licencia y atribución

- Datos de partidos: worldcup26.ir.
- Ratings Elo de referencia: World Football Elo Ratings (eloratings.net),
  publicados bajo licencia de reutilización permisiva.