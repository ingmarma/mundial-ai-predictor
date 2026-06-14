# Guía de despliegue a Oracle Cloud (OCI)

Esta guía lleva el sistema completo a tu instancia reciclada de OCI. Está escrita
para el caso real más común: una instancia **Ampere A1 (ARM64) con Ubuntu**.

> **La trampa #1 de OCI:** hay **dos** firewalls. Uno en la nube (Security List
> de la VCN) y otro en la propia máquina (iptables). Si abres el puerto solo en
> uno, el tráfico no pasa y perderás una hora confundido. Esta guía configura los
> dos. No te saltes ningún paso.

---

## Paso 0 — Reconocer la instancia reciclada

Conéctate y averigua qué tienes antes de tocar nada.

```bash
ssh ubuntu@<IP_PUBLICA_OCI>      # o 'opc@' si es Oracle Linux

# ¿ARM o x86? (define qué imágenes Docker usar)
uname -m                          # aarch64 = ARM64 ; x86_64 = AMD/Intel

# ¿Cuánta RAM? (define si Ollama local es viable)
free -h

# ¿Qué dejó el hackathon anterior corriendo?
docker ps -a
docker compose ls 2>/dev/null
```

Si ves `aarch64`, estás en ARM: las imágenes que usamos (`postgres:16-alpine`,
`eclipse-temurin`, `python:3.12-slim`, `grafana/grafana`) **tienen variante ARM64
oficial**, así que no hay problema. Ollama también corre en ARM, pero necesita
RAM: con 24 GB vas sobrado; con menos de 8 GB, usa Claude/Gemini en la nube en
lugar de Ollama local.

---

## Paso 1 — Limpiar el despliegue anterior

```bash
# Detener y borrar contenedores viejos del hackathon previo
docker ps -aq | xargs -r docker stop
docker ps -aq | xargs -r docker rm

# Liberar los puertos que vamos a usar (5432 interno, 8080 backend, 3000 grafana)
sudo lsof -i :8080 -i :3000 2>/dev/null   # ver qué los ocupa, si algo
# (mata por PID lo que sobre, o borra su contenedor)

# Opcional: limpiar imágenes y volúmenes huérfanos para recuperar disco
docker system prune -af --volumes        # CUIDADO: borra volúmenes sin usar
```

---

## Paso 2 — Instalar Docker (si no está)

```bash
# Si 'docker ps' ya funcionó en el Paso 0, salta este paso.
sudo apt update && sudo apt upgrade -y
sudo apt install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
     -o /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] \
https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo $VERSION_CODENAME) stable" | \
sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io \
     docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker $USER       # cierra sesión y vuelve a entrar tras esto
```

---

## Paso 3 — Abrir el firewall (LAS DOS CAPAS)

### Capa A — Security List de la VCN (en la consola web de OCI)

1. Consola OCI → **Networking → Virtual Cloud Networks → tu-VCN → Security Lists
   → Default Security List**.
2. **Add Ingress Rules**. Añade:

   | Source CIDR | Protocol | Dest Port | Para qué |
   |---|---|---|---|
   | `0.0.0.0/0` | TCP | `8080` | Backend + dashboard |
   | `0.0.0.0/0` | TCP | `3000` | Grafana *(solo si lo añades; ver nota)* |

   > **Nota sobre Grafana:** todavía no está en `docker-compose.yml` (es el
   > siguiente ítem del roadmap). Si aún no lo has añadido, **omite el puerto
   > 3000** en ambas capas de firewall hasta que el servicio exista.

   > El puerto **5432 (PostgreSQL) NO se abre**. La BD solo se habla por la red
   > interna de Docker. Exponerla a internet es un fallo de seguridad que un
   > jurado detecta al instante.

### Capa B — iptables en la instancia (vía SSH)

Ubuntu en OCI trae reglas de iptables que bloquean aunque la VCN permita.
Insértalas **antes** de la regla REJECT por defecto:

```bash
sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 8080 -j ACCEPT
sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 3000 -j ACCEPT

# Persistir tras reinicios
sudo apt install -y iptables-persistent
sudo netfilter-persistent save
```

