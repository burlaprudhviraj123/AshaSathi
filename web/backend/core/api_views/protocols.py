"""Protocols / Upload Book API backed directly by the Neon `protocols` table."""

import re
import uuid

from django.db.models import Count, Q
from django.http import JsonResponse
from django.shortcuts import get_object_or_404
from django.utils import timezone
from django.views.decorators.http import require_http_methods

from ..models import Protocol
from .common import _body, _error, _user_facility, api_login_required

CATEGORY_LABELS = {
    "ANC": "Antenatal Care (ANC)",
    "CHD": "Child Health & Sick Child",
    "ESC": "Danger Signs & Escalations",
    "HBNC": "Home-Based Newborn Care",
    "IMM": "Universal Immunization",
    "NCD": "Non-Communicable Diseases",
    "NUT": "Nutrition & Malnutrition",
    "SCP": "Scope & General Rules",
    "VIS": "Home Visits & Follow-up",
    "PNC": "Postnatal Care",
    "TB": "Tuberculosis (Nikshay)",
    "MAL": "Malaria & Vector-Borne",
}


def _protocol_json(p):
    return {
        "section_id": p.section_id,
        "category": p.category,
        "category_label": CATEGORY_LABELS.get(p.category.upper(), p.category.replace("_", " ").title()),
        "title": p.title,
        "text": p.text,
        "created_at": p.created_at.isoformat() if p.created_at else None,
    }


def _parse_markdown_sections(raw_text, default_category):
    """Split uploaded markdown/text book into (section_id, title, body) tuples."""
    cat = re.sub(r"[^A-Z0-9_-]", "", default_category.upper())[:20] or "GEN"
    heading_re = re.compile(r"^#{1,3}\s+([A-Za-z0-9._-]+)?\s*(.+?)\s*$", re.MULTILINE)
    matches = list(heading_re.finditer(raw_text))

    if not matches:
        clean_title = raw_text.strip().splitlines()[0][:120] if raw_text.strip() else f"{cat} Protocol Book"
        return [(f"{cat}-{uuid.uuid4().hex[:6].upper()}", clean_title, raw_text.strip())]

    entries = []
    for idx, match in enumerate(matches):
        start = match.start()
        end = matches[idx + 1].start() if idx + 1 < len(matches) else len(raw_text)
        chunk = raw_text[start:end].strip()
        raw_id = (match.group(1) or "").strip()
        raw_title = (match.group(2) or "").strip()

        if raw_id and any(ch.isdigit() for ch in raw_id):
            section_id = raw_id[:64]
            title = raw_title or section_id
        else:
            section_id = f"{cat}-U{idx + 1}-{uuid.uuid4().hex[:4].upper()}"
            title = f"{raw_id} {raw_title}".strip() or section_id
        entries.append((section_id, title[:240], chunk))
    return entries


@api_login_required
@require_http_methods(["GET", "POST"])
def protocol_collection(request):
    facility = _user_facility(request)
    if facility is None:
        return _error("Create a facility profile first", 409)

    if request.method == "GET":
        category = request.GET.get("category", "").strip().upper()
        query = request.GET.get("q", "").strip()

        dir_rows = (
            Protocol.objects.values("category")
            .annotate(count=Count("section_id"))
            .order_by("category")
        )
        directories = [
            {
                "category": row["category"],
                "label": CATEGORY_LABELS.get(row["category"].upper(), row["category"].replace("_", " ").title()),
                "rule_count": row["count"],
            }
            for row in dir_rows
        ]

        qs = Protocol.objects.all()
        if category and category != "ALL":
            qs = qs.filter(category__iexact=category)
        if query:
            qs = qs.filter(
                Q(section_id__icontains=query)
                | Q(title__icontains=query)
                | Q(text__icontains=query)
                | Q(category__icontains=query)
            )
        results = [_protocol_json(p) for p in qs.order_by("category", "section_id")]

        return JsonResponse(
            {
                "total_rules": Protocol.objects.count(),
                "total_directories": len(directories),
                "can_edit": facility.facility_type == "PHC",
                "directories": directories,
                "results": results,
            }
        )

    # POST: Add new directory/rule OR upload a .md/.txt protocol book
    if facility.facility_type != "PHC":
        return _error("Only PHC accounts can add or upload protocol directories", 403)

    if request.content_type and "multipart/form-data" in request.content_type:
        uploaded = request.FILES.get("file")
        if not uploaded:
            return _error("Please select a .md or .txt protocol book file to upload")
        if uploaded.size > 5 * 1024 * 1024:
            return _error("Uploaded file must be 5 MB or smaller")
        ext = (uploaded.name.rsplit(".", 1)[-1] if "." in uploaded.name else "").lower()
        if ext not in {"md", "txt", "markdown"}:
            return _error("Only Markdown (.md) or plain text (.txt) files are supported")

        raw_category = (
            request.POST.get("category")
            or request.POST.get("new_category")
            or uploaded.name.rsplit(".", 1)[0][:12]
        )
        category = re.sub(r"[^A-Z0-9_-]", "", raw_category.strip().upper())[:64] or "CUSTOM"
        try:
            content = uploaded.read().decode("utf-8", errors="replace")
        except Exception:
            return _error("Could not read uploaded file as text")
        if not content.strip():
            return _error("Uploaded file is empty")

        parsed = _parse_markdown_sections(content, category)
        created = []
        for section_id, title, body in parsed:
            obj, _ = Protocol.objects.update_or_create(
                section_id=section_id,
                defaults={
                    "category": category,
                    "title": title,
                    "text": body,
                    "created_at": timezone.now(),
                },
            )
            created.append(_protocol_json(obj))

        return JsonResponse(
            {
                "uploaded_file": uploaded.name,
                "category": category,
                "saved_count": len(created),
                "results": created,
            },
            status=201,
        )

    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    category = re.sub(r"[^A-Z0-9_-]", "", str(data.get("category", "")).strip().upper())[:64]
    title = str(data.get("title", "")).strip()
    text = str(data.get("text", "")).strip()
    section_id = str(data.get("section_id", "")).strip()[:64]

    if not category:
        return _error("Directory / category code is required (e.g. ANC, IMM, TB)")
    if not title:
        return _error("Rule title is required")
    if not text:
        return _error("Protocol rule text is required")
    if not section_id:
        section_id = f"{category}-{uuid.uuid4().hex[:6].upper()}"

    obj, created = Protocol.objects.update_or_create(
        section_id=section_id,
        defaults={
            "category": category,
            "title": title,
            "text": text,
            "created_at": timezone.now(),
        },
    )
    return JsonResponse({"protocol": _protocol_json(obj), "created": created}, status=201 if created else 200)


@api_login_required
@require_http_methods(["PUT", "DELETE"])
def protocol_detail(request, section_id):
    facility = _user_facility(request)
    if facility is None or facility.facility_type != "PHC":
        return _error("Only PHC accounts can modify protocol rules", 403)
    obj = get_object_or_404(Protocol, section_id=section_id)

    if request.method == "DELETE":
        obj.delete()
        return JsonResponse({"deleted": True, "section_id": section_id})

    data = _body(request)
    if data is None:
        return _error("Invalid JSON payload")
    if "category" in data and str(data["category"]).strip():
        obj.category = re.sub(r"[^A-Z0-9_-]", "", str(data["category"]).strip().upper())[:64]
    if "title" in data and str(data["title"]).strip():
        obj.title = str(data["title"]).strip()
    if "text" in data and str(data["text"]).strip():
        obj.text = str(data["text"]).strip()
    obj.save()
    return JsonResponse({"protocol": _protocol_json(obj)})
