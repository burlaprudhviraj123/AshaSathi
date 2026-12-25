import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  Award,
  CalendarDays,
  CheckCircle2,
  HeartPulse,
  MapPin,
  Phone,
  Search,
  ShieldAlert,
  UserCheck,
  Users,
} from 'lucide-react';
import { api } from '../lib/api';
import { AshaProfileRecord, AshaProfilesResponse } from '../types';
import { Badge } from '../components/ui/Badge';
import { Modal } from '../components/ui/Modal';
import { useToast } from '../components/ui/Toast';

export const AshaProfilerPage: React.FC = () => {
  const { error: toastError } = useToast();
  const [data, setData] = useState<AshaProfilesResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [workloadFilter, setWorkloadFilter] = useState('ALL');
  const [selected, setSelected] = useState<AshaProfileRecord | null>(null);

  const loadProfiles = useCallback(async () => {
    setIsLoading(true);
    try {
      setData(await api.getAshaProfiles());
    } catch (err) {
      toastError(err instanceof Error ? err.message : 'Unable to load ASHA profiles');
    } finally {
      setIsLoading(false);
    }
  }, [toastError]);

  useEffect(() => {
    loadProfiles();
  }, [loadProfiles]);

  const filtered = useMemo(() => {
    if (!data) return [];
    const q = search.trim().toLowerCase();
    return data.results.filter((p) => {
      if (workloadFilter !== 'ALL' && p.catchment.workload_band !== workloadFilter) return false;
      if (!q) return true;
      return (
        p.asha_name.toLowerCase().includes(q) ||
        p.asha_id.toLowerCase().includes(q) ||
        p.sub_centre.toLowerCase().includes(q) ||
        p.villages.some((v) => v.toLowerCase().includes(q))
      );
    });
  }, [data, search, workloadFilter]);

  const workloadBadge = (band: string) =>
    band === 'OVERLOADED' ? 'rose' : band === 'HIGH' ? 'amber' : 'green';

  return (
    <div className="mx-auto max-w-7xl space-y-6">
      <header className="flex flex-col justify-between gap-4 border-b border-slate-200/80 pb-5 sm:flex-row sm:items-end">
        <div>
          <div className="mb-1 text-xs font-bold uppercase tracking-widest text-teal-600">
            Frontline Workforce Intelligence
          </div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">ASHA Worker Profiler</h1>
          <p className="mt-1 text-sm text-slate-500">
            Complete workload, maternal/child tracking, NCD burden, escalation history & IPHS performance score for every ASHA worker.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <div className="relative">
            <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search name, ID, village…"
              className="w-64 rounded-xl border border-slate-200 bg-white py-2 pl-9 pr-3 text-xs outline-none focus:border-teal-500 focus:ring-2 focus:ring-teal-500/20"
            />
          </div>
          <select
            value={workloadFilter}
            onChange={(e) => setWorkloadFilter(e.target.value)}
            className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-700"
          >
            <option value="ALL">All Workloads</option>
            <option value="OVERLOADED">Overloaded (&gt;950 pop.)</option>
            <option value="HIGH">High (600–950 pop.)</option>
            <option value="OPTIMAL">Optimal (&lt;600 pop.)</option>
          </select>
        </div>
      </header>

      {/* Summary Strip */}
      {data && (
        <section className="grid grid-cols-2 gap-4 lg:grid-cols-5">
          <SummaryCard
            label="Total ASHAs"
            value={data.summary.total_ashas}
            icon={<Users className="h-4 w-4 text-teal-600" />}
          />
          <SummaryCard
            label="Avg. Performance"
            value={`${data.summary.average_performance}%`}
            icon={<Award className="h-4 w-4 text-blue-600" />}
          />
          <SummaryCard
            label="Overloaded ASHAs"
            value={data.summary.overloaded_count}
            icon={<AlertTriangle className="h-4 w-4 text-amber-600" />}
          />
          <SummaryCard
            label="Severe Anaemia ANC"
            value={data.summary.total_severe_anaemia}
            icon={<HeartPulse className="h-4 w-4 text-rose-600" />}
          />
          <SummaryCard
            label="Pending Escalations"
            value={data.summary.total_pending_escalations}
            icon={<ShieldAlert className="h-4 w-4 text-rose-600" />}
          />
        </section>
      )}

      {isLoading ? (
        <div className="py-16 text-center text-sm text-slate-500">Building ASHA profiles from Neon PostgreSQL…</div>
      ) : filtered.length === 0 ? (
        <div className="rounded-2xl border border-slate-200 bg-white p-12 text-center text-sm text-slate-500">
          No ASHA workers matched your search criteria.
        </div>
      ) : (
        <section className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
          {filtered.map((p) => (
            <button
              key={p.asha_id}
              type="button"
              onClick={() => setSelected(p)}
              className="group flex flex-col justify-between rounded-2xl border border-slate-200/80 bg-white p-5 text-left shadow-card transition hover:-translate-y-0.5 hover:border-teal-300 hover:shadow-lg"
            >
              <div>
                <div className="flex items-start justify-between gap-2">
                  <div className="flex items-center gap-3">
                    <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-teal-500 to-blue-600 text-sm font-black text-white shadow-sm">
                      {p.asha_name
                        .split(' ')
                        .map((s) => s[0])
                        .join('')
                        .slice(0, 2)
                        .toUpperCase()}
                    </div>
                    <div>
                      <div className="text-sm font-extrabold text-slate-900 group-hover:text-teal-700">
                        {p.asha_name}
                      </div>
                      <div className="font-mono text-[11px] text-slate-500">
                        {p.asha_id} · {p.sub_centre}
                      </div>
                    </div>
                  </div>
                  <Badge variant={workloadBadge(p.catchment.workload_band)} size="sm">
                    {p.catchment.workload_band}
                  </Badge>
                </div>

                {/* Performance bar */}
                <div className="mt-4">
                  <div className="mb-1 flex items-center justify-between text-[11px] font-bold">
                    <span className="text-slate-500">IPHS Performance Score</span>
                    <span className="text-slate-900">{p.performance_score} / 100</span>
                  </div>
                  <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
                    <div
                      className={`h-full rounded-full ${
                        p.performance_score >= 75
                          ? 'bg-emerald-500'
                          : p.performance_score >= 55
                            ? 'bg-blue-500'
                            : 'bg-amber-500'
                      }`}
                      style={{ width: `${p.performance_score}%` }}
                    />
                  </div>
                </div>

                {/* Villages */}
                <div className="mt-3 flex flex-wrap gap-1.5">
                  {p.villages.map((v) => (
                    <span
                      key={v}
                      className="inline-flex items-center gap-1 rounded-full bg-slate-100 px-2.5 py-0.5 text-[10px] font-semibold text-slate-700"
                    >
                      <MapPin className="h-2.5 w-2.5 text-teal-600" />
                      {v}
                    </span>
                  ))}
                </div>

                {/* Core metrics grid */}
                <div className="mt-4 grid grid-cols-3 gap-2 text-center">
                  <div className="rounded-xl bg-slate-50 p-2">
                    <div className="text-xs font-black text-slate-900">{p.catchment.members}</div>
                    <div className="text-[10px] text-slate-500">Citizens</div>
                  </div>
                  <div className="rounded-xl bg-rose-50/70 p-2">
                    <div className="text-xs font-black text-rose-700">{p.mch.active_pregnancies}</div>
                    <div className="text-[10px] text-rose-600">ANC</div>
                  </div>
                  <div className="rounded-xl bg-indigo-50/70 p-2">
                    <div className="text-xs font-black text-indigo-700">{p.ncd.total_ncd}</div>
                    <div className="text-[10px] text-indigo-600">NCD</div>
                  </div>
                </div>
              </div>

              <div className="mt-4 flex items-center justify-between border-t border-slate-100 pt-3 text-[11px]">
                <span className="font-semibold text-slate-500">
                  {p.escalations.pending > 0 ? (
                    <span className="text-rose-600 font-bold">
                      {p.escalations.pending} pending escalation(s)
                    </span>
                  ) : (
                    <span className="inline-flex items-center gap-1 text-emerald-600 font-semibold">
                      <CheckCircle2 className="h-3 w-3" /> All clear
                    </span>
                  )}
                </span>
                <span className="font-bold text-teal-600">View Dossier →</span>
              </div>
            </button>
          ))}
        </section>
      )}

      {/* Full ASHA Dossier Modal */}
      <Modal
        isOpen={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected ? `${selected.asha_name} (${selected.asha_id})` : ''}
        subtitle={
          selected
            ? `${selected.sub_centre}${selected.parent_phc ? ` · ${selected.parent_phc}` : ''}`
            : ''
        }
        maxWidth="lg"
      >
        {selected && (
          <div className="space-y-5 text-xs">
            {/* Contact & Supervision */}
            <div className="grid gap-3 sm:grid-cols-2">
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
                <div className="text-[10px] font-bold uppercase tracking-wider text-slate-500">
                  Contact & Availability
                </div>
                <div className="mt-1.5 flex items-center gap-2 font-semibold text-slate-900">
                  <Phone className="h-3.5 w-3.5 text-teal-600" />
                  {selected.phone || 'Not recorded'}
                </div>
                <div className="mt-2 flex items-center gap-2">
                  <Badge variant="green" size="sm">
                    {selected.availability_status}
                  </Badge>
                  <Badge variant={workloadBadge(selected.catchment.workload_band)} size="sm">
                    {selected.catchment.workload_ratio_per_1000}x of 1,000 target
                  </Badge>
                </div>
              </div>
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
                <div className="text-[10px] font-bold uppercase tracking-wider text-slate-500">
                  Reporting ANM Supervisor
                </div>
                {selected.supervisor_anm ? (
                  <>
                    <div className="mt-1.5 flex items-center gap-2 font-semibold text-slate-900">
                      <UserCheck className="h-3.5 w-3.5 text-blue-600" />
                      {selected.supervisor_anm.name} ({selected.supervisor_anm.anm_id})
                    </div>
                    <div className="mt-1 text-slate-600">{selected.supervisor_anm.phone}</div>
                  </>
                ) : (
                  <div className="mt-1.5 text-amber-700 font-semibold">
                    No direct ANM assigned — check Neighbour Backup Centres
                  </div>
                )}
              </div>
            </div>

            {/* Clinical Metrics Breakdown */}
            <div className="grid gap-3 sm:grid-cols-3">
              <div className="rounded-xl border border-rose-100 bg-rose-50/50 p-3.5">
                <div className="text-[10px] font-bold uppercase text-rose-700">Maternal & Child</div>
                <ul className="mt-2 space-y-1 text-slate-700">
                  <li>Active ANC: <b>{selected.mch.active_pregnancies}</b></li>
                  <li>Hb Screened: <b>{selected.mch.hb_screened}</b></li>
                  <li>Anaemia (Hb&lt;11): <b>{selected.mch.anaemia_cases}</b></li>
                  <li>Severe Anaemia (Hb&lt;7): <b className="text-rose-700">{selected.mch.severe_anaemia_cases}</b></li>
                  <li>SAM / MAM: <b>{selected.mch.sam_cases} / {selected.mch.mam_cases}</b></li>
                  <li>Immunized Records: <b>{selected.mch.immunized_children}</b></li>
                </ul>
              </div>
              <div className="rounded-xl border border-indigo-100 bg-indigo-50/50 p-3.5">
                <div className="text-[10px] font-bold uppercase text-indigo-700">NCD Screening</div>
                <ul className="mt-2 space-y-1 text-slate-700">
                  <li>Hypertension (HTN): <b>{selected.ncd.htn_cases}</b></li>
                  <li>Diabetes (DM): <b>{selected.ncd.dm_cases}</b></li>
                  <li>Comorbid HTN+DM: <b>{selected.ncd.htn_dm_comorbid}</b></li>
                  <li>Uncontrolled BP: <b className="text-amber-700">{selected.ncd.uncontrolled_bp}</b></li>
                  <li>Uncontrolled RBS: <b className="text-amber-700">{selected.ncd.uncontrolled_rbs}</b></li>
                </ul>
              </div>
              <div className="rounded-xl border border-amber-100 bg-amber-50/50 p-3.5">
                <div className="text-[10px] font-bold uppercase text-amber-700">Escalations & Catchment</div>
                <ul className="mt-2 space-y-1 text-slate-700">
                  <li>Households: <b>{selected.catchment.households}</b></li>
                  <li>Total Citizens: <b>{selected.catchment.members}</b></li>
                  <li>Total Escalations: <b>{selected.escalations.total}</b></li>
                  <li>Pending Triage: <b className="text-rose-700">{selected.escalations.pending}</b></li>
                  <li>108 Critical: <b>{selected.escalations.critical_108}</b></li>
                  <li>Resolved: <b className="text-emerald-700">{selected.escalations.resolved}</b></li>
                </ul>
              </div>
            </div>

            {/* Recommended Actions */}
            <div className="rounded-xl border border-teal-200 bg-teal-50/60 p-3.5">
              <div className="text-[10px] font-bold uppercase tracking-wider text-teal-800">
                Recommended Priority Actions
              </div>
              <ul className="mt-1.5 list-disc space-y-1 pl-4 text-slate-800">
                {selected.recommended_actions.map((a) => (
                  <li key={a}>{a}</li>
                ))}
              </ul>
            </div>

            {/* Recent Danger Escalations */}
            {selected.escalations.recent.length > 0 && (
              <div>
                <div className="mb-2 text-[10px] font-bold uppercase tracking-wider text-slate-500">
                  Recent Danger Escalations
                </div>
                <div className="space-y-2">
                  {selected.escalations.recent.map((esc) => (
                    <div
                      key={esc.id}
                      className="flex items-start justify-between gap-3 rounded-lg border border-slate-200 bg-white p-2.5"
                    >
                      <div>
                        <div className="font-bold text-slate-900">
                          {esc.patient_name} · {esc.village}
                        </div>
                        <div className="text-slate-600">{esc.danger_signs}</div>
                      </div>
                      <Badge
                        variant={esc.status === 'PENDING_TRIAGE' ? 'rose' : esc.status === 'RESOLVED' ? 'green' : 'amber'}
                        size="sm"
                      >
                        {esc.status}
                      </Badge>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* Upcoming Schedules */}
            {selected.upcoming_schedules.length > 0 && (
              <div>
                <div className="mb-2 flex items-center gap-1.5 text-[10px] font-bold uppercase tracking-wider text-slate-500">
                  <CalendarDays className="h-3.5 w-3.5" /> Upcoming Synced Duties
                </div>
                <div className="space-y-1.5">
                  {selected.upcoming_schedules.map((s) => (
                    <div
                      key={s.id}
                      className="flex items-center justify-between rounded-lg bg-slate-50 px-3 py-2"
                    >
                      <span className="font-semibold text-slate-800">{s.title}</span>
                      <span className="font-mono text-slate-500">{s.date}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
};

const SummaryCard: React.FC<{ label: string; value: string | number; icon: React.ReactNode }> = ({
  label,
  value,
  icon,
}) => (
  <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-card">
    <div className="flex items-center justify-between text-[11px] font-bold uppercase tracking-wider text-slate-500">
      <span>{label}</span>
      {icon}
    </div>
    <div className="mt-2 text-2xl font-black text-slate-900">{value}</div>
  </div>
);
