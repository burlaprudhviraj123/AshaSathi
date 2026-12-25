def public_statistics_context(snapshot):
    """Create an aggregate-only evidence block for an existing ArogyaSathi agent."""
    return {
        "context_type": "public_aggregate_statistics",
        "source": snapshot.get("source"),
        "dataset": snapshot.get("dataset"),
        "indicator": snapshot.get("indicator"),
        "requested_geography": snapshot.get("requested_geography"),
        "records": snapshot.get("records", []),
        "data_gaps": snapshot.get("data_gaps", []),
        "last_successful_sync": snapshot.get("cache", {}).get(
            "last_successful_sync"
        ),
        "use_restriction": (
            "Aggregate public statistics only. Do not infer individual diagnoses, "
            "beneficiary risk, or ASHA-worker performance from these data."
        ),
    }

