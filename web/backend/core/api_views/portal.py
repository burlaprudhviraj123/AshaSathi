"""Production portal analytics: ASHA Profiler, Village Disease Report & PHC/SC Analysis Board."""

import csv
import io
from collections import defaultdict
from datetime import date, timedelta

from django.db import models
from django.db.models import Count, F, Q
from django.http import HttpResponse, JsonResponse
from django.utils import timezone
from django.views.decorators.http import require_http_methods

from ..models import (
    AnmWorker,
    Asha,
    DangerEscalation,
    DoctorProfile,
    FacilityAshaAssignment,
    FacilityProfile,
    FacilityReport,
    FacilitySchedule,
    FacilityVillage,
    Household,
    MedicalCamp,
    MedicalInventory,
    Member,
    WorkerAvailability,
)
from .common import _error, _facility_code, _facility_json, _user_facility, api_login_required


def _hierarchy_facilities(facility):
    """Return the full connected hierarchy (parent PHC + all child/sibling Sub-Centres)."""
    if facility is None:
        return FacilityProfile.objects.none()
    if facility.facility_type == "PHC":
        return FacilityProfile.objects.filter(
            Q(pk=facility.pk) | Q(parent_phc=facility),
            is_active=True,
        ).order_by("facility_type", "name")
    if facility.parent_phc_id:
        return FacilityProfile.objects.filter(
            Q(pk=facility.parent_phc_id) | Q(parent_phc_id=facility.parent_phc_id),
            is_active=True,
        ).order_by("facility_type", "name")
    return FacilityProfile.objects.filter(pk=facility.pk, is_active=True)


def _safe_float(val):
    if val is None or val == "":
        return None
    try:
        return float(str(val).strip())
    except (ValueError, TypeError):
        return None


def _is_high_bp(bp_str):
    if not bp_str or "/" not in str(bp_str):
        return False
    parts = str(bp_str).strip().split("/")
    try:
        sys_bp = float(parts[0].strip())
        dia_bp = float(parts[1].strip())
        return sys_bp >= 140 or dia_bp >= 90
    except (ValueError, TypeError):
        return False


def _classify_escalation(danger_signs, query_text=""):
    text = f"{danger_signs or ''} {query_text or ''}".lower()
    if any(k in text for k in ("loose motion", "diarrhoea", "diarrhea", "sunken eyes", "dehydrat")):
        return "ACUTE_DIARRHOEA"
    if any(k in text for k in ("muac", "oedema", "edema", "malnutri", "wasting")):
        return "MALNUTRITION_SAM"
    if any(k in text for k in ("pallor", "hb ", "anaemi", "anemi", "bleeding", "breathless")):
        return "MATERNAL_ANAEMIA"
    if any(k in text for k in ("baby", "newborn", "infant", "feeding", "sleepy", "weak cry")):
        return "NEONATAL_DANGER"
    if any(k in text for k in ("bp ", "hypertens", "headache", "chest pain", "stroke", "sugar")):
        return "NCD_CRISIS"
    return "OTHER_EMERGENCY"


def _scoped_facilities(facility):
    """Sub-Centres see only their own data; PHCs see self + all connected Sub-Centres."""
    if facility is None:
        return FacilityProfile.objects.none()
    if facility.facility_type == "PHC":
        return FacilityProfile.objects.filter(
            Q(pk=facility.pk) | Q(parent_phc=facility),
            is_active=True,
        ).order_by("name")
    return FacilityProfile.objects.filter(pk=facility.pk, is_active=True)


