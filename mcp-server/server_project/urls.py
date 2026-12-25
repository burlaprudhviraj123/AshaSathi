from django.http import JsonResponse
from django.urls import include, path


def health(_request):
    return JsonResponse({"ok": True, "service": "mospi-mcp"})


urlpatterns = [
    path("", health, name="root-health"),
    path("health/", health, name="health"),
    path("health", health),
    path("api/mospi/", include("mospi_mcp.urls")),
]
