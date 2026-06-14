FROM python:3.12-slim

WORKDIR /app

# Dependencias del sistema mínimas para psycopg/scipy
RUN apt-get update && apt-get install -y --no-install-recommends \
    gcc && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY scripts/ ./scripts/

# Usuario no-root
RUN useradd -m appuser
USER appuser

# Por defecto corre el pipeline una vez y termina (ideal para cron externo).
CMD ["python", "scripts/pipeline_diario.py"]
