SECRET_KEY = "test-only"
INSTALLED_APPS = ["django.contrib.contenttypes", "mospi_mcp"]
DATABASES = {"default": {"ENGINE": "django.db.backends.sqlite3", "NAME": ":memory:"}}
CACHES = {
    "default": {
        "BACKEND": "django.core.cache.backends.locmem.LocMemCache",
        "LOCATION": "mospi-mcp-tests",
    }
}
ROOT_URLCONF = "mospi_mcp.urls"
USE_TZ = True
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"
MOSPI_MCP_CACHE_SECONDS = 3600
MOSPI_MCP_REQUIRE_AUTH = False
MOSPI_MCP_RATE_LIMIT_PER_MINUTE = 30

