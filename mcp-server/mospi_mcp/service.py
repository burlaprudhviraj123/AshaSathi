import hashlib
import json
import re
import asyncio
from datetime import timedelta

from asgiref.sync import sync_to_async
from django.conf import settings
from django.core.cache import cache
from django.db import transaction
from django.utils import timezone

from .client import MospiMCPClient, MospiMCPError
from .models import MospiCachedResponse, MospiProductSnapshot
from .serializers import normalized_name, normalize_records
from .tools import PRODUCT_ALIASES, SOURCE_NAME


class MospiRequestError(ValueError):
    pass


class MospiSyncError(RuntimeError):
    pass


def _datasets_from_response(response):
    datasets = response.get("datasets", {})
    if isinstance(datasets, dict):
        return datasets
    if isinstance(datasets, list):
        return {str(item.get("code") or item.get("name")): item for item in datasets}
    return {}


def _indicator_list(response):
    indicators = response.get("data", response.get("indicators", []))
    return indicators if isinstance(indicators, list) else []


def _indicator_by_code(indicators, indicator_code):
    for item in indicators:
        if str(item.get("indicator_code")) == str(indicator_code):
            return item
    raise MospiRequestError("indicator_code is not available for this dataset.")


def _dataset_for_product(dataset):
    product_code = str(dataset).strip().upper()
    alias = PRODUCT_ALIASES.get(product_code)
    if alias:
        return product_code, alias["dataset"], alias
    return product_code, product_code, None


def indicator_description(indicator):
    return str(indicator.get("label") or indicator.get("description") or "")


def _api_parameter_names(metadata):
    return {
        str(item.get("name", "")).casefold(): item.get("name")
        for item in metadata.get("api_params", [])
        if isinstance(item, dict) and item.get("name")
    }


def _option_list(metadata, parameter_name):
    values = metadata.get("data", {})
    if not isinstance(values, dict):
        return []
    key = parameter_name.casefold()
    aliases = {
        "state_code": ("state", "states"),
        "survey_code": ("survey", "surveys"),
        "sector_code": ("sector", "sectors"),
        "sub_indicator_code": ("sub_indicator", "sub_indicators"),
    }
    for candidate in aliases.get(key, (key.removesuffix("_code"),)):
        for actual, options in values.items():
            if str(actual).casefold() == candidate and isinstance(options, list):
                return options
    return []


def _resolve_option(options, requested, field, parameter_name=None):
    for option in options:
        if not isinstance(option, dict):
            continue
        label = (
            option.get("label")
            or option.get("description")
            or option.get("name")
            or ""
        )
        code = option.get("id")
        if parameter_name:
            code_key = parameter_name.casefold()
            code = option.get(code_key, code)
            if code is None and code_key.endswith("_code"):
                code = option.get(code_key.removesuffix("_code") + "_code")
        if normalized_name(label) == normalized_name(requested):
            if code is not None:
                return code
        if code is not None and str(code) == str(requested):
            return code
        if option.get("id") is not None and str(option["id"]) == str(requested):
            return option["id"]
    raise MospiRequestError(f"{field} is not an available MoSPI filter value.")


def _validated_filter_value(metadata, parameter_name, value):
    if not isinstance(value, (str, int)) or isinstance(value, bool):
        raise MospiRequestError(f"{parameter_name} must be a scalar value.")
    parameter = next(
        (
            item
            for item in metadata.get("api_params", [])
            if isinstance(item, dict)
            and str(item.get("name", "")).casefold() == parameter_name.casefold()
        ),
        {},
    )
    schema = parameter.get("schema", {})
    text = str(value)
    if len(text) > 150:
        raise MospiRequestError(f"{parameter_name} is too long.")
    if schema.get("enum") and text not in {str(item) for item in schema["enum"]}:
        raise MospiRequestError(f"{parameter_name} is not an allowed value.")
    pattern = schema.get("pattern")
    if pattern and not re.fullmatch(pattern, text):
        raise MospiRequestError(f"{parameter_name} has an invalid format.")
    if schema.get("type") == "integer":
        if not text.isdigit():
            raise MospiRequestError(f"{parameter_name} must be an integer.")
        number = int(text)
        if number < schema.get("minimum", number):
            raise MospiRequestError(f"{parameter_name} is below its minimum.")
        if number > schema.get("maximum", number):
            raise MospiRequestError(f"{parameter_name} exceeds its maximum.")
        return number
    return value


