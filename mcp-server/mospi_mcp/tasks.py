from .service import fetch_indicator


async def synchronize_indicator(dataset, indicator_code, location, filters=None):
    """Refresh and persist one verified aggregate indicator for offline use."""
    return await fetch_indicator(
        dataset,
        indicator_code,
        location,
        filters=filters,
        refresh=True,
    )

