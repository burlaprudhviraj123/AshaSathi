from django.db import models


class MospiCachedResponse(models.Model):
    cache_key = models.CharField(max_length=64, primary_key=True)
    dataset = models.CharField(max_length=32)
    indicator_code = models.CharField(max_length=64, blank=True)
    filters = models.JSONField(default=dict)
    payload = models.JSONField()
    retrieved_at = models.DateTimeField()
    expires_at = models.DateTimeField(db_index=True)

    class Meta:
        indexes = [
            models.Index(
                fields=("dataset", "indicator_code"),
                name="mospi_mcp_m_dataset_f8e9d5_idx",
            )
        ]

    def __str__(self):
        return f"{self.dataset}:{self.indicator_code or 'catalogue'}"


class MospiProductSnapshot(models.Model):
    product_code = models.CharField(max_length=32, primary_key=True)
    dataset = models.CharField(max_length=32)
    payload = models.JSONField()
    total_records = models.PositiveIntegerField()
    indicator_count = models.PositiveIntegerField()
    retrieved_at = models.DateTimeField()
    expires_at = models.DateTimeField(db_index=True)

    def __str__(self):
        return f"{self.product_code}:{self.total_records}"

