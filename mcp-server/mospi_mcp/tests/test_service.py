from unittest.mock import patch

from django.test import TestCase, override_settings
from django.utils import timezone

from mospi_mcp.client import MospiMCPError
from mospi_mcp.models import MospiCachedResponse
from mospi_mcp.service import fetch_indicator


class FakeClient:
    calls = []
    unavailable = False

    async def __aenter__(self):
        if self.unavailable:
            raise MospiMCPError("offline")
        return self

    async def __aexit__(self, exc_type, exc, traceback):
        return None

    def tool_schema(self, name):
        return {
            "properties": {
                "dataset": {},
                "indicator_code": {},
                "state_code": {"type": "integer"},
            },
            "required": ["dataset"],
        }

    async def call_tool(self, name, arguments):
        self.calls.append(name)
        if name == "list_datasets":
            return {"datasets": {"NFHS": {"description": "Family health survey"}}}
        if name == "get_indicators":
            return {
                "data": [
                    {
                        "indicator_code": 4,
                        "label": "Infant and Child Mortality Rates",
                    }
                ]
            }
        if name == "get_metadata":
            return {
                "data": {
                    "state": [{"id": 1, "label": "Andhra Pradesh"}],
                },
                "api_params": [{"name": "state_code"}],
            }
        if name == "get_data":
            return {
                "data": [
                    {
                        "indicator": "Infant and Child Mortality Rates",
                        "state": "Andhra Pradesh",
                        "survey": "nfhs-5",
                        "value": "30.43",
                    }
                ]
            }
        raise AssertionError(name)


class FakeNSS71Client:
    calls = []

    async def __aenter__(self):
        return self

    async def __aexit__(self, exc_type, exc, traceback):
        return None

    def tool_schema(self, name):
        return {
            "properties": {
                "dataset": {"type": "string"},
                "indicator_code": {"type": "integer"},
                "survey_code": {"type": "integer", "enum": [1, 2]},
                "state_code": {"type": "integer"},
                "sector_code": {"type": "integer"},
            },
            "required": ["dataset", "indicator_code"],
        }

    async def call_tool(self, name, arguments):
        self.calls.append((name, arguments))
        if name == "list_datasets":
            return {"datasets": {"NSS71": {"description": "NSS71 test description"}}}
        if name == "get_indicators":
            return {
                "data": [
                    {
                        "indicator_code": 40,
                        "description": "Hospitalisation for childbirth by age of mother",
                    },
                    {"indicator_code": 12, "description": "Education indicator"},
                ]
            }
        if name == "get_metadata":
            return {
                "data": {
                    "state": [
                        {"state_code": 1, "description": "Andhra Pradesh"},
                    ],
                    "sector": [{"sector_code": 1, "description": "Rural"}],
                },
                "api_params": [
                    {
                        "name": "survey_code",
                        "required": True,
                        "schema": {"type": "integer", "enum": [1, 2]},
                    },
                    {"name": "indicator_code", "required": True},
                    {"name": "state_code", "schema": {"type": "integer"}},
                    {"name": "sector_code", "schema": {"type": "integer"}},
                ],
            }
        if name == "get_data":
            return {
                "data": [
                    {
                        "indicator": "Hospitalisation for childbirth",
                        "state": "Andhra Pradesh",
                        "sector": "Rural",
                        "period": "NSS71",
                        "value": "synthetic-test-value",
                    }
                ]
            }
        raise AssertionError(name)


class FetchIndicatorCacheTests(TestCase):
    def setUp(self):
        FakeClient.calls = []
        FakeClient.unavailable = False
        self.location = {"state": "Andhra Pradesh", "village": "Example"}

    def test_reads_fresh_cache_without_opening_mcp_connection(self):
        with patch("mospi_mcp.service.MospiMCPClient", FakeClient):
            first = self.async_to_sync_fetch()
            FakeClient.calls = []
            second = self.async_to_sync_fetch()

        self.assertEqual(len(first["records"]), 1)
        self.assertFalse(first["cache"]["is_cached"])
        self.assertTrue(second["cache"]["is_cached"])
        self.assertEqual(FakeClient.calls, [])

    @override_settings(MOSPI_MCP_CACHE_SECONDS=0)
    def test_returns_stale_persistent_data_when_mospi_is_unavailable(self):
        with patch("mospi_mcp.service.MospiMCPClient", FakeClient):
            first = self.async_to_sync_fetch()
        self.assertTrue(
            MospiCachedResponse.objects.filter(
                dataset="NFHS", indicator_code="4"
            ).exists()
        )

        FakeClient.unavailable = True
        with patch("mospi_mcp.service.MospiMCPClient", FakeClient):
            stale = self.async_to_sync_fetch(refresh=True)

        self.assertEqual(stale["cache"]["status"], "stale")
        self.assertEqual(stale["records"][0]["value"], "30.43")

    @override_settings(MOSPI_MCP_CACHE_SECONDS=0)
    def test_nss71h_product_maps_to_nss71_health_module_and_description_options(self):
        FakeNSS71Client.calls = []
        with patch("mospi_mcp.service.MospiMCPClient", FakeNSS71Client):
            result = self.async_to_sync_fetch_nss71h()

        get_data_call = next(
            arguments
            for name, arguments in FakeNSS71Client.calls
            if name == "get_data"
        )
        self.assertEqual(get_data_call["dataset"], "NSS71")
        self.assertEqual(
            get_data_call["filters"],
            {
                "state_code": 1,
                "survey_code": 2,
                "sector_code": 1,
                "indicator_code": 40,
            },
        )
        self.assertEqual(result["product_code"], "NSS71H")
        self.assertEqual(result["dataset"], "NSS71")
        self.assertEqual(result["indicator"]["description"], "Hospitalisation for childbirth by age of mother")
        self.assertEqual(result["records"][0]["geographic_level"], "state")
        self.assertIn("not village-level", result["data_gaps"][0])

    def test_nss71h_rejects_an_education_indicator(self):
        FakeNSS71Client.calls = []
        with patch("mospi_mcp.service.MospiMCPClient", FakeNSS71Client):
            with self.assertRaisesRegex(ValueError, "outside the NSS71H product"):
                self.async_to_sync_fetch_nss71h(indicator_code=12)

    def async_to_sync_fetch(self, refresh=False):
        import asyncio

        return asyncio.run(
            fetch_indicator("NFHS", 4, self.location, refresh=refresh)
        )

    def async_to_sync_fetch_nss71h(self, indicator_code=40):
        import asyncio

        return asyncio.run(
            fetch_indicator(
                "NSS71H",
                indicator_code,
                {"state": "Andhra Pradesh", "village": "Example"},
                filters={"sector_code": "Rural"},
            )
        )

