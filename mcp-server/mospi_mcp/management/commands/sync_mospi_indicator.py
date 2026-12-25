import asyncio

from django.core.management.base import BaseCommand, CommandError

from mospi_mcp.serializers import InvalidLocation, normalize_location
from mospi_mcp.tasks import synchronize_indicator


class Command(BaseCommand):
    help = "Refresh one MoSPI aggregate indicator for a state and persist it locally."

    def add_arguments(self, parser):
        parser.add_argument("--dataset", required=True)
        parser.add_argument("--indicator-code", required=True, type=int)
        parser.add_argument("--state", required=True)
        parser.add_argument("--district")
        parser.add_argument("--mandal")
        parser.add_argument("--village")

    def handle(self, *args, **options):
        try:
            location = normalize_location(
                {
                    key: options.get(key)
                    for key in ("state", "district", "mandal", "village")
                }
            )
            result = asyncio.run(
                synchronize_indicator(
                    options["dataset"].upper(),
                    options["indicator_code"],
                    location,
                )
            )
        except (InvalidLocation, ValueError) as exc:
            raise CommandError(str(exc)) from exc
        self.stdout.write(
            self.style.SUCCESS(
                "MoSPI sync complete: "
                f"{result['dataset']} indicator {result['indicator']['indicator_code']} "
                f"({result['cache']['last_successful_sync']})"
            )
        )

