import asyncio
from unittest.mock import patch

from django.test import SimpleTestCase

from mospi_mcp.service import MospiSyncError, fetch_full_product


class PaginatedProductClient:
    def __init__(self):
        self.calls = []

    async def __aenter__(self):
        return self

    async def __aexit__(self, exc_type, exc, traceback):
        return None

    async def call_tool(self, name, arguments):
        self.calls.append((name, arguments))
        if name == "list_datasets":
            return {"datasets": {"NSS71": {"description": "Health survey"}}}
        if name == "get_indicators":
            return {
                "data": [
                    {"indicator_code": 13, "description": "Indicator thirteen"},
                    {"indicator_code": 14, "description": "Indicator fourteen"},
                    {"indicator_code": 2, "description": "Education"},
                ]
            }
        if name == "get_data":
            filters = arguments["filters"]
            code = filters["indicator_code"]
            page = filters["page"]
            if code == 13:
                pages = [
                    [
                        {
                            "indicator": "Indicator thirteen",
                            "state": "Andhra Pradesh",
                            "survey_period": "January-June 2014",
                            "sector": "Rural",
                            "value": "1",
                        },
                        {
                            "indicator": "Indicator thirteen",
                            "state": "Telangana",
                            "survey_period": "January-June 2014",
                            "sector": "Rural",
                            "value": "2",
                        },
                    ],
                    [
                        {
                            "indicator": "Indicator thirteen",
                            "state": "Kerala",
                            "survey_period": "January-June 2014",
                            "sector": "Urban",
                            "value": "3",
                        }
                    ],
                ]
                total_records = 3
            else:
                pages = [
                    [
                        {
                            "indicator": "Indicator fourteen",
                            "state": "All-India",
                            "value": "4",
                        }
                    ]
                ]
                total_records = 1
            return {
                "statusCode": True,
                "meta_data": {
                    "page": page,
                    "totalRecords": total_records,
                    "totalPages": len(pages),
                    "recordPerPage": filters["limit"],
                },
                "data": pages[page - 1],
            }
        raise AssertionError(name)


class IncompleteProductClient(PaginatedProductClient):
    async def call_tool(self, name, arguments):
        result = await super().call_tool(name, arguments)
        if (
            name == "get_data"
            and arguments["filters"]["indicator_code"] == 13
            and arguments["filters"]["page"] == 2
        ):
            result["data"] = []
        return result


class FullProductSyncTests(SimpleTestCase):
    def test_fetches_all_pages_and_preserves_source_dimensions(self):
        client = PaginatedProductClient()
        with patch("mospi_mcp.service.MospiMCPClient", return_value=client):
            payload = asyncio.run(
                fetch_full_product(
                    "NSS71H", page_size=2, request_delay=0
                )
            )

        self.assertTrue(payload["complete"])
        self.assertEqual(payload["indicator_count"], 2)
        self.assertEqual(payload["page_count"], 3)
        self.assertEqual(payload["total_records"], 4)
        self.assertEqual(
            [record["indicator_code"] for record in payload["records"]],
            [13, 13, 13, 14],
        )
        self.assertEqual(payload["records"][0]["geographic_level"], "state")
        self.assertEqual(
            payload["records"][0]["reporting_period"], "January-June 2014"
        )
        self.assertEqual(payload["records"][0]["dimensions"]["sector"], "Rural")
        data_calls = [call for call in client.calls if call[0] == "get_data"]
        self.assertEqual(len(data_calls), 3)
        self.assertTrue(
            all(call[1]["filters"]["survey_code"] == 2 for call in data_calls)
        )

    def test_rejects_an_incomplete_indicator_instead_of_returning_partial_data(self):
        with patch(
            "mospi_mcp.service.MospiMCPClient",
            return_value=IncompleteProductClient(),
        ):
            with self.assertRaisesRegex(MospiSyncError, "was incomplete"):
                asyncio.run(
                    fetch_full_product(
                        "NSS71H", page_size=2, request_delay=0
                    )
                )
