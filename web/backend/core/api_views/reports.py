"""Reports API helpers and Sub-Centre -> PHC review endpoints."""

import csv
import io
import uuid
from datetime import date

from django.db.models import Q
from django.http import HttpResponse, JsonResponse
from django.shortcuts import get_object_or_404
from django.utils import timezone
from django.views.decorators.http import require_http_methods

from ..models import FacilityAshaAssignment, FacilityNotification, FacilityReport
from .analytics import _insights_payload
from .common import (
    _body,
    _error,
    _facility_code,
    _user_facility,
    _visible_facilities,
    api_login_required,
)
from .portal import _aggregate_village_disease_rows, _scoped_facilities


def _report_json_full(report):
    return {
        "id": str(report.id),
        "title": report.title,
        "report_type": report.report_type,
        "period_start": report.period_start.isoformat(),
        "period_end": report.period_end.isoformat(),
        "status": report.status,
        "facility_id": str(report.facility.id),
        "facility_name": report.facility.name,
        "facility_code": _facility_code(report.facility),
        "facility_type": report.facility.facility_type,
        "target_phc_name": report.target_phc.name if report.target_phc else "",
        "phc_feedback": report.phc_feedback,
        "reviewed_at": report.reviewed_at.isoformat() if report.reviewed_at else None,
        "created_at": report.created_at.isoformat(),
        "payload": report.payload,
    }


def _report_text(report):
    snapshot = report.payload
    summary = snapshot.get("summary", {})
    lines = [
        report.title,
        "=" * len(report.title),
        f"Report Type: {report.report_type}",
        f"Facility: {report.facility.name} ({_facility_code(report.facility)})",
        f"Parent PHC: {report.target_phc.name if report.target_phc else 'N/A'}",
        f"Status: {report.status}",
        f"Reporting period: {report.period_start.isoformat()} to {report.period_end.isoformat()}",
        f"Generated: {report.created_at.strftime('%Y-%m-%d %H:%M %Z')}",
        "",
        "Summary",
        f"ASHA workers: {summary.get('asha_workers', 0)}",
        f"Villages: {summary.get('villages', 0)}",
        f"Families: {summary.get('families', 0)}",
        f"Family members: {summary.get('members', 0)}",
        f"Pregnancies recorded: {summary.get('pregnancies', 0)}",
        f"Immunization records: {summary.get('immunization_records', 0)}",
        f"NCD records: {summary.get('ncd_records', 0)}",
        "",
        "ASHA worker details",
    ]
    for row in snapshot.get("by_asha", []):
        lines.append(
            f"- {row['name']}: {row['families']} families, {row['members']} members, "
            f"{row['pregnancies']} pregnancies, {row['immunization_records']} immunization records"
        )
    lines.extend(["", "Village details"])
    for row in snapshot.get("by_village", []):
        lines.append(
            f"- {row['name']}: {row['families']} families, {row['members']} members, "
            f"{row['pregnancies']} pregnancies"
        )
    disease_rows = snapshot.get("village_disease_snapshot", [])
    if disease_rows:
        lines.extend(["", "Village Disease Burden Snapshot"])
        for d in disease_rows:
            lines.append(
                f"- {d['village']}: HTN={d['htn_cases']}, DM={d['dm_cases']}, "
                f"Anaemia={d['anaemia_cases']} (Severe={d['severe_anaemia_cases']}), "
                f"SAM={d['sam_cases']}, Diarrhoea={d['acute_diarrhoea']}, Risk={d['risk_level']}"
            )
    if snapshot.get("notes"):
        lines.extend(["", "Sub-Centre Notes", str(snapshot["notes"])])
    if report.phc_feedback:
        lines.extend(["", "PHC Review Feedback", str(report.phc_feedback)])
    return "\n".join(lines) + "\n"


@api_login_required
@require_http_methods(["GET"])
def download_report(request, report_id):
    report = get_object_or_404(
        FacilityReport.objects.select_related("facility", "target_phc"),
        Q(id=report_id)
        & (Q(facility__in=_visible_facilities(request)) | Q(target_phc=_user_facility(request))),
    )
    if request.GET.get("format", "").lower() == "csv":
        buf = io.StringIO()
        writer = csv.writer(buf)
        writer.writerow(["Section", "Name", "Families", "Members", "Pregnancies", "NCD", "Immunization", "Risk Level"])
        for row in report.payload.get("by_asha", []):
            writer.writerow(
                [
                    "ASHA",
                    row.get("name", ""),
                    row.get("families", 0),
                    row.get("members", 0),
                    row.get("pregnancies", 0),
                    row.get("ncd_records", 0),
                    row.get("immunization_records", 0),
                    "",
                ]
            )
        for row in report.payload.get("village_disease_snapshot", []):
            writer.writerow(
                [
                    "Village Disease",
                    row.get("village", ""),
                    row.get("households", 0),
                    row.get("population", 0),
                    row.get("pregnancies", 0),
                    row.get("total_ncd", 0),
                    row.get("immunized_children", 0),
                    row.get("risk_level", ""),
                ]
            )
        response = HttpResponse(buf.getvalue(), content_type="text/csv; charset=utf-8")
        response["Content-Disposition"] = f'attachment; filename="health-report-{report.id}.csv"'
        return response

    response = HttpResponse(_report_text(report), content_type="text/plain; charset=utf-8")
    response["Content-Disposition"] = f'attachment; filename="health-report-{report.id}.txt"'
    return response