def _aggregate_village_disease_rows(asha_ids, scoped_facilities):
    """Build complete disease & health breakdown per village from Neon PostgreSQL."""
    if not asha_ids:
        return [], {}

    village_meta = {}
    for v in FacilityVillage.objects.filter(facility__in=scoped_facilities).select_related(
        "facility", "facility__parent_phc"
    ):
        village_meta[v.name.strip().lower()] = {
            "name": v.name,
            "village_code": v.village_code,
            "mandal": v.mandal,
            "sub_centre": v.facility.name,
            "sub_centre_code": _facility_code(v.facility),
            "sub_centre_id": str(v.facility.id),
            "parent_phc": v.facility.parent_phc.name if v.facility.parent_phc else "",
            "assigned_asha": v.assigned_asha,
            "assigned_anm": v.assigned_anm,
            "immunization_coverage_pct": float(v.immunization_coverage_pct or 0),
            "distance_from_centre_km": float(v.distance_from_centre_km or 0),
            "target_population": v.total_population,
            "target_households": v.total_households,
        }

    # SQL household counts by village
    hh_counts = {
        (row["village"] or "Unknown").strip().lower(): row["cnt"]
        for row in Household.objects.filter(asha_id__in=asha_ids)
        .values("village")
        .annotate(cnt=Count("household_id"))
    }

    # SQL member aggregates by village
    mem_agg = (
        Member.objects.filter(asha_id__in=asha_ids)
        .values("village")
        .annotate(
            total_members=Count("member_id"),
            pregnancies=Count("member_id", filter=Q(pregnant__in=["Y", "yes", "Yes", "True", "true"])),
            immunized_children=Count("member_id", filter=~Q(child_vaccines__in=["", None])),
            htn_only=Count("member_id", filter=Q(ncd_condition="HTN")),
            dm_only=Count("member_id", filter=Q(ncd_condition="DM")),
            htn_dm=Count("member_id", filter=Q(ncd_condition="HTN+DM")),
            oedema_cases=Count("member_id", filter=Q(bilateral_pitting_oedema__in=["Y", "yes", "Yes"])),
            muac_screened=Count("member_id", filter=~Q(last_muac_cm__in=["", None])),
            hb_screened=Count(
                "member_id",
                filter=Q(pregnant__in=["Y", "yes", "Yes", "True", "true"])
                & ~Q(last_hb_gdl__in=["", None]),
            ),
        )
    )

    stats_by_village = {}
    for row in mem_agg:
        raw_name = row["village"] or "Unknown"
        key = raw_name.strip().lower()
        meta = village_meta.get(key, {})
        stats_by_village[key] = {
            "village": meta.get("name") or raw_name,
            "village_code": meta.get("village_code", ""),
            "mandal": meta.get("mandal", ""),
            "sub_centre": meta.get("sub_centre", "Unassigned"),
            "sub_centre_code": meta.get("sub_centre_code", ""),
            "sub_centre_id": meta.get("sub_centre_id", ""),
            "parent_phc": meta.get("parent_phc", ""),
            "assigned_asha": meta.get("assigned_asha", ""),
            "assigned_anm": meta.get("assigned_anm", ""),
            "immunization_coverage_pct": meta.get("immunization_coverage_pct", 0.0),
            "distance_from_centre_km": meta.get("distance_from_centre_km", 0.0),
            "households": hh_counts.get(key, meta.get("target_households", 0)),
            "population": row["total_members"],
            "pregnancies": row["pregnancies"],
            "hb_screened": row["hb_screened"],
            "immunized_children": row["immunized_children"],
            "htn_cases": row["htn_only"] + row["htn_dm"],
            "dm_cases": row["dm_only"] + row["htn_dm"],
            "htn_dm_comorbid": row["htn_dm"],
            "total_ncd": row["htn_only"] + row["dm_only"] + row["htn_dm"],
            "muac_screened": row["muac_screened"],
            "oedema_cases": row["oedema_cases"],
            "anaemia_cases": 0,
            "severe_anaemia_cases": 0,
            "sam_cases": 0,
            "mam_cases": 0,
            "uncontrolled_bp": 0,
            "uncontrolled_rbs": 0,
            "acute_diarrhoea": 0,
            "neonatal_danger": 0,
            "maternal_escalations": 0,
            "ncd_crises": 0,
            "total_escalations": 0,
            "pending_escalations": 0,
        }

    # Detailed clinical threshold scan only on non-empty vitals rows (fast!)
    vitals_qs = (
        Member.objects.filter(asha_id__in=asha_ids)
        .filter(
            ~Q(last_hb_gdl__in=["", None])
            | ~Q(last_muac_cm__in=["", None])
            | ~Q(last_bp_reading__in=["", None])
            | ~Q(last_anc_bp__in=["", None])
            | ~Q(last_rbs_mg_dl__in=["", None])
        )
        .values("village", "pregnant", "last_hb_gdl", "last_muac_cm", "last_bp_reading", "last_anc_bp", "last_rbs_mg_dl")
    )
    for m in vitals_qs:
        key = (m["village"] or "Unknown").strip().lower()
        row = stats_by_village.get(key)
        if not row:
            continue
        is_preg = str(m["pregnant"] or "").lower() in {"y", "yes", "true"}
        hb = _safe_float(m["last_hb_gdl"])
        if hb is not None and is_preg:
            if hb < 7.0:
                row["severe_anaemia_cases"] += 1
                row["anaemia_cases"] += 1
            elif hb < 11.0:
                row["anaemia_cases"] += 1
        muac = _safe_float(m["last_muac_cm"])
        if muac is not None:
            if muac < 11.5:
                row["sam_cases"] += 1
            elif muac < 12.5:
                row["mam_cases"] += 1
        if _is_high_bp(m["last_bp_reading"]) or _is_high_bp(m["last_anc_bp"]):
            row["uncontrolled_bp"] += 1
        rbs = _safe_float(m["last_rbs_mg_dl"])
        if rbs is not None and rbs >= 200:
            row["uncontrolled_rbs"] += 1

    # Danger escalations by village & disease category
    for esc in DangerEscalation.objects.filter(asha_id__in=asha_ids).values(
        "village", "danger_signs", "query_text", "status"
    ):
        key = (esc["village"] or "Unknown").strip().lower()
        row = stats_by_village.get(key)
        if not row:
            continue
        row["total_escalations"] += 1
        if esc["status"] == "PENDING_TRIAGE":
            row["pending_escalations"] += 1
        cat = _classify_escalation(esc["danger_signs"], esc["query_text"])
        if cat == "ACUTE_DIARRHOEA":
            row["acute_diarrhoea"] += 1
        elif cat == "NEONATAL_DANGER":
            row["neonatal_danger"] += 1
        elif cat == "MATERNAL_ANAEMIA":
            row["maternal_escalations"] += 1
        elif cat == "NCD_CRISIS":
            row["ncd_crises"] += 1

    # Compute prevalence, risk level & IPHS recommended actions
    totals = defaultdict(int)
    rows = []
    for row in stats_by_village.values():
        pop = max(row["population"], 1)
        row["ncd_per_1000"] = round(row["total_ncd"] * 1000 / pop, 1)
        row["htn_per_1000"] = round(row["htn_cases"] * 1000 / pop, 1)
        row["dm_per_1000"] = round(row["dm_cases"] * 1000 / pop, 1)
        row["anaemia_rate_pct"] = (
            round(row["anaemia_cases"] * 100 / max(row["pregnancies"], 1), 1)
            if row["pregnancies"] > 0
            else 0.0
        )

        # Risk score (0–100)
        risk_score = min(
            100,
            row["severe_anaemia_cases"] * 12
            + row["sam_cases"] * 10
            + row["pending_escalations"] * 12
            + row["acute_diarrhoea"] * 8
            + row["neonatal_danger"] * 15
            + row["htn_dm_comorbid"] * 4
            + min(row["uncontrolled_bp"] * 2, 20),
        )
        row["risk_score"] = risk_score
        if risk_score >= 45 or row["pending_escalations"] >= 2 or row["severe_anaemia_cases"] >= 2:
            row["risk_level"] = "CRITICAL"
        elif risk_score >= 22 or row["sam_cases"] >= 1 or row["total_escalations"] >= 2:
            row["risk_level"] = "ELEVATED"
        else:
            row["risk_level"] = "STABLE"

        actions = []
        if row["severe_anaemia_cases"] > 0:
            actions.append("PMSMA / Iron-Sucrose Camp & Hb follow-up")
        if row["sam_cases"] > 0 or row["oedema_cases"] > 0:
            actions.append("Refer SAM cases to NRC & run nutrition camp")
        if row["acute_diarrhoea"] > 0:
            actions.append("ORS + Zinc distribution & water chlorination check")
        if row["neonatal_danger"] > 0:
            actions.append("Urgent HBNC home visits & ANM review")
        if row["uncontrolled_bp"] >= 3 or row["uncontrolled_rbs"] >= 2:
            actions.append("NCD Screening & medication refill camp")
        if not actions:
            actions.append("Routine VHSND & monthly follow-up")
        row["recommended_actions"] = actions

        for k in (
            "households",
            "population",
            "pregnancies",
            "immunized_children",
            "htn_cases",
            "dm_cases",
            "htn_dm_comorbid",
            "total_ncd",
            "anaemia_cases",
            "severe_anaemia_cases",
            "sam_cases",
            "mam_cases",
            "oedema_cases",
            "uncontrolled_bp",
            "uncontrolled_rbs",
            "acute_diarrhoea",
            "neonatal_danger",
            "maternal_escalations",
            "ncd_crises",
            "total_escalations",
            "pending_escalations",
        ):
            totals[k] += row[k]
        rows.append(row)

    rows.sort(key=lambda r: (-r["risk_score"], -r["total_escalations"], r["village"]))
    return rows, dict(totals)


