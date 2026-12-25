import React, { useState, useEffect, useCallback } from 'react';
import {
  Activity,
  AlertCircle,
  ArrowRight,
  Baby,
  CalendarDays,
  CheckCircle2,
  ClipboardList,
  Clock,
  HeartPulse,
  MapPin,
  Package,
  Phone,
  Plus,
  RefreshCw,
  Stethoscope,
  Tent,
  Users,
} from 'lucide-react';
import { Link } from 'react-router-dom';
import { Button } from '../components/ui/Button';
import { useAuth } from '../context/AuthContext';
import { api, getErrorMessage } from '../lib/api';
import { useToast } from '../components/ui/Toast';
import { DashboardStats, NetworkHierarchyResponse } from '../types';

export const DashboardOverview: React.FC = () => {
  const { facility, username } = useAuth();
  const { error: toastError } = useToast();

  const [stats, setStats] = useState<DashboardStats | null>(null);
  const [network, setNetwork] = useState<NetworkHierarchyResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  const loadData = useCallback(async () => {
    setIsLoading(true);
    try {
      const [dashStats, netData] = await Promise.all([
        api.getDashboardStats(),
        api.getNetworkHierarchy().catch(() => null),
      ]);
      setStats(dashStats);
      setNetwork(netData);
    } catch (error: unknown) {
      toastError(getErrorMessage(error, 'Could not load health summary'));
    } finally {
      setIsLoading(false);
    }
  }, [toastError]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const hour = new Date().getHours();
  const greeting = hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening';

  const netSum = network?.summary;
  const kpis = stats?.kpis;

  const urgentVillages = (network?.sub_centres || [])
    .flatMap((sc) =>
      sc.villages
        .filter((v) => v.camp_prediction.camp_needed === 'YES')
        .map((v) => ({ scName: sc.name, scCode: sc.sc_code, v })),
    )
    .sort((a, b) => b.v.camp_prediction.risk_score_pct - a.v.camp_prediction.risk_score_pct)
    .slice(0, 3);

  const gapVillages = (network?.sub_centres || []).flatMap((sc) =>
    sc.villages
      .filter((v) => v.coverage.has_coverage_gap)
      .map((v) => ({ scName: sc.name, v })),
  );

  return (
    <div className="mx-auto max-w-6xl space-y-6 pb-8">
      {/* Calm Greeting Header */}
      <section className="surface-card flex flex-col gap-4 p-5 sm:flex-row sm:items-center sm:justify-between sm:p-6">
        <div className="space-y-1.5">
          <div className="inline-flex items-center gap-2 rounded-[8px] bg-[var(--accent-soft)] px-3 py-1 text-[13px] font-semibold text-primary">
            <CheckCircle2 className="h-4 w-4" strokeWidth={2} />
            {facility?.name || 'ArogyaSathi Health Centre'}
          </div>
          <h1 className="font-serif text-[28px] font-semibold text-ink">
            {greeting}, {username.split('@')[0] || 'Health Team'}
          </h1>
          <p className="max-w-xl text-base text-muted">
            See which villages need a doctor camp, check mothers &amp; children, and find backup nurses — all in one easy place.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          <Button
            variant="outline"
            onClick={() => void loadData()}
            disabled={isLoading}
            icon={<RefreshCw className={`h-5 w-5 ${isLoading ? 'animate-spin' : ''}`} strokeWidth={2} />}
          >
            Refresh
          </Button>
          <Link
            to="/app/network"
            className="inline-flex min-h-[48px] items-center justify-center gap-2 rounded-[8px] bg-[var(--accent)] px-5 py-2.5 text-sm font-semibold text-[var(--accent-text)] transition-colors hover:bg-[var(--accent-hover)]"
          >
            <Tent className="h-5 w-5" strokeWidth={2} />
            Check Camps
          </Link>
        </div>
      </section>

      {/* Status Cards: Urgent / Due / Done — Always with Icon & Label */}
      <section aria-label="Today's status" className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <Link
          to="/app/network"
          className="surface-card block p-5 transition-colors hover:border-[var(--status-urgent-border)]"
        >
          <div className="flex items-center justify-between gap-2">
            <span className="status-urgent inline-flex items-center gap-1.5 rounded-[8px] px-3 py-1 text-[13px] font-semibold">
              <AlertCircle className="h-4 w-4" strokeWidth={2} /> Urgent
            </span>
            <Tent className="h-6 w-6 text-[var(--status-urgent-text)]" strokeWidth={2} />
          </div>
          <div className="mt-4 font-serif text-[28px] font-semibold text-ink">
            {netSum ? `${netSum.camp_needed_villages} Villages` : '—'}
          </div>
          <p className="mt-1 text-sm text-muted">Need a Health Camp Soon (YES)</p>
          <div className="mt-3 inline-flex items-center gap-1.5 text-sm font-semibold text-primary">
            See village list <ArrowRight className="h-4 w-4" strokeWidth={2} />
          </div>
        </Link>

        <Link
          to="/app/network"
          className="surface-card block p-5 transition-colors hover:border-[var(--status-due-border)]"
        >
          <div className="flex items-center justify-between gap-2">
            {(netSum?.coverage_gap_villages ?? 0) > 0 ? (
              <span className="status-due inline-flex items-center gap-1.5 rounded-[8px] px-3 py-1 text-[13px] font-semibold">
                <Clock className="h-4 w-4" strokeWidth={2} /> Needs Nurse
              </span>
            ) : (
              <span className="status-done inline-flex items-center gap-1.5 rounded-[8px] px-3 py-1 text-[13px] font-semibold">
                <CheckCircle2 className="h-4 w-4" strokeWidth={2} /> All Covered
              </span>
            )}
            <Stethoscope className="h-6 w-6 text-primary" strokeWidth={2} />
          </div>
          <div className="mt-4 font-serif text-[28px] font-semibold text-ink">
            {netSum ? `${netSum.coverage_gap_villages} Village` : '—'}
          </div>
          <p className="mt-1 text-sm text-muted">
            {(netSum?.coverage_gap_villages ?? 0) > 0
              ? 'Missing nurse — backup centre ready'
              : 'Every village has nurse & ASHA'}
          </p>
          <div className="mt-3 inline-flex items-center gap-1.5 text-sm font-semibold text-primary">
            See backup nurse <ArrowRight className="h-4 w-4" strokeWidth={2} />
          </div>
        </Link>

        <Link
          to="/app/calendar"
          className="surface-card block p-5 transition-colors hover:border-[var(--status-done-border)]"
        >
          <div className="flex items-center justify-between gap-2">
            <span className="status-done inline-flex items-center gap-1.5 rounded-[8px] px-3 py-1 text-[13px] font-semibold">
              <CheckCircle2 className="h-4 w-4" strokeWidth={2} /> Scheduled
            </span>
            <CalendarDays className="h-6 w-6 text-[var(--status-done-text)]" strokeWidth={2} />
          </div>
          <div className="mt-4 font-serif text-[28px] font-semibold text-ink">
            {netSum ? `${netSum.total_camps} Camps` : '—'}
          </div>
          <p className="mt-1 text-sm text-muted">Planned &amp; Completed Health Camps</p>
          <div className="mt-3 inline-flex items-center gap-1.5 text-sm font-semibold text-primary">
            Open calendar <ArrowRight className="h-4 w-4" strokeWidth={2} />
          </div>
        </Link>
      </section>

      {/* Quick Actions */}
      <section className="space-y-3">
        <h2 className="font-serif text-[22px] font-semibold text-ink">What do you want to do?</h2>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
          {[
            { label: 'Add Patient Checkup', sub: 'New health record', to: '/app/registers', icon: Plus },
            { label: 'Mothers & Babies', sub: 'Check ANC & vaccines', to: '/app/registers', icon: Baby },
            { label: 'Check Medicines', sub: 'Stock & vaccines', to: '/app/inventory', icon: Package },
            { label: 'Call Staff / Team', sub: 'Doctors, ANMs, ASHAs', to: '/app/network', icon: Phone },
          ].map((action) => (
            <Link
              key={action.label}
              to={action.to}
              className="surface-card flex min-h-[120px] flex-col items-start justify-between gap-3 p-4 transition-colors hover:border-[var(--accent)]"
            >
              <div className="rounded-[8px] bg-[var(--accent-soft)] p-2.5 text-primary">
                <action.icon className="h-6 w-6" strokeWidth={2} />
              </div>
              <div>
                <div className="text-[15px] font-semibold leading-snug text-ink">{action.label}</div>
                <div className="text-[13px] text-muted">{action.sub}</div>
              </div>
            </Link>
          ))}
        </div>
      </section>

      {/* Simple Numbers Overview */}
      <section className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        {[
          {
            label: 'Total People',
            value: (netSum ? netSum.total_villages : kpis?.total_villages ?? 0) + ' Villages',
            sub: `${(kpis?.catchment_population ?? 0).toLocaleString()} citizens`,
            icon: MapPin,
          },
          {
            label: 'Pregnant Mothers',
            value: (kpis?.anc_records ?? 0).toLocaleString(),
            sub: 'Active ANC care',
            icon: HeartPulse,
          },
          {
            label: 'BP & Sugar Patients',
            value: (kpis?.ncd_records ?? 0).toLocaleString(),
            sub: 'Need regular checkup',
            icon: Activity,
          },
          {
            label: 'Health Workers',
            value: `${netSum?.total_doctors ?? 3} Doc · ${netSum?.total_anms ?? 13} ANM · ${netSum?.total_ashas ?? 38} ASHA`,
            sub: 'Across all centres',
            icon: Stethoscope,
          },
        ].map((item) => (
          <div key={item.label} className="surface-card p-4">
            <div className="inline-flex rounded-[8px] bg-[var(--surface-subtle)] p-2 text-primary">
              <item.icon className="h-[22px] w-[22px]" strokeWidth={2} />
            </div>
            <div className="mt-3 text-[18px] font-semibold leading-snug text-ink">{item.value}</div>
            <div className="text-sm font-medium text-ink">{item.label}</div>
            <div className="text-[13px] text-muted">{item.sub}</div>
          </div>
        ))}
      </section>

      {/* Urgent Villages & Backup Nurse Help */}
      <section className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <div className="surface-card p-5">
          <div className="mb-4 flex items-center justify-between gap-2">
            <div>
              <h2 className="font-serif text-[20px] font-semibold text-ink">
                Top Villages Needing a Camp
              </h2>
              <p className="text-sm text-muted">Smart check from live health records</p>
            </div>
            <Link to="/app/network" className="text-sm font-semibold text-primary underline">
              View all
            </Link>
          </div>

          <div className="space-y-3">
            {urgentVillages.length === 0 ? (
              <div className="status-done rounded-[12px] p-4 text-sm font-medium">
                All villages look safe right now! No urgent camp needed.
              </div>
            ) : (
              urgentVillages.map(({ scName, v }) => (
                <div
                  key={v.id}
                  className="flex flex-col gap-3 rounded-[12px] border border-[var(--status-urgent-border)] bg-[var(--status-urgent-bg)] p-4 sm:flex-row sm:items-center sm:justify-between"
                >
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-base font-semibold text-ink">{v.name}</span>
                      <span className="status-urgent inline-flex items-center gap-1 rounded-[8px] px-2.5 py-0.5 text-[12px] font-semibold">
                        <AlertCircle className="h-3.5 w-3.5" strokeWidth={2} />
                        YES — Camp Needed
                      </span>
                    </div>
                    <p className="mt-1 text-sm text-muted">
                      {scName} · {v.camp_prediction.reasons.slice(0, 2).join(' · ')}
                    </p>
                  </div>
                  <Link
                    to="/app/network"
                    className="inline-flex min-h-[44px] shrink-0 items-center justify-center rounded-[8px] border border-line bg-surface px-4 text-sm font-semibold text-ink hover:border-[var(--accent)]"
                  >
                    Plan Camp
                  </Link>
                </div>
              ))
            )}
          </div>
        </div>

        <div className="surface-card p-5">
          <div className="mb-4 flex items-center justify-between gap-2">
            <div>
              <h2 className="font-serif text-[20px] font-semibold text-ink">Backup Nurse Help</h2>
              <p className="text-sm text-muted">
                When a village nurse is on leave, call the nearest centre
              </p>
            </div>
            <Link to="/app/network" className="text-sm font-semibold text-primary underline">
              Open centres
            </Link>
          </div>

          {gapVillages.length === 0 ? (
            <div className="status-done flex items-center gap-3 rounded-[12px] p-4 text-sm font-medium">
              <CheckCircle2 className="h-5 w-5 shrink-0" strokeWidth={2} />
              Every village currently has an available nurse (ANM) and ASHA worker.
            </div>
          ) : (
            <div className="space-y-3">
              {gapVillages.slice(0, 2).map(({ scName, v }) => {
                const nearest = v.coverage.neighbour_centres[0];
                return (
                  <div
                    key={v.id}
                    className="status-due space-y-2 rounded-[12px] p-4"
                  >
                    <div className="flex items-center gap-2 text-sm font-semibold">
                      <Clock className="h-5 w-5 shrink-0" strokeWidth={2} />
                      {v.name} ({scName}) — Nurse on Leave
                    </div>
                    {nearest && (
                      <div className="rounded-[8px] border border-line bg-surface p-3 text-sm text-ink">
                        <div className="font-semibold">
                          Nearest Help: {nearest.sc_name} ({nearest.distance_km} km away)
                        </div>
                        {nearest.available_anms[0] && (
                          <div className="mt-1 flex items-center gap-1.5 font-medium text-[var(--status-done-text)]">
                            <Phone className="h-4 w-4" strokeWidth={2} />
                            {nearest.available_anms[0].full_name}: {nearest.available_anms[0].phone}
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}

          <div className="mt-4 flex flex-wrap gap-2 border-t border-line pt-4">
            <Link
              to="/app/registers"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-[8px] border border-line bg-[var(--surface-subtle)] px-3.5 text-sm font-medium text-ink hover:border-[var(--accent)]"
            >
              <ClipboardList className="h-4 w-4" strokeWidth={2} /> Health Records
            </Link>
            <Link
              to="/app/staff"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-[8px] border border-line bg-[var(--surface-subtle)] px-3.5 text-sm font-medium text-ink hover:border-[var(--accent)]"
            >
              <Users className="h-4 w-4" strokeWidth={2} /> All Staff
            </Link>
            <Link
              to="/app/reports"
              className="inline-flex min-h-[44px] items-center gap-2 rounded-[8px] border border-line bg-[var(--surface-subtle)] px-3.5 text-sm font-medium text-ink hover:border-[var(--accent)]"
            >
              Reports
            </Link>
          </div>
        </div>
      </section>
    </div>
  );
};

export default DashboardOverview;