def _cache_key(dataset, indicator_code, location, filters):
    encoded = json.dumps(
        {
            "schema_version": 2,
            "dataset": dataset,
            "indicator_code": str(indicator_code),
            "location": location,
            "filters": filters,
        },
        sort_keys=True,
        separators=(",", ":"),
    ).encode("utf-8")
    return hashlib.sha256(encoded).hexdigest()


def _read_persistent(cache_key):
    try:
        return MospiCachedResponse.objects.get(cache_key=cache_key)
    except MospiCachedResponse.DoesNotExist:
        return None


def _save_persistent(cache_key, dataset, indicator_code, filters, payload, retrieved_at, ttl):
    MospiCachedResponse.objects.update_or_create(
        cache_key=cache_key,
        defaults={
            "dataset": dataset,
            "indicator_code": str(indicator_code),
            "filters": filters,
            "payload": payload,
            "retrieved_at": retrieved_at,
            "expires_at": retrieved_at + timedelta(seconds=ttl),
        },
    )


async def _cached(cache_key):
    cached = await sync_to_async(cache.get, thread_sensitive=True)(cache_key)
    if cached is not None:
        return cached
    entry = await sync_to_async(_read_persistent, thread_sensitive=True)(cache_key)
    if entry is None:
        return None
    value = {"payload": entry.payload, "retrieved_at": entry.retrieved_at}
    remaining = max(1, int((entry.expires_at - timezone.now()).total_seconds()))
    if remaining > 0:
        await sync_to_async(cache.set, thread_sensitive=True)(
            cache_key, value, timeout=remaining
        )
    return value


async def _persist(cache_key, dataset, indicator_code, filters, payload, retrieved_at):
    ttl = int(getattr(settings, "MOSPI_MCP_CACHE_SECONDS", 21600))
    value = {"payload": payload, "retrieved_at": retrieved_at}
    await sync_to_async(_save_persistent, thread_sensitive=True)(
        cache_key, dataset, indicator_code, filters, payload, retrieved_at, ttl
    )
    await sync_to_async(cache.set, thread_sensitive=True)(
        cache_key, value, timeout=ttl
    )


async def list_datasets():
    async with MospiMCPClient() as client:
        return await client.call_tool("list_datasets", {})


async def list_indicators(dataset):
    product_code, source_dataset, alias = _dataset_for_product(dataset)
    async with MospiMCPClient() as client:
        catalog = _datasets_from_response(
            await client.call_tool("list_datasets", {})
        )
        if source_dataset not in catalog:
            raise MospiRequestError("dataset is not available from MoSPI.")
        response = await client.call_tool(
            "get_indicators", {"dataset": source_dataset}
        )
        indicators = _indicator_list(response)
        if alias:
            return [
                item
                for item in indicators
                if alias["indicator_min"]
                <= int(item.get("indicator_code", 0))
                <= alias["indicator_max"]
            ]
        return indicators


