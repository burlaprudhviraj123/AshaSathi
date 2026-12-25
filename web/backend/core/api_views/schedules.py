"""Hierarchy-synchronized Schedules API endpoints."""

import uuid
from datetime import date, datetime

from django.db.models import Q
from django.http import JsonResponse
from django.shortcuts import get_object_or_404
from django.utils import timezone
from django.views.decorators.http import require_http_methods

from ..models import FacilityNotification, FacilityProfile, FacilitySchedule, MedicalCamp
from .common import (
    _body,
    _error,
    _facility_code,
    _user_facility,
    api_login_required,
)
from .portal import _hierarchy_facilities


def _notify_hierarchy(event, sender_facility, hierarchy_qs, action="scheduled"):
    """Create lightweight notifications for connected hierarchy facilities on synced events."""
    if event.sync_scope == "FACILITY_ONLY":
        return
    recipients = hierarchy_qs.exclude(pk=sender_facility.pk)
    if event.sync_scope == "PHC_AND_TARGET" and event.target_facility_id:
        recipients = recipients.filter(
            Q(pk=sender_facility.parent_phc_id) | Q(pk=event.target_facility_id)
        )
    for recipient in recipients:
        source_id = uuid.uuid5(event.sync_group_id, f"{recipient.pk}:{action}")
        FacilityNotification.objects.get_or_create(
            facility=recipient,
            source_escalation_id=source_id,
            defaults={
                "title": f"Calendar Synced: {event.title}",
                "message": (
                    f"{sender_facility.name} ({sender_facility.facility_type}) {action} "
                    f"'{event.title}' for {event.scheduled_date.isoformat()}"
                    f"{f' at {event.village_name}' if event.village_name else ''}."
                ),
            },
        )


def _visible_schedule_queryset(facility, hierarchy_qs):
    """Return all schedules visible to `facility` across the connected hierarchy."""
    if facility.facility_type == "PHC":
        return FacilitySchedule.objects.filter(
            Q(facility__in=hierarchy_qs)
            & (
                Q(facility=facility)
                | Q(sync_scope__in=["NETWORK", "PHC_AND_TARGET"])
                | Q(target_facility=facility)
            )
        ).select_related("facility", "target_facility", "medical_camp")

    return FacilitySchedule.objects.filter(
        Q(facility=facility)
        | (Q(facility__in=hierarchy_qs) & Q(sync_scope="NETWORK"))
        | (Q(facility__in=hierarchy_qs) & Q(sync_scope="PHC_AND_TARGET") & Q(target_facility=facility))
    ).select_related("facility", "target_facility", "medical_camp")


