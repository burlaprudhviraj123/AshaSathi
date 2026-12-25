import unittest
from datetime import datetime, timezone

from mospi_mcp.serializers import (
    InvalidLocation,
    normalize_location,
    normalize_records,
)


class LocationValidationTests(unittest.TestCase):
    def test_requires_state_and_validates_pincode(self):
        with self.assertRaises(InvalidLocation):
            normalize_location({"village": "Example"})
        with self.assertRaises(InvalidLocation):
            normalize_location({"state": "Andhra Pradesh", "pincode": "123"})

    def test_keeps_requested_finer_geography(self):
        self.assertEqual(
            normalize_location(
                {
                    "state": "Andhra Pradesh",
                    "district": "Srikakulam",
                    "mandal": "Tekkali",
                    "village": "Example Village",
                }
            ),
            {
                "state": "Andhra Pradesh",
                "district": "Srikakulam",
                "mandal": "Tekkali",
                "village": "Example Village",
            },
        )


class RecordNormalizationTests(unittest.TestCase):
    def test_state_record_is_not_labeled_as_village_data(self):
        now = datetime(2026, 12, 24, tzinfo=timezone.utc)
        result = normalize_records(
            {
                "data": [
                    {
                        "indicator": "Infant and Child Mortality Rates (per 1,000 live births)",
                        "state": "Andhra Pradesh",
                        "sector": "Rural",
                        "survey": "nfhs-5",
                        "value": "30.43",
                    }
                ]
            },
            dataset="NFHS",
            indicator={
                "indicator_code": 4,
                "label": "Infant and Child Mortality Rates (per 1,000 live births)",
            },
            location={
                "state": "Andhra Pradesh",
                "district": "Srikakulam",
                "village": "Example Village",
            },
            retrieved_at=now,
            source="MoSPI e-Sankhyiki MCP Server",
        )
        record = result["records"][0]
        self.assertEqual(record["geographic_level"], "state")
        self.assertEqual(record["reporting_period"], "nfhs-5")
        self.assertEqual(record["unit"], "per 1,000 live births")
        self.assertEqual(len(result["data_gaps"]), 1)

    def test_description_survey_period_and_dimensions_are_preserved(self):
        now = datetime(2026, 12, 24, tzinfo=timezone.utc)
        result = normalize_records(
            {
                "data": [
                    {
                        "indicator": "Hospitalisation for childbirth by age of mother",
                        "state": "Andhra Pradesh",
                        "sector": "Rural",
                        "survey_period": "January-June 2014",
                        "hospitalized_cases_by_mother_age": "20-24",
                        "value": "587",
                        "unit": "Number",
                    }
                ]
            },
            dataset="NSS71",
            indicator={
                "indicator_code": 40,
                "description": "Hospitalisation for childbirth by age of mother",
            },
            location={"state": "Andhra Pradesh"},
            retrieved_at=now,
            source="MoSPI e-Sankhyiki MCP Server",
        )

        record = result["records"][0]
        self.assertEqual(record["indicator"], "Hospitalisation for childbirth by age of mother")
        self.assertEqual(record["reporting_period"], "January-June 2014")
        self.assertEqual(record["dimensions"], {
            "sector": "Rural",
            "hospitalized_cases_by_mother_age": "20-24",
        })


if __name__ == "__main__":
    unittest.main()