async def fetch_full_product(
    product_code="NSS71H",
    *,
    page_size=100,
    request_delay=0.2,
    progress=None,
):
    product_code, source_dataset, alias = _dataset_for_product(product_code)
    if alias is None:
        raise MospiRequestError("Only a documented MoSPI product alias can be synced.")
    if not isinstance(page_size, int) or isinstance(page_size, bool) or not 1 <= page_size <= 100:
        raise MospiRequestError("page_size must be between 1 and 100.")
    if (
        not isinstance(request_delay, (int, float))
        or isinstance(request_delay, bool)
        or not 0 <= request_delay <= 5
    ):
        raise MospiRequestError("request_delay must be between 0 and 5 seconds.")

    async with MospiMCPClient() as client:
        catalog = _datasets_from_response(
            await client.call_tool("list_datasets", {})
        )
        if source_dataset not in catalog:
            raise MospiSyncError("The configured source dataset is unavailable.")
        indicators = _indicator_list(
            await client.call_tool("get_indicators", {"dataset": source_dataset})
        )
        selected = []
        for item in indicators:
            try:
                code = int(item.get("indicator_code"))
            except (TypeError, ValueError):
                continue
            if alias["indicator_min"] <= code <= alias["indicator_max"]:
                selected.append((code, item))
        selected.sort(key=lambda entry: entry[0])
        if not selected or len({code for code, _ in selected}) != len(selected):
            raise MospiSyncError("MoSPI returned an empty or ambiguous product catalog.")

        collected = []
        indicator_pages = []
        total_rows = 0
        for code, indicator in selected:
            rows = []
            expected_records = None
            expected_pages = None
            for page in range(1, 1001):
                response = await client.call_tool(
                    "get_data",
                    {
                        "dataset": source_dataset,
                        "filters": {
                            **alias["filters"],
                            "indicator_code": code,
                            "limit": page_size,
                            "page": page,
                        },
                    },
                )
                if response.get("statusCode") is not True:
                    raise MospiSyncError(
                        f"MoSPI did not confirm success for indicator {code}, page {page}."
                    )
                metadata = response.get("meta_data")
                page_rows = response.get("data")
                if not isinstance(metadata, dict) or not isinstance(page_rows, list):
                    raise MospiSyncError(
                        f"MoSPI returned an invalid paginated response for indicator {code}."
                    )
                try:
                    reported_page = int(metadata["page"])
                    reported_records = int(metadata["totalRecords"])
                    reported_pages = int(metadata["totalPages"])
                except (KeyError, TypeError, ValueError) as exc:
                    raise MospiSyncError(
                        f"MoSPI pagination metadata is incomplete for indicator {code}."
                    ) from exc
                if reported_page != page or reported_records < 0 or not 0 <= reported_pages <= 1000:
                    raise MospiSyncError(
                        f"MoSPI pagination metadata is inconsistent for indicator {code}."
                    )
                if expected_records is None:
                    expected_records = reported_records
                    expected_pages = reported_pages
                    if total_rows + expected_records > 100000:
                        raise MospiSyncError(
                            "The product exceeds the 100,000-row sync safety limit."
                        )
                elif (
                    reported_records != expected_records
                    or reported_pages != expected_pages
                ):
                    raise MospiSyncError(
                        f"MoSPI pagination totals changed during indicator {code} sync."
                    )
                if any(not isinstance(row, dict) for row in page_rows):
                    raise MospiSyncError(
                        f"MoSPI returned a non-record value for indicator {code}."
                    )
                rows.extend(page_rows)
                if progress:
                    progress(code, page, expected_pages)
                if request_delay:
                    await asyncio.sleep(request_delay)
                if page >= expected_pages:
                    break
            if expected_records is None or expected_pages is None:
                raise MospiSyncError(f"MoSPI returned no pagination data for indicator {code}.")
            if len(rows) != expected_records:
                raise MospiSyncError(
                    f"Indicator {code} was incomplete: received {len(rows)} "
                    f"of {expected_records} rows."
                )
            total_rows += len(rows)
            indicator_pages.append(
                {
                    "indicator_code": code,
                    "total_records": expected_records,
                    "total_pages": expected_pages,
                    "page_size": page_size,
                }
            )
            collected.append((code, indicator, rows))

    retrieved_at = timezone.now()
    records = []
    for code, indicator, rows in collected:
        normalized = normalize_records(
            {"data": rows},
            dataset=source_dataset,
            indicator=indicator,
            location={},
            retrieved_at=retrieved_at,
            source=SOURCE_NAME,
        )
        for record in normalized["records"]:
            record["indicator_code"] = code
            record["survey_code"] = alias["filters"]["survey_code"]
        records.extend(normalized["records"])

    return {
        "source": SOURCE_NAME,
        "product_code": product_code,
        "dataset": source_dataset,
        "product_filters": alias["filters"],
        "source_dataset_description": catalog[source_dataset].get("description"),
        "indicators": [
            {"indicator_code": code, **indicator}
            for code, indicator, _ in collected
        ],
        "pagination": indicator_pages,
        "page_count": sum(item["total_pages"] for item in indicator_pages),
        "indicator_count": len(collected),
        "total_records": len(records),
        "records": records,
        "retrieved_at": retrieved_at.isoformat(),
        "complete": True,
    }


def save_product_snapshot(payload):
    retrieved_at = timezone.now()
    ttl = int(getattr(settings, "MOSPI_MCP_PRODUCT_CACHE_SECONDS", 604800))
    with transaction.atomic():
        return MospiProductSnapshot.objects.update_or_create(
            product_code=payload["product_code"],
            defaults={
                "dataset": payload["dataset"],
                "payload": payload,
                "total_records": payload["total_records"],
                "indicator_count": payload["indicator_count"],
                "retrieved_at": retrieved_at,
                "expires_at": retrieved_at + timedelta(seconds=ttl),
            },
        )[0]


