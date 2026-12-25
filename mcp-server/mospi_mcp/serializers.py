import re
from datetime import date, datetime


LOCATION_FIELDS = (
    "state",
    "district",
    "mandal",
    "block",
    "gram_panchayat",
    "village",
    "pincode",
)

_CONTROL_CHARS = re.compile(r"[\x00-\x1f\x7f]")
_PARENTHESES_UNIT = re.compile(
    r"\(([^()]*(?:\bper\b|%|percent|ratio|kg/day)[^()]*)\)\s*$",
    re.IGNORECASE,
)


class InvalidLocation(ValueError):
    pass


def normalize_location(values):
    location = {}
    for field in LOCATION_FIELDS:
        value = values.get(field)
        if value is None or value == "":
            continue
        if not isinstance(value, str):
            raise InvalidLocation(f"{field} must be a string.")
        value = value.strip()
        if not value or len(value) > 150 or _CONTROL_CHARS.search(value):
            raise InvalidLocation(f"{field} must be 1 to 150 printable characters.")
        location[field] = value
    if not location.get("state"):
        raise InvalidLocation("state is required.")
    if "pincode" in location and not re.fullmatch(r"\d{6}", location["pincode"]):
        raise InvalidLocation("pincode must contain exactly six digits.")
    return location


def normalized_name(value):
    return " ".join(str(value).casefold().split())


def _record_scope(record):
    keys = {str(key).casefold().replace(" ", "_") for key in record}
    for field, scope in (
        ("village", "village"),
        ("gram_panchayat", "gram_panchayat"),
        ("block", "block"),
        ("mandal", "mandal"),
        ("district", "district"),
        ("state", "state"),
    ):
        if field in keys:
            return scope
    return "national"


def _period(record):
    candidates = (
        "reporting_period",
        "period",
        "survey_period",
        "survey",
        "survey_year",
        "year",
        "financial_year",
        "quarter",
        "month",
    )
    lowered = {str(key).casefold(): value for key, value in record.items()}
    for key in candidates:
        if lowered.get(key) not in (None, ""):
            return str(lowered[key])
    return None


def _dimensions(record):
    standard_fields = {
        "indicator",
        "value",
        "unit",
        "units",
        "unit_name",
        "state",
        "district",
        "mandal",
        "block",
        "gram_panchayat",
        "village",
        "pincode",
        "reporting_period",
        "period",
        "survey",
        "survey_period",
        "survey_year",
        "year",
        "financial_year",
        "quarter",
        "month",
    }
    return {
        key: value
        for key, value in record.items()
        if str(key).casefold().replace(" ", "_") not in standard_fields
    }


def _unit(record, indicator):
    lowered = {str(key).casefold(): value for key, value in record.items()}
    for key in ("unit", "units", "unit_name"):
        if lowered.get(key) not in (None, ""):
            return lowered[key]
    label = str(
        record.get("indicator")
        or indicator.get("label")
        or indicator.get("description")
        or ""
    )
    match = _PARENTHESES_UNIT.search(label)
    return match.group(1).strip() if match else None


def normalize_records(
    payload,
    *,
    dataset,
    indicator,
    location=None,
    retrieved_at,
    source,
    cached=False,
):
    raw_records = payload.get("data", [])
    if isinstance(raw_records, dict):
        raw_records = [raw_records]
    if not isinstance(raw_records, list):
        raw_records = []

    records = []
    for raw in raw_records:
        if not isinstance(raw, dict):
            continue
        scope = _record_scope(raw)
        lowered = {
            str(key).casefold().replace(" ", "_"): value
            for key, value in raw.items()
        }
        records.append(
            {
                "indicator": (
                    raw.get("indicator")
                    or indicator.get("label")
                    or indicator.get("description")
                ),
                "value": raw.get("value"),
                "unit": _unit(raw, indicator),
                "geographic_level": scope,
                "geography": {
                    key: lowered[key]
                    for key in LOCATION_FIELDS
                    if key in lowered
                },
                "reporting_period": _period(raw),
                "dimensions": _dimensions(raw),
                "dataset": dataset,
                "source": source,
                "retrieved_at": retrieved_at.isoformat(),
                "raw": raw,
            }
        )

    location = location or {}
    requested_level = next(
        (field for field in reversed(LOCATION_FIELDS[1:]) if location.get(field)),
        "state" if location.get("state") else None,
    )
    levels = {record["geographic_level"] for record in records}
    gaps = []
    if requested_level and requested_level != "state" and requested_level not in levels:
        gaps.append(
            "The source returned no records at the requested "
            f"{requested_level.replace('_', ' ')} level; results retain their "
            "reported geographic level and are not village-level estimates."
        )
    if not records:
        gaps.append("MoSPI returned no records for the selected indicator and filters.")

    return {
        "source": source,
        "dataset": dataset,
        "indicator": indicator,
        "requested_geography": location,
        "records": records,
        "data_gaps": gaps,
        "retrieved_at": retrieved_at.isoformat(),
        "cache": {"is_cached": cached, "last_successful_sync": retrieved_at.isoformat()},
    }


def to_json_compatible(value):
    if isinstance(value, (date, datetime)):
        return value.isoformat()
    raise TypeError(f"Value of type {type(value).__name__} is not JSON serializable.")

