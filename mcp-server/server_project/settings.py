import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent

SECRET_KEY = os.environ.get("DJANGO_SECRET_KEY", "dev-railway-mospi-change-me")
DEBUG = os.environ.get("DJANGO_DEBUG", "false").lower() == "true"

ALLOWED_HOSTS = ["*"]

INSTALLED_APPS = [
    "django.contrib.contenttypes",
    "mospi_mcp",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.middleware.common.CommonMiddleware",
]

ROOT_URLCONF = "server_project.urls"
ASGI_APPLICATION = "server_project.asgi.application"

DATA_DIR = BASE_DIR / "data"
DATA_DIR.mkdir(parents=True, exist_ok=True)

DATABASES = {
    "default": {
        "ENGINE": "django.db.backends.sqlite3",
        "NAME": str(DATA_DIR / "db.sqlite3"),
    }
}

CACHES = {
    "default": {
        "BACKEND": "django.core.cache.backends.locmem.LocMemCache",
        "LOCATION": "mospi-mcp-cache",
    }
}

LANGUAGE_CODE = "en-us"
TIME_ZONE = "Asia/Kolkata"
USE_I18N = False
USE_TZ = True
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"

MOSPI_MCP_SERVER_URL = os.environ.get("MOSPI_MCP_SERVER_URL", "https://mcp.mospi.gov.in/")
MOSPI_MCP_TIMEOUT_SECONDS = int(os.environ.get("MOSPI_MCP_TIMEOUT_SECONDS", "30"))
MOSPI_MCP_CACHE_SECONDS = int(os.environ.get("MOSPI_MCP_CACHE_SECONDS", "21600"))
MOSPI_MCP_PRODUCT_CACHE_SECONDS = int(os.environ.get("MOSPI_MCP_PRODUCT_CACHE_SECONDS", "604800"))
MOSPI_MCP_REQUIRE_AUTH = os.environ.get("MOSPI_MCP_REQUIRE_AUTH", "false").lower() == "true"
MOSPI_MCP_RATE_LIMIT_PER_MINUTE = int(os.environ.get("MOSPI_MCP_RATE_LIMIT_PER_MINUTE", "60"))
