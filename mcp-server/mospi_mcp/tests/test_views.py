import asyncio
import json
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

from django.core.cache import cache
from django.test import RequestFactory, SimpleTestCase
from django.test.utils import override_settings

from mospi_mcp.views import (
    _authorize_and_throttle,
    health_overview,
    integration_home,
    village_indicators,
)


class VillageIndicatorViewTests(SimpleTestCase):
    def setUp(self):
        self.factory = RequestFactory()

    def test_integration_home_explains_server_and_authentication(self):
        response = integration_home(self.factory.get("/"))

        self.assertEqual(response.status_code, 200)
        self.assertContains(response, "Django integration server is running")
        self.assertContains(response, "/api/mospi/available-datasets/")

    def test_allows_anonymous_public_data_get(self):
        request = self.factory.get(
            "/api/mospi/village-indicators/",
            {
                "dataset": "NFHS",
                "indicator_code": "4",
                "state": "Andhra Pradesh",
            },
        )
        request.user = SimpleNamespace(is_authenticated=False)
        result = {
            "source": "MoSPI e-Sankhyiki MCP Server",
            "dataset": "NFHS",
            "indicator": {"indicator_code": 4},
            "records": [],
            "data_gaps": [],
            "cache": {"status": "current"},
        }

        with patch("mospi_mcp.views.fetch_indicator", new=AsyncMock(return_value=result)):
            response = asyncio.run(village_indicators(request))

        self.assertEqual(response.status_code, 200)

    @override_settings(MOSPI_MCP_REQUIRE_AUTH=True)
    def test_can_require_authentication_when_deployed(self):
        request = self.factory.get("/api/mospi/village-indicators/")
        request.user = SimpleNamespace(is_authenticated=False)

        response = asyncio.run(village_indicators(request))

        self.assertEqual(response.status_code, 401)
        self.assertEqual(
            json.loads(response.content),
            {"error": "Authentication required."},
        )

    def test_rejects_bad_location_without_calling_mospi(self):
        request = self.factory.get(
            "/api/mospi/village-indicators/",
            {
                "dataset": "NFHS",
                "indicator_code": "4",
                "state": "Andhra Pradesh",
                "pincode": "12",
            },
        )
        request.user = SimpleNamespace(is_authenticated=True, pk=7)

        response = asyncio.run(village_indicators(request))

        self.assertEqual(response.status_code, 400)
        self.assertIn("pincode", json.loads(response.content)["error"])

    def test_product_parameter_resolves_nss71_health_alias(self):
        request = self.factory.get(
            "/api/mospi/health-overview/",
            {"product": "nss71h"},
        )
        request.user = SimpleNamespace(is_authenticated=False)
        indicators = [
            {
                "indicator_code": 40,
                "description": "Hospitalisation for childbirth",
            }
        ]

        with patch(
            "mospi_mcp.views.health_indicator_catalog",
            new=AsyncMock(return_value=indicators),
        ):
            response = asyncio.run(health_overview(request))

        payload = json.loads(response.content)
        self.assertEqual(payload["dataset"], "NSS71")
        self.assertEqual(payload["product_code"], "NSS71H")
        self.assertEqual(payload["product_filters"], {"survey_code": 2})
        self.assertEqual(payload["available_indicators"], indicators)

    @override_settings(MOSPI_MCP_REQUIRE_AUTH=False, MOSPI_MCP_RATE_LIMIT_PER_MINUTE=1)
    def test_anonymous_requests_are_rate_limited_by_remote_address(self):
        cache.clear()
        request = self.factory.get("/")
        request.META["REMOTE_ADDR"] = "192.0.2.1"

        first = asyncio.run(_authorize_and_throttle(request, "test"))
        second = asyncio.run(_authorize_and_throttle(request, "test"))

        self.assertIsNone(first)
        self.assertEqual(second.status_code, 429)