def _build_asha_profiles(asha_ids, scoped_facilities):
    """Build detailed ASHA worker profiles from Neon PostgreSQL."""
    if not asha_ids:
        return []

    ashas = list(Asha.objects.filter(asha_id__in=asha_ids).order_by("asha_name"))
    facility_map = {}
    for assign in FacilityAshaAssignment.objects.filter(
        asha_id__in=asha_ids, facility__in=scoped_facilities
    ).select_related("facility", "facility__parent_phc"):
        facility_map[assign.asha_id] = assign.facility

    # Availability lookup
    avail_map = {}
    for av in WorkerAvailability.objects.filter(worker_type="ASHA", worker_id__in=asha_ids):
        avail_map[av.worker_id] = av.status

    # ANM supervisor mapping
    anm_by_asha = {}
    for anm in AnmWorker.objects.all():
        supervised = [s.strip() for s in (anm.asha_ids_supervised or "").split(",") if s.strip()]
        for aid in supervised:
            anm_by_asha[aid] = {"anm_id": anm.anm_id, "name": anm.full_name, "phone": anm.phone}

    # Household counts per ASHA
    hh_counts = {
        r["asha_id"]: r["cnt"]
        for r in Household.objects.filter(asha_id__in=asha_ids)
        .values("asha_id")
        .annotate(cnt=Count("household_id"))
    }

    # Member aggregates per ASHA
    mem_counts = {}
    for r in (
        Member.objects.filter(asha_id__in=asha_ids)
        .values("asha_id")
        .annotate(
            total=Count("member_id"),
            pregnancies=Count("member_id", filter=Q(pregnant__in=["Y", "yes", "Yes", "True", "true"])),
            hb_done=Count(
                "member_id",
                filter=Q(pregnant__in=["Y", "yes", "Yes", "True", "true"])
                & ~Q(last_hb_gdl__in=["", None]),
            ),
            anc_bp_done=Count(
                "member_id",
                filter=Q(pregnant__in=["Y", "yes", "Yes", "True", "true"])
                & ~Q(last_anc_bp__in=["", None]),
            ),
            immunized=Count("member_id", filter=~Q(child_vaccines__in=["", None])),
            htn_only=Count("member_id", filter=Q(ncd_condition="HTN")),
            dm_only=Count("member_id", filter=Q(ncd_condition="DM")),
            htn_dm=Count("member_id", filter=Q(ncd_condition="HTN+DM")),
            oedema=Count("member_id", filter=Q(bilateral_pitting_oedema__in=["Y", "yes", "Yes"])),
            muac_screened=Count("member_id", filter=~Q(last_muac_cm__in=["", None])),
        )
    ):
        mem_counts[r["asha_id"]] = r

    # Clinical threshold scans per ASHA
    severe_anaemia = defaultdict(int)
    anaemia = defaultdict(int)
    sam_cases = defaultdict(int)
    mam_cases = defaultdict(int)
    high_bp = defaultdict(int)
    high_rbs = defaultdict(int)
    vitals_qs = (
        Member.objects.filter(asha_id__in=asha_ids)
        .filter(
            ~Q(last_hb_gdl__in=["", None])
            | ~Q(last_muac_cm__in=["", None])
            | ~Q(last_bp_reading__in=["", None])
            | ~Q(last_anc_bp__in=["", None])
            | ~Q(last_rbs_mg_dl__in=["", None])
        )
        .values("asha_id", "pregnant", "last_hb_gdl", "last_muac_cm", "last_bp_reading", "last_anc_bp", "last_rbs_mg_dl")
    )
    for m in vitals_qs:
        aid = m["asha_id"]
        is_preg = str(m["pregnant"] or "").lower() in {"y", "yes", "true"}
        hb = _safe_float(m["last_hb_gdl"])
        if hb is not None and is_preg:
            if hb < 7.0:
                severe_anaemia[aid] += 1
                anaemia[aid] += 1
            elif hb < 11.0:
                anaemia[aid] += 1
        muac = _safe_float(m["last_muac_cm"])
        if muac is not None:
            if muac < 11.5:
                sam_cases[aid] += 1
            elif muac < 12.5:
                mam_cases[aid] += 1
        if _is_high_bp(m["last_bp_reading"]) or _is_high_bp(m["last_anc_bp"]):
            high_bp[aid] += 1
        rbs = _safe_float(m["last_rbs_mg_dl"])
        if rbs is not None and rbs >= 200:
            high_rbs[aid] += 1

    # Escalations per ASHA
    esc_stats = defaultdict(
        lambda: {"total": 0, "pending": 0, "critical_108": 0, "dispatched": 0, "resolved": 0, "recent": []}
    )
    for esc in DangerEscalation.objects.filter(asha_id__in=asha_ids).order_by("-created_at"):
        st = esc_stats[esc.asha_id]
        st["total"] += 1
        if esc.status == "PENDING_TRIAGE":
            st["pending"] += 1
        if esc.urgency_level == "CRITICAL_108":
            st["critical_108"] += 1
        if esc.status == "AMBULANCE_DISPATCHED":
            st["dispatched"] += 1
        if esc.status == "RESOLVED":
            st["resolved"] += 1
        if len(st["recent"]) < 4:
            st["recent"].append(
                {
                    "id": str(esc.escalation_id),
                    "patient_name": esc.patient_name or "Unnamed",
                    "village": esc.village or "",
                    "danger_signs": esc.danger_signs,
                    "urgency_level": esc.urgency_level,
                    "status": esc.status,
                    "created_at": esc.created_at.strftime("%b %d, %Y"),
                }
            )

    # Upcoming schedules linked to ASHA or her facility
    upcoming_by_asha = defaultdict(list)
    today = timezone.localdate()
    for sch in FacilitySchedule.objects.filter(
        scheduled_date__gte=today - timedelta(days=7),
        facility__in=scoped_facilities,
    ).order_by("scheduled_date")[:120]:
        if sch.assigned_worker_id in asha_ids:
            upcoming_by_asha[sch.assigned_worker_id].append(
                {
                    "id": str(sch.id),
                    "title": sch.title,
                    "date": sch.scheduled_date.isoformat(),
                    "schedule_type": sch.schedule_type,
                    "village_name": sch.village_name,
                    "status": sch.status,
                }
            )

    profiles = []
    for asha in ashas:
        aid = asha.asha_id
        fac = facility_map.get(aid)
        mc = mem_counts.get(aid, {})
        total_members = mc.get("total", 0)
        households = hh_counts.get(aid, 0)
        pregnancies = mc.get("pregnancies", 0)
        hb_done = mc.get("hb_done", 0)
        anc_bp_done = mc.get("anc_bp_done", 0)
        immunized = mc.get("immunized", 0)
        total_ncd = mc.get("htn_only", 0) + mc.get("dm_only", 0) + mc.get("htn_dm", 0)
        es = esc_stats[aid]

        # IPHS workload benchmark: 1 ASHA per 1000 population in rural areas
        workload_ratio = round(total_members / 1000.0, 2)
        if total_members > 950:
            workload_band = "OVERLOADED"
        elif total_members >= 600:
            workload_band = "HIGH"
        else:
            workload_band = "OPTIMAL"

        # Performance score (0–100)
        anc_comp = ((hb_done + anc_bp_done) / (2 * pregnancies)) if pregnancies > 0 else 1.0
        esc_res = (es["resolved"] + es["dispatched"]) / es["total"] if es["total"] > 0 else 1.0
        ncd_score = min(1.0, (total_ncd / max(total_members * 0.03, 1)))
        imm_score = min(1.0, (immunized / max(total_members * 0.08, 1)))
        performance_score = round((anc_comp * 35 + esc_res * 25 + ncd_score * 20 + imm_score * 20))
        performance_score = max(35, min(100, performance_score))

        actions = []
        if es["pending"] > 0:
            actions.append(f"Clear {es['pending']} pending danger escalation(s)")
        if severe_anaemia[aid] > 0:
            actions.append(f"Follow up {severe_anaemia[aid]} severe anaemia ANC case(s)")
        if sam_cases[aid] > 0:
            actions.append(f"Escort {sam_cases[aid]} SAM child(ren) to nutrition camp")
        if pregnancies > hb_done:
            actions.append(f"Complete Hb test for {pregnancies - hb_done} pregnant woman/women")
        if not actions:
            actions.append("Continue routine home visits & VHSND mobilization")

        villages = [v.strip() for v in (asha.villages or "").split(",") if v.strip()]
        profiles.append(
            {
                "asha_id": aid,
                "asha_name": asha.asha_name,
                "phone": asha.phone or "",
                "villages": villages,
                "sub_centre": fac.name if fac else (asha.sub_centre or "Unassigned"),
                "sub_centre_code": _facility_code(fac) if fac else (asha.sub_centre_id or ""),
                "parent_phc": fac.parent_phc.name if (fac and fac.parent_phc) else "",
                "supervisor_anm": anm_by_asha.get(aid),
                "availability_status": avail_map.get(aid, "AVAILABLE"),
                "catchment": {
                    "households": households,
                    "members": total_members,
                    "workload_ratio_per_1000": workload_ratio,
                    "workload_band": workload_band,
                },
                "mch": {
                    "active_pregnancies": pregnancies,
                    "hb_screened": hb_done,
                    "anc_bp_screened": anc_bp_done,
                    "anaemia_cases": anaemia[aid],
                    "severe_anaemia_cases": severe_anaemia[aid],
                    "immunized_children": immunized,
                    "muac_screened": mc.get("muac_screened", 0),
                    "sam_cases": sam_cases[aid],
                    "mam_cases": mam_cases[aid],
                    "oedema_cases": mc.get("oedema", 0),
                },
                "ncd": {
                    "htn_cases": mc.get("htn_only", 0) + mc.get("htn_dm", 0),
                    "dm_cases": mc.get("dm_only", 0) + mc.get("htn_dm", 0),
                    "htn_dm_comorbid": mc.get("htn_dm", 0),
                    "total_ncd": total_ncd,
                    "uncontrolled_bp": high_bp[aid],
                    "uncontrolled_rbs": high_rbs[aid],
                },
                "escalations": es,
                "performance_score": performance_score,
                "recommended_actions": actions,
                "upcoming_schedules": upcoming_by_asha[aid][:5],
            }
        )
    return profiles


