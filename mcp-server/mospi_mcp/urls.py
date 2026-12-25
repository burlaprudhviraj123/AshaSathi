from django.urls import path

from . import views

app_name = "mospi_mcp"

urlpatterns = [
    path("available-datasets/", views.available_datasets, name="available-datasets"),
    path("health-overview/", views.health_overview, name="health-overview"),
    path(
        "products/<slug:product_code>/",
        views.product_snapshot,
        name="product-snapshot",
    ),
    path("metadata/", views.indicator_metadata, name="metadata"),
    path("village-indicators/", views.village_indicators, name="village-indicators"),
    path("demographics/", views.demographics, name="demographics"),
    path(
        "healthcare-infrastructure/",
        views.healthcare_infrastructure,
        name="healthcare-infrastructure",
    ),
    path("health-comparison/", views.health_comparison, name="health-comparison"),
]

