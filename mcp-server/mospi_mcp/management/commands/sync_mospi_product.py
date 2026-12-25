import asyncio

from django.core.management.base import BaseCommand, CommandError

from mospi_mcp.client import MospiMCPError
from mospi_mcp.service import (
    MospiRequestError,
    MospiSyncError,
    fetch_full_product,
    save_product_snapshot,
)


class Command(BaseCommand):
    help = "Fetch and store every page of a supported MoSPI product."

    def add_arguments(self, parser):
        parser.add_argument("--product", default="NSS71H", choices=("NSS71H",))
        parser.add_argument("--page-size", type=int, default=100)
        parser.add_argument("--request-delay", type=float, default=0.2)

    def handle(self, *args, **options):
        def report_page(indicator_code, page, total_pages):
            if page == total_pages:
                self.stdout.write(
                    f"Fetched indicator {indicator_code}: "
                    f"{total_pages} page(s)."
                )

        try:
            payload = asyncio.run(
                fetch_full_product(
                    options["product"],
                    page_size=options["page_size"],
                    request_delay=options["request_delay"],
                    progress=report_page,
                )
            )
        except (MospiMCPError, MospiRequestError, MospiSyncError) as exc:
            raise CommandError(str(exc)) from exc

        snapshot = save_product_snapshot(payload)
        self.stdout.write(
            self.style.SUCCESS(
                f"Stored complete {snapshot.product_code} snapshot: "
                f"{snapshot.indicator_count} indicators, "
                f"{snapshot.total_records} records."
            )
        )