@api_login_required
@require_http_methods(["GET"])
def asha_profiles_collection(request):
    fac = _user_facility(request)
    if fac is None:
        return _error("Create a facility profile first", 409)
    scoped = _scoped_facilities(fac)
    asha_ids = list(
        FacilityAshaAssignment.objects.filter(facility__in=scoped).values_list("asha_id", flat=True)
    )
    profiles = _build_asha_profiles(asha_ids, scoped)

    # Optional filters
    subcentre_filter = request.GET.get("subcentre", "").strip().lower()
    if subcentre_filter:
        profiles = [
            p for p in profiles if subcentre_filter in p["sub_centre"].lower() or subcentre_filter == p["sub_centre_code"].lower()
        ]
    workload_filter = request.GET.get("workload", "").strip().upper()
    if workload_filter and workload_filter != "ALL":
        profiles = [p for p in profiles if p["catchment"]["workload_band"] == workload_filter]
    query = request.GET.get("q", "").strip().lower()
    if query:
        profiles = [
            p
            for p in profiles
            if query in p["asha_name"].lower()
            or query in p["asha_id"].lower()
            or any(query in v.lower() for v in p["villages"])
        ]

    total = len(profiles)
    avg_perf = round(sum(p["performance_score"] for p in profiles) / total, 1) if total else 0
    return JsonResponse(
        {
            "portal_level": fac.facility_type,
            "summary": {
                "total_ashas": total,
                "average_performance": avg_perf,
                "overloaded_count": sum(1 for p in profiles if p["catchment"]["workload_band"] == "OVERLOADED"),
                "high_workload_count": sum(1 for p in profiles if p["catchment"]["workload_band"] == "HIGH"),
                "total_pending_escalations": sum(p["escalations"]["pending"] for p in profiles),
                "total_severe_anaemia": sum(p["mch"]["severe_anaemia_cases"] for p in profiles),
                "total_sam_cases": sum(p["mch"]["sam_cases"] for p in profiles),
            },
            "results": profiles,
        }
    )


