import asyncio
import json
from datetime import timedelta
from types import SimpleNamespace

from django.core.cache import cache
from django.test import RequestFactory, TransactionTestCase
from django.utils import timezone

from mospi_mcp.models import MospiProductSnapshot
from mospi_mcp.views import product_snapshot


class ProductSnapshotViewTests(TransactionTestCase):
    def setUp(self):
        self.factory = RequestFactory()
        self.payload = {
            "source": "MoSPI e-Sankhyiki MCP Server",
            "product_code": "NSS71H",
            "dataset": "NSS71",
            "product_filters": {"survey_code": 2},
            "source_dataset_description": "Health survey",
            "indicators": [
                {"indicator_code": 13, "description": "Indicator thirteen"},
                {"indicator_code": 14, "description": "Indicator fourteen"},
            ],
            "indicator_count": 2,
            "complete": True,
            "records": [
                {"indicator_code": 13, "value": "1"},
                {"indicator_code": 13, "value": "2"},
                {"indicator_code": 14, "value": "3"},
            ],
        }
        MospiProductSnapshot.objects.create(
            product_code="NSS71H",
            dataset="NSS71",
            payload=self.payload,
            total_records=3,
            indicator_count=2,
            retrieved_at=timezone.now(),
            expires_at=timezone.now() + timedelta(days=1),
        )
        cache.clear()

    def test_returns_paginated_full_product_rows(self):
        request = self.factory.get(
            "/api/mospi/products/nss71h/?page=2&page_size=2"
        )
        request.user = SimpleNamespace(is_authenticated=False)

        response = asyncio.run(product_snapshot(request, "nss71h"))
        body = json.loads(response.content)

        self.assertEqual(response.status_code, 200)
        self.assertEqual(body["pagination"]["total_records"], 3)
        self.assertEqual(body["pagination"]["total_pages"], 2)
        self.assertEqual(body["records"], [{"indicator_code": 14, "value": "3"}])
        self.assertEqual(body["cache"]["status"], "current")

    def test_filters_by_indicator_and_rejects_invalid_page_size(self):
        request = self.factory.get(
            "/api/mospi/products/nss71h/?indicator_code=13&page_size=1"
        )
        request.user = SimpleNamespace(is_authenticated=False)
        response = asyncio.run(product_snapshot(request, "nss71h"))
        body = json.loads(response.content)
        self.assertEqual(body["pagination"]["total_records"], 2)
        self.assertEqual(body["records"], [{"indicator_code": 13, "value": "1"}])

        invalid = self.factory.get(
            "/api/mospi/products/nss71h/?page_size=501"
        )
        invalid.user = SimpleNamespace(is_authenticated=False)
        self.assertEqual(
            asyncio.run(product_snapshot(invalid, "nss71h")).status_code,
            400,
        )
