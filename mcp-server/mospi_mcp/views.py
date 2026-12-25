import asyncio
import logging
import math
import re

from asgiref.sync import sync_to_async
from django.conf import settings
from django.core.cache import cache
from django.http import HttpResponse, JsonResponse
from django.utils import timezone

from .client import MospiMCPError
from .models import MospiProductSnapshot
from .serializers import InvalidLocation, normalize_location
from .service import (
    MospiRequestError,
    fetch_indicator,
    get_metadata,
    health_indicator_catalog,
    indicator_description,
    list_datasets,
)
from .tools import PRODUCT_ALIASES

logger = logging.getLogger("mospi_mcp.audit")
_DATASET = re.compile(r"^[A-Z0-9]{2,16}$")


def _dataset_from_request(request, default=None):
    dataset = request.GET.get("dataset")
    product = request.GET.get("product")
    if product:
        if dataset and dataset.upper() != product.upper():
            raise MospiRequestError("Use either dataset or product, not conflicting values.")
        return product.upper()
    return (dataset or default or "").upper()


def _product_metadata(product_code):
    alias = PRODUCT_ALIASES.get(product_code)
    if not alias:
        return {"dataset": product_code}
    return {
        "dataset": alias["dataset"],
        "product_code": product_code,
        "product_filters": alias["filters"],
    }


def integration_home(request):
    return HttpResponse(
        """<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>ArogyaSathi MoSPI Integration</title>
</head>
<body>
  <main>
    <h1>ArogyaSathi MoSPI integration</h1>
    <p>The Django integration server is running.</p>
    <p>These read-only aggregate-statistics endpoints are public and rate limited.</p>
    <ul>
      <li><a href="/api/mospi/available-datasets/">Available datasets</a></li>
      <li><a href="/api/mospi/health-overview/">Health indicator catalogue</a></li>
      <li><a href="/api/mospi/products/nss71h/">NSS71H complete product snapshot</a></li>
      <li><a href="/api/mospi/health-comparison/">Geographic comparison availability</a></li>
    </ul>
    <p>This checkout contains the backend integration, not the ArogyaSathi dashboard.</p>
  </main>
</body>
</html>""",
        content_type="text/html; charset=utf-8",
    )


async def _authorize_and_throttle(request, endpoint):
    user = getattr(request, "user", None)
    authenticated = bool(user and user.is_authenticated)
    if getattr(settings, "MOSPI_MCP_REQUIRE_AUTH", False) and not authenticated:
        return JsonResponse({"error": "Authentication required."}, status=401)

    limit = int(getattr(settings, "MOSPI_MCP_RATE_LIMIT_PER_MINUTE", 30))
    subject = f"user:{user.pk}" if authenticated else f"ip:{request.META.get('REMOTE_ADDR', 'unknown')}"
    key = f"mospi:rate:{subject}:{endpoint}"
    added = await sync_to_async(cache.add, thread_sensitive=True)(
        key, 1, timeout=60
    )
    if not added:
        try:
            count = await sync_to_async(cache.incr, thread_sensitive=True)(key)
        except ValueError:
            added = await sync_to_async(cache.add, thread_sensitive=True)(
                key, 1, timeout=60
            )
            count = 1 if added else await sync_to_async(
                cache.incr, thread_sensitive=True
            )(key)
        if count > limit:
            return JsonResponse({"error": "Rate limit exceeded."}, status=429)
    return None


def _audit(request, endpoint, dataset=None, indicator_code=None, cache_status=None):
    logger.info(
        "MoSPI API request",
        extra={
            "mospi_endpoint": endpoint,
            "user_id": getattr(getattr(request, "user", None), "pk", None),
            "dataset": dataset,
            "indicator_code": indicator_code,
            "cache_status": cache_status,
        },
    )


def _failure(exc):
    if isinstance(exc, MospiRequestError):
        return JsonResponse({"error": str(exc)}, status=400)
    if isinstance(exc, MospiMCPError):
        return JsonResponse(
            {"error": "MoSPI is temporarily unavailable; cached results remain available."},
            status=503,
        )
    logger.exception("Unexpected MoSPI integration failure")
    return JsonResponse({"error": "Unable to retrieve MoSPI statistics."}, status=500)