@api_login_required
@require_http_methods(["GET", "POST"])
def report_collection(request):
    facility = _user_facility(request)
    if facility is None:
        return _error("Create a facility profile before managing reports", 409)

    if request.method == "GET":
        reports = (
            FacilityReport.objects.filter(
                Q(facility__in=_visible_facilities(request)) | Q(target_phc=facility)
            )
            .distinct()
            .select_related("facility", "target_phc")
        )
        return JsonResponse({"results": [_report_json_full(report) for report in reports]})

    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    title = str(data.get("title", "")).strip()
    try:
        period_start = date.fromisoformat(str(data.get("period_start", "")))
        period_end = date.fromisoformat(str(data.get("period_end", "")))
    except ValueError:
        return _error("Choose valid reporting dates")
    if not title:
        return _error("Report title is required")
    if period_start > period_end:
        return _error("Period start date cannot be after end date")

    report_type = str(data.get("report_type", "SC_MONTHLY")).upper()
    if report_type not in {choice[0] for choice in FacilityReport.REPORT_TYPES}:
        report_type = "SC_MONTHLY"

    snapshot = _insights_payload(request, period_start, period_end)
    scoped = _scoped_facilities(facility)
    asha_ids = list(
        FacilityAshaAssignment.objects.filter(facility__in=scoped).values_list("asha_id", flat=True)
    )
    disease_rows, disease_totals = _aggregate_village_disease_rows(asha_ids, scoped)

    payload = {
        **snapshot,
        "disease_totals": disease_totals,
        "village_disease_snapshot": disease_rows,
        "notes": str(data.get("notes", "")).strip(),
        "submitted_details": data.get("payload", {}),
    }
    target_phc = facility.parent_phc if facility.facility_type == "SUBCENTRE" else facility
    report = FacilityReport.objects.create(
        facility=facility,
        target_phc=target_phc,
        created_by=request.user,
        title=title,
        report_type=report_type,
        period_start=period_start,
        period_end=period_end,
        status="SUBMITTED",
        payload=payload,
    )

    # Notify parent PHC when a Sub-Centre submits a report
    if facility.facility_type == "SUBCENTRE" and facility.parent_phc_id:
        FacilityNotification.objects.get_or_create(
            facility=facility.parent_phc,
            source_escalation_id=uuid.uuid5(report.id, "sc-report-submitted"),
            defaults={
                "title": f"Sub-Centre Report: {facility.name}",
                "message": (
                    f"{facility.name} submitted '{report.title}' "
                    f"({period_start.isoformat()} to {period_end.isoformat()}) for PHC review."
                ),
            },
        )
    return JsonResponse({"report": _report_json_full(report)}, status=201)


@api_login_required
@require_http_methods(["POST"])
def review_report(request, report_id):
    """PHC Medical Officer approves or requests action on a submitted Sub-Centre report."""
    facility = _user_facility(request)
    if facility is None or facility.facility_type != "PHC":
        return _error("Only PHC facilities can review Sub-Centre reports", 403)
    report = get_object_or_404(
        FacilityReport.objects.select_related("facility"),
        Q(id=report_id) & (Q(target_phc=facility) | Q(facility__parent_phc=facility) | Q(facility=facility)),
    )
    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    new_status = str(data.get("status", "APPROVED")).upper()
    if new_status not in {"APPROVED", "REVIEWED", "ACTION_REQUIRED"}:
        return _error("Status must be APPROVED, REVIEWED, or ACTION_REQUIRED")
    report.status = new_status
    report.phc_feedback = str(data.get("phc_feedback", "")).strip()
    report.reviewed_by = request.user
    report.reviewed_at = timezone.now()
    report.save()

    # Notify the Sub-Centre
    if report.facility_id != facility.id:
        FacilityNotification.objects.get_or_create(
            facility=report.facility,
            source_escalation_id=uuid.uuid5(report.id, f"phc-review-{new_status}"),
            defaults={
                "title": f"Report {new_status.replace('_', ' ').title()}: {report.title}",
                "message": (
                    f"{facility.name} marked your report as {new_status.replace('_', ' ')}. "
                    f"{report.phc_feedback or ''}"
                ).strip(),
            },
        )
    return JsonResponse({"report": _report_json_full(report)})