Verifica que SSH (puerto 22) sigue permitido **antes** de cerrar la sesión, o te
quedas fuera de la máquina.

---

## Paso 4 — Subir el proyecto y configurar

```bash
# En tu máquina local: copia el proyecto a la instancia
scp -r mundial-ai-predictor ubuntu@<IP_PUBLICA_OCI>:~/

# En la instancia:
cd ~/mundial-ai-predictor
cp .env.example .env
nano .env
#   - Pon una POSTGRES_PASSWORD fuerte
#   - Pon tu API_FOOTBALL_KEY
#   - Si la instancia tiene <8GB RAM: LLM_PROVIDER=claude + ANTHROPIC_API_KEY
#     Si tiene 24GB: deja LLM_PROVIDER=ollama (y haz el Paso 5b)
```

---

## Paso 5a — Desplegar (con LLM en la nube: Claude/Gemini)

```bash
docker compose -f infra/docker-compose.yml up -d --build
docker compose -f infra/docker-compose.yml ps     # todo debe estar 'healthy'

# Correr el pipeline de datos la primera vez
docker compose -f infra/docker-compose.yml run --rm data-engine

# Ver el dashboard:  http://<IP_PUBLICA_OCI>:8080
```

## Paso 5b — (Opcional) Ollama local en la instancia ARM

Solo si tienes RAM (≥8 GB) y quieres LLM local sin costo de API:

```bash
curl -fsSL https://ollama.com/install.sh | sh
ollama pull llama3            # ~4.7 GB; en ARM tarda un poco
ollama serve &                # corre en :11434

# En .env deja LLM_PROVIDER=ollama y
# OLLAMA_BASE_URL=http://host.docker.internal:11434
# (el docker-compose ya añade el extra_host host.docker.internal)
docker compose -f infra/docker-compose.yml up -d --build
```

---

## Paso 6 — Automatizar el pipeline (cron)

Para que las predicciones y evaluaciones se actualicen solas durante el Mundial:

```bash
crontab -e
# Añade (corre cada 6 horas):
0 */6 * * * cd ~/mundial-ai-predictor && docker compose -f infra/docker-compose.yml run --rm data-engine >> ~/pipeline.log 2>&1
```

> Recuerda: API-Football free tier son 100 requests/día y la cuota se reinicia a
> las 00:00 UTC. Cada 6 horas = 4 corridas/día, de sobra dentro del límite.

---

## Paso 7 — Verificación final

```bash
# Health del backend
curl http://<IP_PUBLICA_OCI>:8080/actuator/health
# Esperado: {"status":"UP"}

# La API responde
curl http://<IP_PUBLICA_OCI>:8080/api/metricas

# Postgres NO está expuesto (esto DEBE fallar/colgar desde fuera)
nc -zv <IP_PUBLICA_OCI> 5432    # debe dar timeout/refused = bien
```

---

## Resolución de problemas

| Síntoma | Causa probable | Solución |
|---|---|---|
| El navegador no carga `:8080` | Falta una capa de firewall | Repasa Paso 3 (¿VCN **e** iptables?) |
| `curl localhost:8080` funciona en la instancia pero no desde fuera | Solo abriste iptables, no la VCN | Paso 3 Capa A |
| `exec format error` al arrancar un contenedor | Imagen x86 en máquina ARM | Usa tags multi-arch; reconstruye con `--build` en la instancia |
| Backend no arranca, error de BD | Postgres aún no está `healthy` | El compose ya tiene `depends_on healthy`; espera o revisa `docker compose logs db` |
| Ollama lento o se cae | Poca RAM | Cambia a `LLM_PROVIDER=claude` |
| El backend arranca pero el análisis IA da error | Sin proveedor LLM válido | Degrada solo: revisa logs; verifica la key del proveedor |

---

## Checklist de seguridad (para el jurado)

- [x] PostgreSQL **no** expuesto a internet (solo red Docker interna)
- [x] Contenedores corren como usuario **no-root** (ver Dockerfiles)
- [x] Secretos en `.env`, fuera del repositorio (`.gitignore`)
- [x] Solo los puertos 8080 y 3000 abiertos, en ambas capas de firewall
- [x] Health checks configurados para reinicio automático