@api_login_required
@require_http_methods(["GET"])
def asha_profile_detail(request, asha_id):
    fac = _user_facility(request)
    if fac is None:
        return _error("Create a facility profile first", 409)
    scoped = _scoped_facilities(fac)
    if not FacilityAshaAssignment.objects.filter(facility__in=scoped, asha_id=asha_id).exists():
        return _error("ASHA worker not found in your facility scope", 404)
    profiles = _build_asha_profiles([asha_id], scoped)
    if not profiles:
        return _error("ASHA worker not found", 404)
    return JsonResponse({"profile": profiles[0]})


@api_login_required
@require_http_methods(["GET"])
def village_disease_report(request):
    fac = _user_facility(request)
    if fac is None:
        return _error("Create a facility profile first", 409)
    scoped = _scoped_facilities(fac)
    asha_ids = list(
        FacilityAshaAssignment.objects.filter(facility__in=scoped).values_list("asha_id", flat=True)
    )
    rows, totals = _aggregate_village_disease_rows(asha_ids, scoped)

    risk_filter = request.GET.get("risk", "").strip().upper()
    if risk_filter and risk_filter != "ALL":
        rows = [r for r in rows if r["risk_level"] == risk_filter]
    query = request.GET.get("q", "").strip().lower()
    if query:
        rows = [
            r
            for r in rows
            if query in r["village"].lower() or query in r["sub_centre"].lower()
        ]

    if request.GET.get("format", "").lower() == "csv":
        buf = io.StringIO()
        writer = csv.writer(buf)
        writer.writerow(
            [
                "Village",
                "Sub-Centre",
                "Parent PHC",
                "Households",
                "Population",
                "Pregnancies",
                "Anaemia (Hb<11)",
                "Severe Anaemia (Hb<7)",
                "HTN",
                "DM",
                "HTN+DM",
                "Uncontrolled BP",
                "Uncontrolled RBS",
                "SAM (MUAC<11.5)",
                "MAM",
                "Acute Diarrhoea",
                "Neonatal Danger",
                "Total Escalations",
                "Pending Escalations",
                "Risk Level",
                "Risk Score",
                "Recommended Actions",
            ]
        )
        for r in rows:
            writer.writerow(
                [
                    r["village"],
                    r["sub_centre"],
                    r["parent_phc"],
                    r["households"],
                    r["population"],
                    r["pregnancies"],
                    r["anaemia_cases"],
                    r["severe_anaemia_cases"],
                    r["htn_cases"],
                    r["dm_cases"],
                    r["htn_dm_comorbid"],
                    r["uncontrolled_bp"],
                    r["uncontrolled_rbs"],
                    r["sam_cases"],
                    r["mam_cases"],
                    r["acute_diarrhoea"],
                    r["neonatal_danger"],
                    r["total_escalations"],
                    r["pending_escalations"],
                    r["risk_level"],
                    r["risk_score"],
                    " | ".join(r["recommended_actions"]),
                ]
            )
        resp = HttpResponse(buf.getvalue(), content_type="text/csv; charset=utf-8")
        resp["Content-Disposition"] = f'attachment; filename="village-disease-report-{date.today().isoformat()}.csv"'
        return resp

    return JsonResponse(
        {
            "portal_level": fac.facility_type,
            "facility": _facility_json(fac),
            "generated_at": timezone.now().isoformat(),
            "totals": totals,
            "disease_summary": [
                {"disease": "Hypertension (HTN)", "category": "NCD", "count": totals.get("htn_cases", 0), "color": "#2563eb"},
                {"disease": "Diabetes (DM)", "category": "NCD", "count": totals.get("dm_cases", 0), "color": "#7c3aed"},
                {"disease": "Maternal Anaemia (Hb<11)", "category": "MCH", "count": totals.get("anaemia_cases", 0), "color": "#e11d48"},
                {"disease": "Uncontrolled BP", "category": "NCD", "count": totals.get("uncontrolled_bp", 0), "color": "#ea580c"},
                {"disease": "SAM / Child Wasting", "category": "Nutrition", "count": totals.get("sam_cases", 0), "color": "#d97706"},
                {"disease": "Acute Diarrhoea", "category": "Communicable", "count": totals.get("acute_diarrhoea", 0), "color": "#0891b2"},
                {"disease": "Neonatal Danger", "category": "MCH", "count": totals.get("neonatal_danger", 0), "color": "#be123c"},
                {"disease": "Uncontrolled RBS", "category": "NCD", "count": totals.get("uncontrolled_rbs", 0), "color": "#4f46e5"},
            ],
            "results": rows,
        }
    )