async def get_metadata(dataset, indicator_code):
    product_code, source_dataset, alias = _dataset_for_product(dataset)
    async with MospiMCPClient() as client:
        catalog = _datasets_from_response(
            await client.call_tool("list_datasets", {})
        )
        if source_dataset not in catalog:
            raise MospiRequestError("dataset is not available from MoSPI.")
        indicators = _indicator_list(
            await client.call_tool("get_indicators", {"dataset": source_dataset})
        )
        indicator = _indicator_by_code(indicators, indicator_code)
        if alias and not (
            alias["indicator_min"]
            <= int(indicator.get("indicator_code", 0))
            <= alias["indicator_max"]
        ):
            raise MospiRequestError(
                f"indicator_code is outside the {product_code} product."
            )
        metadata = await client.call_tool(
            "get_metadata",
            {"dataset": source_dataset, "indicator_code": int(indicator_code)},
        )
        result = {
            "product_code": product_code,
            "dataset": source_dataset,
            "indicator": indicator,
            "metadata": metadata,
        }
        if alias:
            result["product_filters"] = alias["filters"]
        return result


async def fetch_indicator(
    dataset,
    indicator_code,
    location,
    *,
    filters=None,
    refresh=False,
):
    product_code, source_dataset, alias = _dataset_for_product(dataset)
    filters = {
        str(key).casefold(): value for key, value in (filters or {}).items()
    }
    if alias:
        for key, value in alias["filters"].items():
            supplied = filters.get(key.casefold())
            if supplied is not None and str(supplied) != str(value):
                raise MospiRequestError(
                    f"{key} must match the {product_code} product."
                )
            filters[key.casefold()] = value
    try:
        indicator_number = int(indicator_code)
    except (TypeError, ValueError) as exc:
        raise MospiRequestError("indicator_code must be an integer.") from exc
    if alias and not (
        alias["indicator_min"] <= indicator_number <= alias["indicator_max"]
    ):
        raise MospiRequestError(
            f"indicator_code is outside the {product_code} product."
        )
    key = _cache_key(dataset, indicator_code, location, filters)
    ttl = int(getattr(settings, "MOSPI_MCP_CACHE_SECONDS", 21600))
    cached = await _cached(key)
    if (
        cached
        and not refresh
        and cached["retrieved_at"] + timedelta(seconds=ttl) > timezone.now()
    ):
        return {
            **cached["payload"],
            "cache": {
                "is_cached": True,
                "last_successful_sync": cached["retrieved_at"].isoformat(),
                "status": "current",
            },
        }

    try:
        async with MospiMCPClient() as client:
            catalog = _datasets_from_response(
                await client.call_tool("list_datasets", {})
            )
            if source_dataset not in catalog:
                raise MospiRequestError("dataset is not available from MoSPI.")

            indicators = _indicator_list(
                await client.call_tool(
                    "get_indicators", {"dataset": source_dataset}
                )
            )
            indicator = _indicator_by_code(indicators, indicator_code)
            if alias and not (
                alias["indicator_min"]
                <= int(indicator.get("indicator_code", 0))
                <= alias["indicator_max"]
            ):
                raise MospiRequestError(
                    f"indicator_code is outside the {product_code} product."
                )
            supplied_filters = filters
            metadata_properties = client.tool_schema("get_metadata").get(
                "properties", {}
            )
            required_metadata = set(
                client.tool_schema("get_metadata").get("required", [])
            )
            metadata_arguments = {
                "dataset": source_dataset,
                "indicator_code": indicator_number,
            }
            for key, value in supplied_filters.items():
                property_name = next(
                    (
                        name
                        for name in metadata_properties
                        if name.casefold() == key
                    ),
                    None,
                )
                if property_name in {None, "dataset", "indicator_code"}:
                    continue
                schema = metadata_properties[property_name]
                alternatives = schema.get("anyOf", [])
                accepts_integer = schema.get("type") == "integer" or any(
                    option.get("type") == "integer" for option in alternatives
                )
                accepts_string = schema.get("type") == "string" or any(
                    option.get("type") == "string" for option in alternatives
                )
                if accepts_integer and str(value).isdigit():
                    metadata_arguments[property_name] = int(value)
                elif accepts_string:
                    metadata_arguments[property_name] = value
                elif property_name in required_metadata:
                    raise MospiRequestError(
                        f"{property_name} must be a valid metadata parameter."
                    )
            metadata = await client.call_tool("get_metadata", metadata_arguments)
            names = _api_parameter_names(metadata)
            state_parameter = names.get("state_code")
            if not state_parameter:
                raise MospiRequestError(
                    "This indicator does not expose a documented state filter; "
                    "a location-specific query cannot be made safely."
                )

            state_options = _option_list(metadata, state_parameter)
            if not state_options:
                raise MospiRequestError(
                    "MoSPI did not provide valid state filter values for this indicator."
                )
            state_code = _resolve_option(
                state_options, location["state"], "state", state_parameter
            )
            selected_filters = {state_parameter: state_code}

            for key, value in filters.items():
                api_name = names.get(str(key).casefold())
                if not api_name:
                    raise MospiRequestError(f"{key} is not a documented filter.")
                if str(api_name).casefold() == "state_code":
                    requested_code = _resolve_option(
                        state_options, value, "state", api_name
                    )
                    if str(requested_code) != str(state_code):
                        raise MospiRequestError(
                            "The state filter must match the requested state."
                        )
                    continue
                options = _option_list(metadata, api_name)
                if options:
                    selected_filters[api_name] = _resolve_option(
                        options, value, key, api_name
                    )
                else:
                    selected_filters[api_name] = _validated_filter_value(
                        metadata, api_name, value
                    )

            selected_filters["indicator_code"] = indicator_number
            response = await client.call_tool(
                "get_data",
                {"dataset": source_dataset, "filters": selected_filters},
            )
    except MospiMCPError:
        if cached:
            return {
                **cached["payload"],
                "cache": {
                    "is_cached": True,
                    "last_successful_sync": cached["retrieved_at"].isoformat(),
                    "status": "stale",
                    "refresh_error": "MoSPI is currently unavailable.",
                },
            }
        raise

    retrieved_at = timezone.now()
    normalized = normalize_records(
        response,
        dataset=source_dataset,
        indicator=indicator,
        location=location,
        retrieved_at=retrieved_at,
        source=SOURCE_NAME,
    )
    normalized["filters"] = selected_filters
    normalized["source_dataset_description"] = catalog[source_dataset].get(
        "description"
    )
    if alias:
        normalized["product_code"] = product_code
    await _persist(
        key, source_dataset, indicator_code, selected_filters, normalized, retrieved_at
    )
    return {
        **normalized,
        "cache": {
            "is_cached": False,
            "last_successful_sync": retrieved_at.isoformat(),
            "status": "current",
        },
    }


