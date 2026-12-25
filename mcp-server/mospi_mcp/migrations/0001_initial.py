from django.db import migrations, models


class Migration(migrations.Migration):
    initial = True
    dependencies = []
    operations = [
        migrations.CreateModel(
            name="MospiCachedResponse",
            fields=[
                (
                    "cache_key",
                    models.CharField(max_length=64, primary_key=True, serialize=False),
                ),
                ("dataset", models.CharField(max_length=32)),
                ("indicator_code", models.CharField(blank=True, max_length=64)),
                ("filters", models.JSONField(default=dict)),
                ("payload", models.JSONField()),
                ("retrieved_at", models.DateTimeField()),
                ("expires_at", models.DateTimeField(db_index=True)),
            ],
            options={
                "indexes": [
                    models.Index(
                        fields=["dataset", "indicator_code"],
                        name="mospi_mcp_m_dataset_f8e9d5_idx",
                    )
                ]
            },
        ),
    ]

