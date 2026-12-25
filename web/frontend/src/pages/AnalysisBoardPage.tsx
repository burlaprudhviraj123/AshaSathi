import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  ArrowRight,
  Building2,
  CalendarDays,
  CheckCircle2,
  ClipboardCheck,
  HeartPulse,
  Package,
  RefreshCw,
  ShieldAlert,
  Stethoscope,
  Tent,
  Users,
} from 'lucide-react';
import { api } from '../lib/api';
import { AnalysisBoardResponse } from '../types';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { useToast } from '../components/ui/Toast';

export const AnalysisBoardPage: React.FC = () => {
  const { error: toastError } = useToast();
  const [data, setData] = useState<AnalysisBoardResponse | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  const loadBoard = useCallback(async () => {
    setIsLoading(true);
    setLoadError(null);
    try {
      setData(await api.getAnalysisBoard());
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Unable to load analysis board';
      setLoadError(msg);
      toastError(msg);
    } finally {
      setIsLoading(false);
    }
  }, [toastError]);

  useEffect(() => {
    loadBoard();
  }, [loadBoard]);

  if (isLoading && !data) {
    return (
      <div className="mx-auto max-w-7xl py-16 text-center text-sm text-slate-500">
        Loading live Neon PostgreSQL analytics…
      </div>
    );
  }

  if (!data) {
    return (
      <div className="mx-auto max-w-4xl rounded-2xl border border-rose-200 bg-rose-50 p-8 text-center">
        <p className="text-sm font-semibold text-rose-700">
          Could not load analysis board{loadError ? `: ${loadError}` : '.'}
        </p>
        <Button className="mt-4" onClick={loadBoard}>
          Retry
        </Button>
      </div>
    );
  }

  const isPhc = data.portal_level === 'PHC';
  const k = data.kpis;
  const maxDisease = Math.max(...data.disease_distribution.map((d) => d.count), 1);
  const totalEsc = Math.max(
    data.escalation_pipeline.reduce((acc, row) => acc + row.count, 0),
    1,
  );

  return (
    <div className="mx-auto max-w-7xl space-y-6">
      {/* Executive / Operational Role Header */}
      <section
        className={`relative overflow-hidden rounded-3xl p-6 text-white shadow-xl sm:p-8 ${
          isPhc
            ? 'bg-gradient-to-br from-slate-950 via-blue-950 to-indigo-900'
            : 'bg-gradient-to-br from-slate-950 via-teal-950 to-emerald-900'
        }`}
      >
        <div className="relative z-10 flex flex-col justify-between gap-4 lg:flex-row lg:items-center">
          <div>
            <div className="mb-2 inline-flex items-center gap-2 rounded-full bg-white/10 px-3 py-1 text-[11px] font-bold uppercase tracking-widest text-blue-100 backdrop-blur">
              <Building2 className="h-3.5 w-3.5" />
              {isPhc
                ? 'PHC Portal · Supervisory & Resource Hub'
                : 'Sub-Centre Portal · Frontline HWC Operations'}
            </div>
            <h1 className="text-2xl font-black tracking-tight sm:text-3xl">
              {data.facility.name} — Analysis Board
            </h1>
            <p className="mt-1.5 max-w-2xl text-sm text-slate-200/90">
              {isPhc
                ? `Live IPHS 2022 command center across ${k.subcentres_count} connected Sub-Centre(s), ${k.villages_count} villages, and ${(k.population || 0).toLocaleString()} citizens from Neon PostgreSQL.`
                : `Operational HWC dashboard covering ${k.villages_count} village(s), ${k.asha_count} ASHA worker(s), and ${(k.population || 0).toLocaleString()} citizens — synced with your parent PHC.`}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2.5">
            <Button
              variant="outline"
              onClick={loadBoard}
              isLoading={isLoading}
              icon={<RefreshCw className="h-4 w-4" />}
              className="border-white/25 bg-white/10 text-white hover:bg-white/20"
            >
              Sync DB
            </Button>
            <Link
              to="/app/calendar"
              className="inline-flex items-center gap-2 rounded-xl bg-white px-4 py-2.5 text-xs font-bold text-slate-900 shadow-sm transition hover:bg-slate-100"
            >
              <CalendarDays className="h-4 w-4 text-blue-600" />
              Synced Calendar
            </Link>
          </div>
        </div>

        {/* Connected hierarchy pills */}
        <div className="relative z-10 mt-5 flex flex-wrap items-center gap-2 border-t border-white/10 pt-4 text-[11px]">
          <span className="font-bold uppercase tracking-wider text-slate-300">
            Connected Hierarchy:
          </span>
          {data.connected_hierarchy.map((f) => (
            <span
              key={f.id}
              className={`rounded-full px-2.5 py-0.5 font-semibold ${
                f.facility_type === 'PHC'
                  ? 'bg-blue-500/25 text-blue-100 ring-1 ring-blue-300/30'
                  : 'bg-teal-500/20 text-teal-100 ring-1 ring-teal-300/25'
              }`}
            >
              {f.facility_type === 'PHC' ? 'PHC' : 'SC'}: {f.name}
            </span>
          ))}
        </div>
      </section>

      {/* Primary KPI Strip */}
      <section className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <KpiCard
          label="Catchment Population"
          value={(k.population || 0).toLocaleString()}
          sub={`${(k.households || 0).toLocaleString()} households · ${k.villages_count} villages`}
          icon={<Users className="h-5 w-5 text-blue-600" />}
          accent="bg-blue-50"
        />
        <KpiCard
          label="High-Risk & Active ANC"
          value={`${k.pregnancies || 0}`}
          sub={`${k.anaemia_cases || 0} anaemic · ${k.severe_anaemia_cases || 0} severe (Hb<7)`}
          icon={<HeartPulse className="h-5 w-5 text-rose-600" />}
          accent="bg-rose-50"
          alert={k.severe_anaemia_cases > 0}
        />
        <KpiCard
          label="NCD & Chronic Burden"
          value={`${k.total_ncd || 0}`}
          sub={`HTN: ${k.htn_cases || 0} · DM: ${k.dm_cases || 0}`}
          icon={<Activity className="h-5 w-5 text-indigo-600" />}
          accent="bg-indigo-50"
        />
        <KpiCard
          label="Pending Escalations"
          value={`${k.pending_escalations || 0}`}
          sub={`${k.critical_108_count || 0} critical 108 · ${k.total_escalations || 0} total`}
          icon={<ShieldAlert className="h-5 w-5 text-amber-600" />}
          accent="bg-amber-50"
          alert={k.pending_escalations > 0}
        />
      </section>

      {/* Secondary Workforce / Inventory / Camps KPI Strip */}
      <section className="grid grid-cols-2 gap-4 lg:grid-cols-5">
        <MiniStat label="ASHAs Active" value={k.asha_count} to="/app/asha-profiler" />
        <MiniStat
          label="ANMs (On Leave)"
          value={`${k.anm_count} (${k.anm_on_leave_count})`}
          to="/app/network"
          warn={k.anm_on_leave_count > 0}
        />
        <MiniStat label="PHC Doctors" value={k.doctor_count} to="/app/staff" />
        <MiniStat
          label="Low-Stock Items"
          value={`${k.low_stock_count}/${k.total_inventory_items}`}
          to="/app/inventory"
          warn={k.low_stock_count > 0}
        />
        <MiniStat
          label="Camps (Plan / Done)"
          value={`${k.planned_camps} / ${k.completed_camps}`}
          to="/app/network"
        />
      </section>

      {/* IPHS 2022 Actionable Task Checklist */}
      {data.iphs_tasks.length > 0 && (
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="flex items-center gap-2 text-base font-extrabold text-slate-900">
                <ClipboardCheck className="h-5 w-5 text-blue-600" />
                IPHS 2022 Actionable Priority Tasks
              </h2>
              <p className="mt-0.5 text-xs text-slate-500">
                Detected automatically from live Neon database alerts, stockouts, leave gaps & reports.
              </p>
            </div>
            <Badge variant="amber">{data.iphs_tasks.length} open actions</Badge>
          </div>
          <div className="grid gap-3 md:grid-cols-2">
            {data.iphs_tasks.map((task) => (
              <div
                key={task.id}
                className="flex flex-col justify-between gap-3 rounded-xl border border-slate-200/70 bg-slate-50/70 p-4 transition hover:border-blue-200 hover:bg-blue-50/30"
              >
                <div>
                  <div className="flex items-center gap-2">
                    <Badge variant={task.priority === 'HIGH' ? 'rose' : 'amber'} size="sm">
                      {task.priority}
                    </Badge>
                    <span className="text-[11px] font-bold uppercase tracking-wider text-slate-500">
                      {task.category}
                    </span>
                  </div>
                  <h3 className="mt-2 text-sm font-bold text-slate-900">{task.title}</h3>
                  <p className="mt-1 text-xs text-slate-600">{task.detail}</p>
                </div>
                <Link
                  to={task.to}
                  className="inline-flex w-fit items-center gap-1.5 text-xs font-bold text-blue-600 hover:text-blue-800"
                >
                  {task.action_label} <ArrowRight className="h-3.5 w-3.5" />
                </Link>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Charts Row: Disease Distribution + Escalation Pipeline */}
      <section className="grid gap-5 lg:grid-cols-2">
        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-extrabold text-slate-900">Disease Burden Distribution</h2>
              <p className="text-xs text-slate-500">Aggregated from 17,283 members & 96 escalations</p>
            </div>
            <Link
              to="/app/disease-report"
              className="text-xs font-bold text-blue-600 hover:text-blue-800"
            >
              Full report →
            </Link>
          </div>
          <div className="space-y-3.5">
            {data.disease_distribution.map((item) => {
              const pct = Math.max(4, Math.round((item.count / maxDisease) * 100));
              return (
                <div key={item.label}>
                  <div className="mb-1 flex items-center justify-between text-xs font-semibold">
                    <span className="text-slate-700">{item.label}</span>
                    <span className="font-mono font-bold text-slate-900">{item.count}</span>
                  </div>
                  <div className="h-3 w-full overflow-hidden rounded-full bg-slate-100">
                    <div
                      className="h-full rounded-full transition-all duration-500"
                      style={{ width: `${pct}%`, backgroundColor: item.color }}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <div className="mb-4 flex items-center justify-between">
            <div>
              <h2 className="text-base font-extrabold text-slate-900">Emergency Escalation Pipeline</h2>
              <p className="text-xs text-slate-500">108 referrals & triage resolution status</p>
            </div>
            <Badge variant="blue">{k.total_escalations} total</Badge>
          </div>
          {/* Stacked horizontal summary bar */}
          <div className="mb-5 flex h-5 w-full overflow-hidden rounded-full bg-slate-100">
            {data.escalation_pipeline.map((seg) =>
              seg.count > 0 ? (
                <div
                  key={seg.status}
                  style={{ width: `${(seg.count / totalEsc) * 100}%`, backgroundColor: seg.color }}
                  title={`${seg.label}: ${seg.count}`}
                />
              ) : null,
            )}
          </div>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
            {data.escalation_pipeline.map((seg) => (
              <div
                key={seg.status}
                className="rounded-xl border border-slate-100 bg-slate-50/70 p-3"
              >
                <div className="flex items-center gap-2 text-[11px] font-semibold text-slate-600">
                  <span
                    className="h-2.5 w-2.5 rounded-full"
                    style={{ backgroundColor: seg.color }}
                  />
                  {seg.label}
                </div>
                <div className="mt-1 text-xl font-black text-slate-900">{seg.count}</div>
                <div className="text-[10px] text-slate-500">
                  {Math.round((seg.count / totalEsc) * 100)}% of total
                </div>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Sub-Centre Comparison Scorecard (PHC Hub) */}
      <section className="rounded-2xl border border-slate-200/80 bg-white shadow-card overflow-hidden">
        <div className="flex flex-col justify-between gap-2 border-b border-slate-100 p-5 sm:flex-row sm:items-center sm:px-6">
          <div>
            <h2 className="flex items-center gap-2 text-base font-extrabold text-slate-900">
              <Stethoscope className="h-5 w-5 text-teal-600" />
              {isPhc ? 'Connected Sub-Centres Scorecard' : 'Sub-Centre Performance Summary'}
            </h2>
            <p className="text-xs text-slate-500">
              Compare clinical burden, workforce readiness, escalations, and submitted returns.
            </p>
          </div>
          <Link to="/app/reports" className="text-xs font-bold text-blue-600 hover:text-blue-800">
            Reports & Returns →
          </Link>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-slate-50 text-[10px] font-bold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-5 py-3">Sub-Centre</th>
                <th className="px-3 py-3 text-right">Pop.</th>
                <th className="px-3 py-3 text-right">ASHAs / ANMs</th>
                <th className="px-3 py-3 text-right">ANC (Sev.)</th>
                <th className="px-3 py-3 text-right">NCD</th>
                <th className="px-3 py-3 text-right">SAM</th>
                <th className="px-3 py-3 text-right">Pending Esc.</th>
                <th className="px-3 py-3 text-right">Imm. %</th>
                <th className="px-3 py-3 text-center">Risk</th>
                <th className="px-5 py-3 text-center">Readiness</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {data.subcentre_comparison.map((sc) => (
                <tr key={sc.id} className="hover:bg-slate-50/80">
                  <td className="px-5 py-3.5">
                    <div className="font-bold text-slate-900">{sc.name}</div>
                    <div className="text-[11px] text-slate-500">
                      {sc.code} · {sc.villages_count} villages
                    </div>
                  </td>
                  <td className="px-3 py-3.5 text-right font-mono font-semibold text-slate-800">
                    {sc.population.toLocaleString()}
                  </td>
                  <td className="px-3 py-3.5 text-right">
                    <span className="font-semibold text-slate-800">
                      {sc.asha_count} / {sc.anm_count}
                    </span>
                    {sc.anm_on_leave > 0 && (
                      <div className="text-[10px] font-bold text-rose-600">
                        {sc.anm_on_leave} on leave
                      </div>
                    )}
                  </td>
                  <td className="px-3 py-3.5 text-right">
                    {sc.pregnancies}{' '}
                    <span className={sc.severe_anaemia > 0 ? 'font-bold text-rose-600' : 'text-slate-400'}>
                      ({sc.severe_anaemia})
                    </span>
                  </td>
                  <td className="px-3 py-3.5 text-right font-mono">{sc.total_ncd}</td>
                  <td className="px-3 py-3.5 text-right">
                    <span className={sc.sam_cases > 0 ? 'font-bold text-amber-600' : 'text-slate-500'}>
                      {sc.sam_cases}
                    </span>
                  </td>
                  <td className="px-3 py-3.5 text-right">
                    <span
                      className={
                        sc.pending_escalations > 0 ? 'font-bold text-rose-600' : 'text-slate-500'
                      }
                    >
                      {sc.pending_escalations}
                    </span>
                  </td>
                  <td className="px-3 py-3.5 text-right font-mono font-semibold text-teal-700">
                    {sc.immunization_coverage_pct}%
                  </td>
                  <td className="px-3 py-3.5 text-center">
                    <Badge
                      variant={sc.risk_score >= 45 ? 'rose' : sc.risk_score >= 22 ? 'amber' : 'green'}
                      size="sm"
                    >
                      {sc.risk_score}
                    </Badge>
                  </td>
                  <td className="px-5 py-3.5 text-center">
                    {sc.readiness === 'OPTIMAL' ? (
                      <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-1 text-[10px] font-bold text-emerald-700">
                        <CheckCircle2 className="h-3 w-3" /> Optimal
                      </span>
                    ) : (
                      <span className="inline-flex items-center gap-1 rounded-full bg-amber-50 px-2.5 py-1 text-[10px] font-bold text-amber-700">
                        <AlertTriangle className="h-3 w-3" /> Needs Attention
                      </span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* Bottom Row: Synced Calendar Strip + Low-Stock Drug Alerts */}
      <section className="grid gap-5 lg:grid-cols-2">
        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-extrabold text-slate-900">
              <Tent className="h-5 w-5 text-blue-600" />
              Upcoming Synced Calendar Events
            </h2>
            <Link to="/app/calendar" className="text-xs font-bold text-blue-600 hover:text-blue-800">
              Open Calendar →
            </Link>
          </div>
          {data.upcoming_synced_events.length === 0 ? (
            <p className="py-6 text-center text-xs text-slate-400">No upcoming events scheduled.</p>
          ) : (
            <div className="space-y-2.5">
              {data.upcoming_synced_events.map((ev) => (
                <div
                  key={ev.id}
                  className="flex items-center justify-between gap-3 rounded-xl border border-slate-100 bg-slate-50/70 p-3"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <Badge
                        variant={ev.source_level === 'PHC' ? 'blue' : ev.source_level === 'CAMP' ? 'amber' : 'teal'}
                        size="sm"
                      >
                        {ev.source_level}
                      </Badge>
                      <span className="truncate text-xs font-bold text-slate-900">{ev.title}</span>
                    </div>
                    <div className="mt-1 text-[11px] text-slate-500">
                      {ev.facility_name}
                      {ev.village_name ? ` · ${ev.village_name}` : ''}
                    </div>
                  </div>
                  <div className="shrink-0 text-right font-mono text-[11px] font-bold text-slate-700">
                    {ev.date}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base font-extrabold text-slate-900">
              <Package className="h-5 w-5 text-amber-600" />
              Essential Drug & Stockout Watch
            </h2>
            <Link to="/app/inventory" className="text-xs font-bold text-blue-600 hover:text-blue-800">
              Manage Stock →
            </Link>
          </div>
          {data.low_stock_alerts.length === 0 ? (
            <div className="rounded-xl bg-emerald-50 p-6 text-center text-xs font-semibold text-emerald-700">
              All essential medicines and cold-chain items are above reorder levels.
            </div>
          ) : (
            <div className="space-y-2.5">
              {data.low_stock_alerts.map((item) => (
                <div
                  key={item.item_code}
                  className="flex items-center justify-between gap-3 rounded-xl border border-amber-200/70 bg-amber-50/60 p-3"
                >
                  <div>
                    <div className="text-xs font-bold text-slate-900">{item.name}</div>
                    <div className="text-[11px] text-slate-500">
                      {item.item_code} · {item.category} · {item.facility__name}
                    </div>
                  </div>
                  <div className="text-right">
                    <div className="text-sm font-black text-rose-600">
                      {item.quantity} {item.unit}
                    </div>
                    <div className="text-[10px] font-semibold text-slate-500">
                      Min: {item.reorder_level}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </section>
    </div>
  );
};

const KpiCard: React.FC<{
  label: string;
  value: string;
  sub: string;
  icon: React.ReactNode;
  accent: string;
  alert?: boolean;
}> = ({ label, value, sub, icon, accent, alert }) => (
  <div
    className={`rounded-2xl border bg-white p-5 shadow-card ${
      alert ? 'border-rose-200 ring-1 ring-rose-100' : 'border-slate-200/80'
    }`}
  >
    <div className="flex items-center justify-between">
      <span className="text-[11px] font-bold uppercase tracking-wider text-slate-500">{label}</span>
      <span className={`rounded-xl p-2 ${accent}`}>{icon}</span>
    </div>
    <div className="mt-3 text-3xl font-black tracking-tight text-slate-900">{value}</div>
    <div className="mt-1 text-xs text-slate-500">{sub}</div>
  </div>
);

const MiniStat: React.FC<{ label: string; value: string | number; to: string; warn?: boolean }> = ({
  label,
  value,
  to,
  warn,
}) => (
  <Link
    to={to}
    className={`rounded-xl border bg-white px-4 py-3 shadow-xs transition hover:-translate-y-0.5 hover:shadow-md ${
      warn ? 'border-amber-200 bg-amber-50/30' : 'border-slate-200/80'
    }`}
  >
    <div className="text-[10px] font-bold uppercase tracking-wider text-slate-500">{label}</div>
    <div className={`mt-1 text-lg font-black ${warn ? 'text-amber-700' : 'text-slate-900'}`}>
      {value}
    </div>
  </Link>
);