async def health_indicator_catalog(dataset="NFHS"):
    indicators = await list_indicators(dataset)
    product_code, _, alias = _dataset_for_product(dataset)
    if product_code == "NFHS":
        return indicators
    if alias:
        return [
            item
            for item in indicators
            if any(
                term in indicator_description(item).casefold()
                for term in (
                    "health",
                    "hospital",
                    "medical",
                    "ailment",
                    "childbirth",
                    "aged persons",
                    "treatment",
                )
            )
        ]
    terms = (
        "health",
        "maternal",
        "matern",
        "child",
        "family",
        "women",
        "woman",
        "vaccin",
        "mortality",
        "nutrition",
        "population",
        "sanitation",
        "water",
        "hospital",
        "healthcare",
        "fertility",
        "ayush",
        "waste",
        "medical",
        "hospital",
        "ailment",
        "disability",
        "hygiene",
        "treatment",
        "sanitation",
        "water",
        "birth",
        "tobacco",
        "alcohol",
        "blood",
        "cancer",
        "hiv",
    )
    return [
        item
        for item in indicators
        if any(term in indicator_description(item).casefold() for term in terms)
    ]


def compatible_comparison(left, right):
    if (
        left.get("dataset") != right.get("dataset")
        or left.get("indicator", {}).get("indicator_code")
        != right.get("indicator", {}).get("indicator_code")
    ):
        return False
    left_periods = {record.get("reporting_period") for record in left.get("records", [])}
    right_periods = {record.get("reporting_period") for record in right.get("records", [])}
    return bool(left_periods.intersection(right_periods))