@api_login_required
@require_http_methods(["GET", "POST"])
def schedule_collection(request):
    facility = _user_facility(request)
    if facility is None:
        return _error("Create a facility profile before managing schedules", 409)
    hierarchy = _hierarchy_facilities(facility)

    if request.method == "GET":
        schedules = _visible_schedule_queryset(facility, hierarchy)
        date_filter = request.GET.get("date")
        if date_filter:
            try:
                schedules = schedules.filter(scheduled_date=date.fromisoformat(date_filter))
            except ValueError:
                return _error("Choose a valid date")
        worker_role = request.GET.get("worker_role", "").strip().upper()
        if worker_role and worker_role != "ALL":
            schedules = schedules.filter(worker_role=worker_role)
        source_level = request.GET.get("source_level", "").strip().upper()
        if source_level and source_level != "ALL":
            schedules = schedules.filter(source_level=source_level)
        status_filter = request.GET.get("status", "").strip().upper()
        if status_filter and status_filter != "ALL":
            schedules = schedules.filter(status=status_filter)

        results = [_schedule_json(event, facility) for event in schedules]

        # Also surface any MedicalCamp records missing a linked FacilitySchedule
        existing_camp_ids = {s.medical_camp_id for s in schedules if s.medical_camp_id}
        camp_qs = MedicalCamp.objects.filter(
            Q(phc__in=hierarchy) | Q(subcentre__in=hierarchy)
        ).select_related("phc", "subcentre")
        for camp in camp_qs:
            if camp.id in existing_camp_ids:
                continue
            if date_filter and camp.camp_date.isoformat() != date_filter:
                continue
            if worker_role and worker_role not in {"ALL", "CAMP"}:
                continue
            if source_level and source_level not in {"ALL", "CAMP", "PHC"}:
                continue
            camp_fac = camp.subcentre or camp.phc
            results.append(
                {
                    "id": f"camp-{camp.id}",
                    "sync_group_id": str(camp.id),
                    "title": camp.title,
                    "schedule_type": "MEDICAL_CAMP",
                    "worker_role": "CAMP",
                    "sync_scope": "NETWORK",
                    "source_level": "CAMP",
                    "status": "COMPLETED" if camp.status == "COMPLETED" else "SCHEDULED",
                    "assigned_worker_id": "",
                    "assigned_worker_name": "",
                    "village_name": camp.village_name,
                    "date": camp.camp_date.isoformat(),
                    "start_time": camp.start_time.strftime("%H:%M") if camp.start_time else "",
                    "end_time": camp.end_time.strftime("%H:%M") if camp.end_time else "",
                    "location": camp.village_name,
                    "notes": camp.outcomes_summary or f"Medical camp ({camp.status})",
                    "facility_id": str(camp_fac.id),
                    "facility_name": camp_fac.name,
                    "facility_code": _facility_code(camp_fac),
                    "target_facility_id": str(camp.subcentre.id) if camp.subcentre else "",
                    "target_facility_name": camp.subcentre.name if camp.subcentre else "",
                    "is_synced_from_other_level": camp_fac.id != facility.id,
                    "can_manage": facility.facility_type == "PHC",
                    "last_synced_at": camp.updated_at.isoformat(),
                    "is_virtual_camp": True,
                }
            )

        results.sort(key=lambda x: (x["date"], x["start_time"] or "99:99", x["title"]))

        return JsonResponse(
            {
                "results": results,
                "sync_summary": {
                    "portal_level": facility.facility_type,
                    "last_synced_at": timezone.now().isoformat(),
                    "total_events": len(results),
                    "network_synced_count": sum(1 for r in results if r["sync_scope"] == "NETWORK"),
                    "phc_events_count": sum(1 for r in results if r["source_level"] == "PHC"),
                    "subcentre_events_count": sum(
                        1 for r in results if r["source_level"] == "SUBCENTRE"
                    ),
                    "camp_events_count": sum(1 for r in results if r["schedule_type"] == "MEDICAL_CAMP"),
                    "connected_facilities": [
                        {
                            "id": str(f.id),
                            "name": f.name,
                            "code": _facility_code(f),
                            "facility_type": f.facility_type,
                        }
                        for f in hierarchy
                    ],
                },
            }
        )

    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    fields, error = _schedule_fields(data, facility, hierarchy)
    if error:
        return _error(error)
    event = FacilitySchedule.objects.create(facility=facility, created_by=request.user, **fields)
    _notify_hierarchy(event, facility, hierarchy, action="scheduled")
    return JsonResponse({"schedule": _schedule_json(event, facility)}, status=201)


def _schedule_json(schedule, viewer_facility=None):
    can_manage = False
    is_synced_other = False
    if viewer_facility is not None:
        is_synced_other = schedule.facility_id != viewer_facility.id
        can_manage = (
            schedule.facility_id == viewer_facility.id
            or (
                viewer_facility.facility_type == "PHC"
                and schedule.facility.parent_phc_id == viewer_facility.id
            )
        )
    return {
        "id": str(schedule.id),
        "sync_group_id": str(schedule.sync_group_id),
        "title": schedule.title,
        "schedule_type": schedule.schedule_type,
        "worker_role": schedule.worker_role,
        "sync_scope": schedule.sync_scope,
        "source_level": schedule.source_level,
        "status": schedule.status,
        "assigned_worker_id": schedule.assigned_worker_id,
        "assigned_worker_name": schedule.assigned_worker_name,
        "village_name": schedule.village_name,
        "date": schedule.scheduled_date.isoformat(),
        "start_time": schedule.start_time.strftime("%H:%M") if schedule.start_time else "",
        "end_time": schedule.end_time.strftime("%H:%M") if schedule.end_time else "",
        "location": schedule.location,
        "notes": schedule.notes,
        "facility_id": str(schedule.facility.id),
        "facility_name": schedule.facility.name,
        "facility_code": _facility_code(schedule.facility),
        "target_facility_id": str(schedule.target_facility.id) if schedule.target_facility_id else "",
        "target_facility_name": schedule.target_facility.name if schedule.target_facility else "",
        "is_synced_from_other_level": is_synced_other,
        "can_manage": can_manage,
        "last_synced_at": schedule.last_synced_at.isoformat() if schedule.last_synced_at else "",
        "is_virtual_camp": False,
    }