async def available_datasets(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "available-datasets")
    if denied:
        return denied
    try:
        result = await list_datasets()
        _audit(request, "available-datasets")
        return JsonResponse(
            {
                "source": "MoSPI e-Sankhyiki MCP Server",
                **result,
                "product_aliases": [
                    {
                        "product_code": product_code,
                        "source_dataset": alias["dataset"],
                        "filters": alias["filters"],
                        "indicator_codes": {
                            "minimum": alias["indicator_min"],
                            "maximum": alias["indicator_max"],
                        },
                        "description": alias["description"],
                    }
                    for product_code, alias in PRODUCT_ALIASES.items()
                ],
            }
        )
    except (MospiMCPError, MospiRequestError) as exc:
        return _failure(exc)


async def health_overview(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "health-overview")
    if denied:
        return denied
    try:
        dataset = _dataset_from_request(request, "NFHS")
    except MospiRequestError as exc:
        return JsonResponse({"error": str(exc)}, status=400)
    if not _DATASET.fullmatch(dataset):
        return JsonResponse({"error": "Invalid dataset."}, status=400)
    try:
        result = await health_indicator_catalog(dataset)
        _audit(request, "health-overview", dataset=dataset)
        return JsonResponse(
            {
                "source": "MoSPI e-Sankhyiki MCP Server",
                **_product_metadata(dataset),
                "available_indicators": result,
                "note": (
                    "This catalogue lists source indicators; it does not imply "
                    "village-level availability. Request an indicator to retrieve values."
                ),
            }
        )
    except (MospiMCPError, MospiRequestError) as exc:
        return _failure(exc)


def _read_product_snapshot(product_code):
    try:
        return MospiProductSnapshot.objects.get(product_code=product_code)
    except MospiProductSnapshot.DoesNotExist:
        return None


async def product_snapshot(request, product_code):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "product-snapshot")
    if denied:
        return denied
    product_code = product_code.upper()
    alias = PRODUCT_ALIASES.get(product_code)
    if not alias:
        return JsonResponse({"error": "Unknown MoSPI product."}, status=404)

    raw_indicator = request.GET.get("indicator_code")
    indicator_code = None
    if raw_indicator is not None:
        if not raw_indicator.isdigit():
            return JsonResponse({"error": "indicator_code must be an integer."}, status=400)
        indicator_code = int(raw_indicator)
        if not alias["indicator_min"] <= indicator_code <= alias["indicator_max"]:
            return JsonResponse({"error": "indicator_code is outside this product."}, status=400)
    try:
        page = int(request.GET.get("page", "1"))
        page_size = int(request.GET.get("page_size", "100"))
    except (TypeError, ValueError):
        return JsonResponse({"error": "page and page_size must be integers."}, status=400)
    if page < 1 or not 1 <= page_size <= 500:
        return JsonResponse(
            {"error": "page must be positive and page_size must be between 1 and 500."},
            status=400,
        )

    snapshot = await sync_to_async(_read_product_snapshot, thread_sensitive=True)(
        product_code
    )
    if snapshot is None:
        return JsonResponse(
            {
                "error": "No complete local snapshot is available.",
                "sync_command": f"python manage.py sync_mospi_product --product {product_code}",
            },
            status=503,
        )
    payload = snapshot.payload
    records = payload["records"]
    if indicator_code is not None:
        records = [
            record
            for record in records
            if record["indicator_code"] == indicator_code
        ]
    total_records = len(records)
    total_pages = max(1, math.ceil(total_records / page_size))
    if page > total_pages:
        return JsonResponse({"error": "page exceeds the available page count."}, status=400)

    cache_status = "current" if snapshot.expires_at > timezone.now() else "stale"
    _audit(
        request,
        "product-snapshot",
        dataset=snapshot.dataset,
        indicator_code=indicator_code,
        cache_status=cache_status,
    )
    start = (page - 1) * page_size
    return JsonResponse(
        {
            "source": payload["source"],
            "product_code": product_code,
            "dataset": snapshot.dataset,
            "product_filters": payload["product_filters"],
            "source_dataset_description": payload["source_dataset_description"],
            "retrieved_at": snapshot.retrieved_at.isoformat(),
            "cache": {
                "is_cached": True,
                "last_successful_sync": snapshot.retrieved_at.isoformat(),
                "status": cache_status,
            },
            "complete_snapshot": payload["complete"],
            "indicator_count": payload["indicator_count"],
            "pagination": {
                "page": page,
                "page_size": page_size,
                "total_pages": total_pages,
                "total_records": total_records,
                "indicator_code": indicator_code,
            },
            "indicators": payload["indicators"],
            "records": records[start : start + page_size],
        }
    )


