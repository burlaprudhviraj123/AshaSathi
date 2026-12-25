FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

RUN mkdir -p /app/data && python manage.py migrate --noinput

CMD ["sh", "-c", "python manage.py migrate --noinput && (python manage.py sync_mospi_product --product NSS71H || echo 'NSS71H initial sync failed') & exec uvicorn server_project.asgi:application --host 0.0.0.0 --port ${PORT:-8000}"]