def _schedule_fields(data, facility, hierarchy):
    title = str(data.get("title", "")).strip()
    if not title:
        return None, "A schedule title is required"
    try:
        scheduled_date = date.fromisoformat(str(data.get("date", "")))
    except ValueError:
        return None, "Choose a valid schedule date"
    schedule_type = str(data.get("schedule_type", "OTHER")).upper()
    allowed_types = {choice[0] for choice in FacilitySchedule.SCHEDULE_TYPES}
    if schedule_type not in allowed_types:
        return None, "Choose a valid schedule type"
    parsed_times = []
    for key in ("start_time", "end_time"):
        value = str(data.get(key, "")).strip()
        if not value:
            parsed_times.append(None)
            continue
        try:
            parsed_times.append(datetime.strptime(value, "%H:%M").time())
        except ValueError:
            return None, "Enter schedule times in HH:MM format"
    if parsed_times[0] and parsed_times[1] and parsed_times[1] < parsed_times[0]:
        return None, "End time must be after start time"
    worker_role = str(data.get("worker_role", "ALL")).upper()
    if worker_role not in {choice[0] for choice in FacilitySchedule.WORKER_ROLES}:
        worker_role = "ALL"
    sync_scope = str(data.get("sync_scope", "NETWORK")).upper()
    if sync_scope not in {choice[0] for choice in FacilitySchedule.SYNC_SCOPES}:
        sync_scope = "NETWORK"
    status = str(data.get("status", "SCHEDULED")).upper()
    if status not in {choice[0] for choice in FacilitySchedule.STATUS_CHOICES}:
        status = "SCHEDULED"

    target_facility = None
    target_id = str(data.get("target_facility_id", "")).strip()
    if target_id:
        target_facility = FacilityProfile.objects.filter(pk=target_id, pk__in=hierarchy.values_list("pk", flat=True)).first()

    source_level = "CAMP" if schedule_type == "MEDICAL_CAMP" else facility.facility_type
    return {
        "title": title,
        "scheduled_date": scheduled_date,
        "schedule_type": schedule_type,
        "worker_role": worker_role,
        "sync_scope": sync_scope,
        "source_level": source_level,
        "status": status,
        "target_facility": target_facility,
        "assigned_worker_id": str(data.get("assigned_worker_id", "")).strip(),
        "assigned_worker_name": str(data.get("assigned_worker_name", "")).strip(),
        "village_name": str(data.get("village_name", "")).strip(),
        "start_time": parsed_times[0],
        "end_time": parsed_times[1],
        "location": str(data.get("location", "")).strip(),
        "notes": str(data.get("notes", "")).strip(),
    }, None


@api_login_required
@require_http_methods(["PUT", "DELETE"])
def schedule_detail(request, schedule_id):
    facility = _user_facility(request)
    if facility is None:
        return _error("Create a facility profile first", 409)
    hierarchy = _hierarchy_facilities(facility)

    if facility.facility_type == "PHC":
        event = get_object_or_404(
            FacilitySchedule,
            Q(id=schedule_id) & (Q(facility=facility) | Q(facility__parent_phc=facility)),
        )
    else:
        event = get_object_or_404(FacilitySchedule, id=schedule_id, facility=facility)

    if request.method == "DELETE":
        event.delete()
        return JsonResponse({"deleted": True})

    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    fields, error = _schedule_fields(data, facility, hierarchy)
    if error:
        return _error(error)
    for field, value in fields.items():
        setattr(event, field, value)
    event.save()
    _notify_hierarchy(event, facility, hierarchy, action="updated")
    return JsonResponse({"schedule": _schedule_json(event, facility)})