async def indicator_metadata(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "metadata")
    if denied:
        return denied
    try:
        dataset = _dataset_from_request(request)
    except MospiRequestError as exc:
        return JsonResponse({"error": str(exc)}, status=400)
    indicator_code = request.GET.get("indicator_code", "")
    if (
        not _DATASET.fullmatch(dataset)
        or not indicator_code.isdigit()
        or len(indicator_code) > 12
    ):
        return JsonResponse(
            {"error": "A valid dataset and indicator_code are required."}, status=400
        )
    try:
        result = await get_metadata(dataset, indicator_code)
        _audit(request, "metadata", dataset=dataset, indicator_code=indicator_code)
        return JsonResponse(result)
    except (MospiMCPError, MospiRequestError) as exc:
        return _failure(exc)


async def village_indicators(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "village-indicators")
    if denied:
        return denied
    try:
        dataset = _dataset_from_request(request, "NFHS")
    except MospiRequestError as exc:
        return JsonResponse({"error": str(exc)}, status=400)
    indicator_code = request.GET.get("indicator_code")
    if (
        not _DATASET.fullmatch(dataset)
        or not indicator_code
        or len(indicator_code) > 12
        or not indicator_code.isdigit()
    ):
        return JsonResponse(
            {"error": "A valid dataset and indicator_code are required."}, status=400
        )
    try:
        location = normalize_location(request.GET)
        filters = {
            key[len("filter_"):]: value
            for key, value in request.GET.items()
            if key.startswith("filter_")
        }
        result = await fetch_indicator(
            dataset,
            indicator_code,
            location,
            filters=filters,
            refresh=request.GET.get("refresh") == "1",
        )
        _audit(
            request,
            "village-indicators",
            dataset=dataset,
            indicator_code=indicator_code,
            cache_status=result.get("cache", {}).get("status"),
        )
        return JsonResponse(result)
    except (InvalidLocation, MospiMCPError, MospiRequestError) as exc:
        if isinstance(exc, InvalidLocation):
            return JsonResponse({"error": str(exc)}, status=400)
        return _failure(exc)


async def demographics(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "demographics")
    if denied:
        return denied
    try:
        dataset = _dataset_from_request(request, "NFHS")
    except MospiRequestError as exc:
        return JsonResponse({"error": str(exc)}, status=400)
    try:
        indicators = await health_indicator_catalog(dataset)
        demographic_terms = ("population", "household", "fertility", "marriage", "age")
        return JsonResponse(
            {
                "source": "MoSPI e-Sankhyiki MCP Server",
                **_product_metadata(dataset),
                "available_indicators": [
                    item
                    for item in indicators
                    if any(
                        term in indicator_description(item).casefold()
                        for term in demographic_terms
                    )
                ],
                "note": "Use /api/mospi/village-indicators/ with an indicator_code for values.",
            }
        )
    except (MospiMCPError, MospiRequestError) as exc:
        return _failure(exc)


async def healthcare_infrastructure(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "healthcare-infrastructure")
    if denied:
        return denied
    try:
        dataset = _dataset_from_request(request, "NSS71")
    except MospiRequestError as exc:
        return JsonResponse({"error": str(exc)}, status=400)
    try:
        indicators = await health_indicator_catalog(dataset)
        infrastructure_terms = ("hospital", "medical", "healthcare", "health facility")
        return JsonResponse(
            {
                "source": "MoSPI e-Sankhyiki MCP Server",
                **_product_metadata(dataset),
                "available_indicators": [
                    item
                    for item in indicators
                    if any(
                        term in indicator_description(item).casefold()
                        for term in infrastructure_terms
                    )
                ],
                "note": (
                    "Only indicators actually listed by MoSPI are returned; this "
                    "endpoint does not assert that facility-level inventory exists."
                ),
            }
        )
    except (MospiMCPError, MospiRequestError) as exc:
        return _failure(exc)


async def health_comparison(request):
    if request.method != "GET":
        return JsonResponse({"error": "GET is required."}, status=405)
    denied = await _authorize_and_throttle(request, "health-comparison")
    if denied:
        return denied
    _audit(request, "health-comparison")
    return JsonResponse(
        {
            "source": "MoSPI e-Sankhyiki MCP Server",
            "comparisons": [],
            "unavailable_comparisons": [
                "Village versus mandal",
                "Mandal versus district",
                "District versus state",
            ],
            "reason": (
                "The health dataset metadata inspected by this integration exposes "
                "state filters, not village, mandal, or district filters. Comparison "
                "is withheld unless compatible records and periods are available."
            ),
        }
    )