@api_login_required
@require_http_methods(["GET"])
def analysis_board(request):
    """Production-ready role-abstracted Analysis Board for PHC & Sub-Centre portals."""
    fac = _user_facility(request)
    if fac is None:
        return _error("Create a facility profile first", 409)

    is_phc = fac.facility_type == "PHC"
    scoped = _scoped_facilities(fac)
    hierarchy = _hierarchy_facilities(fac)
    asha_ids = list(
        FacilityAshaAssignment.objects.filter(facility__in=scoped).values_list("asha_id", flat=True)
    )
    village_rows, totals = _aggregate_village_disease_rows(asha_ids, scoped)

    # Escalation pipeline breakdown
    esc_qs = DangerEscalation.objects.filter(asha_id__in=asha_ids)
    esc_by_status = {
        r["status"]: r["cnt"]
        for r in esc_qs.values("status").annotate(cnt=Count("escalation_id"))
    }
    esc_by_urgency = {
        r["urgency_level"]: r["cnt"]
        for r in esc_qs.values("urgency_level").annotate(cnt=Count("escalation_id"))
    }

    # Inventory alerts (real low-stock items)
    inv_qs = MedicalInventory.objects.filter(facility__in=scoped)
    low_stock_items = list(
        inv_qs.filter(quantity__lte=F("reorder_level")).values(
            "item_code", "name", "category", "quantity", "reorder_level", "unit", "facility__name"
        )[:10]
    )

    # Workforce counts & leave alerts
    anm_qs = AnmWorker.objects.filter(Q(facility__in=scoped) | Q(phc__in=scoped)).distinct()
    anms_on_leave = list(
        anm_qs.filter(availability_status__in=["ON_LEAVE", "UNAVAILABLE"]).values(
            "anm_id", "full_name", "villages_covered", "availability_status"
        )
    )
    doctor_count = DoctorProfile.objects.filter(facility__in=scoped, is_active=True).count()

    # Camps & synced schedules
    camp_qs = MedicalCamp.objects.filter(Q(phc__in=scoped) | Q(subcentre__in=scoped)).distinct()
    today = timezone.localdate()
    upcoming_schedules = list(
        FacilitySchedule.objects.filter(facility__in=hierarchy, scheduled_date__gte=today - timedelta(days=2))
        .select_related("facility")
        .order_by("scheduled_date", "start_time")[:8]
    )
    synced_events_payload = [
        {
            "id": str(s.id),
            "title": s.title,
            "date": s.scheduled_date.isoformat(),
            "schedule_type": s.schedule_type,
            "worker_role": s.worker_role,
            "source_level": s.source_level,
            "sync_scope": s.sync_scope,
            "status": s.status,
            "facility_name": s.facility.name,
            "village_name": s.village_name,
        }
        for s in upcoming_schedules
    ]

    # Reports pipeline
    reports_qs = FacilityReport.objects.filter(Q(facility__in=scoped) | Q(target_phc=fac)).distinct()
    pending_reports_count = reports_qs.filter(status__in=["SUBMITTED", "ACTION_REQUIRED"]).count()

    # Sub-Centre comparison rollup (especially for PHC executive abstraction)
    sc_list = (
        list(FacilityProfile.objects.filter(parent_phc=fac, is_active=True).order_by("name"))
        if is_phc
        else [fac]
    )
    sc_ids = [sc.id for sc in sc_list]
    asha_count_by_sc = {
        r["facility_id"]: r["cnt"]
        for r in FacilityAshaAssignment.objects.filter(facility_id__in=sc_ids)
        .values("facility_id")
        .annotate(cnt=Count("id"))
    }
    anm_count_by_sc = {
        r["facility_id"]: r["cnt"]
        for r in AnmWorker.objects.filter(facility_id__in=sc_ids)
        .values("facility_id")
        .annotate(cnt=Count("anm_id"))
    }
    anm_leave_by_sc = {
        r["facility_id"]: r["cnt"]
        for r in AnmWorker.objects.filter(
            facility_id__in=sc_ids, availability_status__in=["ON_LEAVE", "UNAVAILABLE"]
        )
        .values("facility_id")
        .annotate(cnt=Count("anm_id"))
    }
    camps_planned_by_sc = {
        r["subcentre_id"]: r["cnt"]
        for r in MedicalCamp.objects.filter(subcentre_id__in=sc_ids, status="PLANNED")
        .values("subcentre_id")
        .annotate(cnt=Count("id"))
    }
    reports_submitted_by_sc = {
        r["facility_id"]: r["cnt"]
        for r in FacilityReport.objects.filter(facility_id__in=sc_ids, status="SUBMITTED")
        .values("facility_id")
        .annotate(cnt=Count("id"))
    }

    subcentre_comparison = []
    for sc in sc_list:
        sc_villages = [r for r in village_rows if r["sub_centre_id"] == str(sc.id)]
        sc_asha_count = asha_count_by_sc.get(sc.id, 0)
        sc_anm_count = anm_count_by_sc.get(sc.id, 0)
        sc_anm_leave = anm_leave_by_sc.get(sc.id, 0)
        sc_pop = sum(v["population"] for v in sc_villages)
        sc_hh = sum(v["households"] for v in sc_villages)
        sc_preg = sum(v["pregnancies"] for v in sc_villages)
        sc_anaemia = sum(v["severe_anaemia_cases"] for v in sc_villages)
        sc_sam = sum(v["sam_cases"] for v in sc_villages)
        sc_ncd = sum(v["total_ncd"] for v in sc_villages)
        sc_esc_pending = sum(v["pending_escalations"] for v in sc_villages)
        sc_esc_total = sum(v["total_escalations"] for v in sc_villages)
        sc_imm = (
            round(sum(v["immunization_coverage_pct"] for v in sc_villages) / len(sc_villages), 1)
            if sc_villages
            else 0.0
        )
        sc_camps_planned = camps_planned_by_sc.get(sc.id, 0)
        sc_reports_submitted = reports_submitted_by_sc.get(sc.id, 0)
        sc_risk = max((v["risk_score"] for v in sc_villages), default=0)
        readiness = "NEEDS_ATTENTION" if (sc_anm_leave > 0 or sc_esc_pending > 0 or sc_anaemia >= 2) else "OPTIMAL"
        subcentre_comparison.append(
            {
                "id": str(sc.id),
                "name": sc.name,
                "code": _facility_code(sc),
                "villages_count": len(sc_villages),
                "population": sc_pop,
                "households": sc_hh,
                "asha_count": sc_asha_count,
                "anm_count": sc_anm_count,
                "anm_on_leave": sc_anm_leave,
                "pregnancies": sc_preg,
                "severe_anaemia": sc_anaemia,
                "sam_cases": sc_sam,
                "total_ncd": sc_ncd,
                "pending_escalations": sc_esc_pending,
                "total_escalations": sc_esc_total,
                "immunization_coverage_pct": sc_imm,
                "planned_camps": sc_camps_planned,
                "submitted_reports": sc_reports_submitted,
                "risk_score": sc_risk,
                "readiness": readiness,
            }
        )
    subcentre_comparison.sort(key=lambda x: (-x["risk_score"], -x["pending_escalations"], x["name"]))

    # IPHS 2022 Actionable Task Checklist grounded in live DB issues
    pending_triage = esc_by_status.get("PENDING_TRIAGE", 0)
    critical_villages = [r for r in village_rows if r["risk_level"] == "CRITICAL"]
    iphs_tasks = []
    if pending_triage > 0:
        iphs_tasks.append(
            {
                "id": "triage-escalations",
                "priority": "HIGH",
                "category": "Emergency Triage",
                "title": f"Review {pending_triage} Pending Danger Escalation(s)",
                "detail": "Immediate MO/ANM acknowledgment and 108 referral verification required.",
                "action_label": "Open Notifications",
                "to": "/app/notifications",
            }
        )
    if anms_on_leave:
        names = ", ".join(a["full_name"] for a in anms_on_leave)
        iphs_tasks.append(
            {
                "id": "anm-coverage-gap",
                "priority": "HIGH",
                "category": "HR / Coverage Gap",
                "title": f"Assign backup ANM for {len(anms_on_leave)} nurse(s) on leave",
                "detail": f"Currently unavailable: {names}. Neighbouring centre backup available.",
                "action_label": "View Backup Centres",
                "to": "/app/network",
            }
        )
    if low_stock_items:
        sample = low_stock_items[0]
        iphs_tasks.append(
            {
                "id": "inventory-stockout",
                "priority": "HIGH",
                "category": "Drug & Cold Chain",
                "title": f"Replenish {len(low_stock_items)} Low-Stock Essential Item(s)",
                "detail": f"{sample['name']} is at {sample['quantity']} {sample['unit']} (reorder: {sample['reorder_level']}).",
                "action_label": "Open Inventory",
                "to": "/app/inventory",
            }
        )
    if critical_villages:
        top_names = ", ".join(v["village"] for v in critical_villages[:3])
        iphs_tasks.append(
            {
                "id": "camp-hotspots",
                "priority": "MEDIUM",
                "category": "Outreach & Camps",
                "title": f"Plan Medical Camps for {len(critical_villages)} Critical Village(s)",
                "detail": f"Highest burden villages: {top_names}.",
                "action_label": "Open Disease Report",
                "to": "/app/disease-report",
            }
        )
    if is_phc and pending_reports_count > 0:
        iphs_tasks.append(
            {
                "id": "sc-reports-review",
                "priority": "MEDIUM",
                "category": "Sub-Centre Governance",
                "title": f"Review {pending_reports_count} Submitted Sub-Centre Report(s)",
                "detail": "Approve monthly returns or send action notes back to Sub-Centres.",
                "action_label": "Open Reports Hub",
                "to": "/app/reports",
            }
        )
    if not is_phc:
        iphs_tasks.append(
            {
                "id": "submit-sc-report",
                "priority": "MEDIUM",
                "category": "PHC Reporting",
                "title": "Submit Village Disease & ASHA Monthly Return to PHC",
                "detail": f"Parent PHC: {fac.parent_phc.name if fac.parent_phc else 'Not linked'}.",
                "action_label": "Submit Report",
                "to": "/app/reports",
            }
        )

    return JsonResponse(
        {
            "portal_level": fac.facility_type,
            "facility": _facility_json(fac),
            "generated_at": timezone.now().isoformat(),
            "kpis": {
                "subcentres_count": len(sc_list) if is_phc else 1,
                "villages_count": len(village_rows),
                "population": totals.get("population", 0),
                "households": totals.get("households", 0),
                "asha_count": len(asha_ids),
                "anm_count": anm_qs.count(),
                "anm_on_leave_count": len(anms_on_leave),
                "doctor_count": doctor_count,
                "pregnancies": totals.get("pregnancies", 0),
                "anaemia_cases": totals.get("anaemia_cases", 0),
                "severe_anaemia_cases": totals.get("severe_anaemia_cases", 0),
                "immunized_children": totals.get("immunized_children", 0),
                "total_ncd": totals.get("total_ncd", 0),
                "htn_cases": totals.get("htn_cases", 0),
                "dm_cases": totals.get("dm_cases", 0),
                "sam_cases": totals.get("sam_cases", 0),
                "acute_diarrhoea": totals.get("acute_diarrhoea", 0),
                "neonatal_danger": totals.get("neonatal_danger", 0),
                "total_escalations": esc_qs.count(),
                "pending_escalations": pending_triage,
                "critical_108_count": esc_by_urgency.get("CRITICAL_108", 0),
                "low_stock_count": len(low_stock_items),
                "total_inventory_items": inv_qs.count(),
                "planned_camps": camp_qs.filter(status="PLANNED").count(),
                "completed_camps": camp_qs.filter(status="COMPLETED").count(),
                "synced_events_count": len(synced_events_payload),
                "pending_reports_count": pending_reports_count,
                "critical_villages_count": len(critical_villages),
            },
            "disease_distribution": [
                {"label": "Hypertension (HTN)", "count": totals.get("htn_cases", 0), "color": "#2563eb"},
                {"label": "Diabetes (DM)", "count": totals.get("dm_cases", 0), "color": "#7c3aed"},
                {"label": "Maternal Anaemia", "count": totals.get("anaemia_cases", 0), "color": "#e11d48"},
                {"label": "SAM / Wasting", "count": totals.get("sam_cases", 0), "color": "#d97706"},
                {"label": "Acute Diarrhoea", "count": totals.get("acute_diarrhoea", 0), "color": "#0891b2"},
                {"label": "Neonatal Danger", "count": totals.get("neonatal_danger", 0), "color": "#be123c"},
            ],
            "escalation_pipeline": [
                {"status": "PENDING_TRIAGE", "label": "Pending Triage", "count": esc_by_status.get("PENDING_TRIAGE", 0), "color": "#e11d48"},
                {"status": "DOCTOR_ACKNOWLEDGED", "label": "MO Acknowledged", "count": esc_by_status.get("DOCTOR_ACKNOWLEDGED", 0), "color": "#f59e0b"},
                {"status": "AMBULANCE_DISPATCHED", "label": "108 Dispatched", "count": esc_by_status.get("AMBULANCE_DISPATCHED", 0), "color": "#2563eb"},
                {"status": "ADMITTED_CHC", "label": "Admitted CHC", "count": esc_by_status.get("ADMITTED_CHC", 0), "color": "#7c3aed"},
                {"status": "RESOLVED", "label": "Resolved", "count": esc_by_status.get("RESOLVED", 0), "color": "#059669"},
            ],
            "subcentre_comparison": subcentre_comparison,
            "top_hotspot_villages": village_rows[:6],
            "low_stock_alerts": low_stock_items,
            "anms_on_leave": anms_on_leave,
            "upcoming_synced_events": synced_events_payload,
            "iphs_tasks": iphs_tasks,
            "connected_hierarchy": [
                {
                    "id": str(f.id),
                    "name": f.name,
                    "code": _facility_code(f),
                    "facility_type": f.facility_type,
                }
                for f in hierarchy
            ],
        }
    )
