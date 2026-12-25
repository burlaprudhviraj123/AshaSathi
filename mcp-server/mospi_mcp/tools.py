MCP_TOOL_ORDER = (
    "list_datasets",
    "get_indicators",
    "get_metadata",
    "get_data",
)

SOURCE_NAME = "MoSPI e-Sankhyiki MCP Server"

HEALTH_DATASETS = {
    "NFHS": "National Family Health Survey",
    "NSS71": "Social Consumption: Health in India",
    "NSS76": "Drinking water, sanitation, hygiene, housing, disability",
    "NSS78": "Multiple Indicator Survey: drinking water and sanitation",
    "NSS79": "AYUSH and health expenditure",
    "GENDER": "Gender statistics, including health indicators",
    "BMW": "Biomedical waste statistics",
}

PRODUCT_ALIASES = {
    "NSS71H": {
        "dataset": "NSS71",
        "filters": {"survey_code": 2},
        "indicator_min": 13,
        "indicator_max": 46,
        "description": "NSS 71st Round Social Consumption: Health module",
    }
}

UNSUPPORTED_LOCALITIES = ("district", "mandal", "block", "gram_panchayat", "village", "pincode")

