import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Download,
  FileSpreadsheet,
  Printer,
  Search,
  Send,
  ShieldAlert,
} from 'lucide-react';
import { api } from '../lib/api';
import { VillageDiseaseReportResponse, VillageDiseaseRow } from '../types';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Modal } from '../components/ui/Modal';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../components/ui/Toast';

export const VillageDiseaseReportPage: React.FC = () => {
  const { facility } = useAuth();
  const { success, error: toastError } = useToast();
  const [data, setData] = useState<VillageDiseaseReportResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [riskFilter, setRiskFilter] = useState('ALL');
  const [selected, setSelected] = useState<VillageDiseaseRow | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const loadReport = useCallback(async () => {
    setIsLoading(true);
    try {
      setData(await api.getVillageDiseaseReport());
    } catch (err) {
      toastError(err instanceof Error ? err.message : 'Unable to load village disease report');
    } finally {
      setIsLoading(false);
    }
  }, [toastError]);

  useEffect(() => {
    loadReport();
  }, [loadReport]);

  const filtered = useMemo(() => {
    if (!data) return [];
    const q = search.trim().toLowerCase();
    return data.results.filter((r) => {
      if (riskFilter !== 'ALL' && r.risk_level !== riskFilter) return false;
      if (!q) return true;
      return r.village.toLowerCase().includes(q) || r.sub_centre.toLowerCase().includes(q);
    });
  }, [data, search, riskFilter]);

  const handleSubmitToPhc = async () => {
    if (!data) return;
    setIsSubmitting(true);
    try {
      const today = new Date().toISOString().slice(0, 10);
      const start = new Date(Date.now() - 30 * 86400000).toISOString().slice(0, 10);
      await api.createReport({
        title: `Village Disease Report — ${data.facility.name} (${today})`,
        report_type: 'VILLAGE_DISEASE',
        period_start: start,
        period_end: today,
        notes: `Submitted automatically from Village Disease Analytics (${data.results.length} villages).`,
      });
      success(
        facility?.facility_type === 'SUBCENTRE'
          ? 'Disease report submitted to parent PHC!'
          : 'Disease report archived & published.',
      );
    } catch (err) {
      toastError(err instanceof Error ? err.message : 'Unable to submit report');
    } finally {
      setIsSubmitting(false);
    }
  };

  const maxDisease = data ? Math.max(...data.disease_summary.map((d) => d.count), 1) : 1;

  return (
    <div className="mx-auto max-w-7xl space-y-6">
      <header className="flex flex-col justify-between gap-4 border-b border-slate-200/80 pb-5 sm:flex-row sm:items-end print:border-0">
        <div>
          <div className="mb-1 text-xs font-bold uppercase tracking-widest text-rose-600">
            Epidemiological & IDSP Surveillance
          </div>
          <h1 className="text-2xl font-extrabold tracking-tight text-slate-900">
            Village Disease & Health Report
          </h1>
          <p className="mt-1 text-sm text-slate-500">
            Village-level morbidity breakdown across NCDs (HTN, DM), maternal anaemia, child malnutrition (SAM/MAM), diarrhoea & neonatal danger signs.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2 print:hidden">
          <a
            href={`/api/portal/village-disease-report/?format=csv${riskFilter !== 'ALL' ? `&risk=${riskFilter}` : ''}`}
            className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-xs font-bold text-slate-700 hover:bg-slate-50"
          >
            <Download className="h-3.5 w-3.5" /> Export CSV
          </a>
          <Button
            variant="outline"
            icon={<Printer className="h-3.5 w-3.5" />}
            onClick={() => window.print()}
          >
            Print
          </Button>
          <Button
            variant="primary"
            icon={<Send className="h-3.5 w-3.5" />}
            isLoading={isSubmitting}
            onClick={handleSubmitToPhc}
          >
            {facility?.facility_type === 'SUBCENTRE' ? 'Submit to PHC' : 'Save Snapshot'}
          </Button>
        </div>
      </header>

      {/* Disease Summary Chart */}
      {data && (
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-card sm:p-6">
          <h2 className="mb-4 flex items-center gap-2 text-sm font-extrabold text-slate-900">
            <FileSpreadsheet className="h-4 w-4 text-blue-600" />
            Condition Prevalence Totals ({data.results.length} Villages ·{' '}
            {(data.totals.population || 0).toLocaleString()} Citizens)
          </h2>
          <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
            {data.disease_summary.map((item) => (
              <div
                key={item.disease}
                className="rounded-xl border border-slate-100 bg-slate-50/70 p-3.5"
              >
                <div className="flex items-center justify-between text-[10px] font-bold uppercase tracking-wider text-slate-500">
                  <span>{item.category}</span>
                  <span
                    className="h-2.5 w-2.5 rounded-full"
                    style={{ backgroundColor: item.color }}
                  />
                </div>
                <div className="mt-1 text-2xl font-black text-slate-900">{item.count}</div>
                <div className="text-xs font-semibold text-slate-600">{item.disease}</div>
                <div className="mt-2 h-1.5 w-full overflow-hidden rounded-full bg-slate-200/80">
                  <div
                    className="h-full rounded-full"
                    style={{
                      width: `${Math.max(5, Math.round((item.count / maxDisease) * 100))}%`,
                      backgroundColor: item.color,
                    }}
                  />
                </div>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Search & Risk Filter */}
      <div className="flex flex-wrap items-center justify-between gap-3 print:hidden">
        <div className="flex flex-wrap gap-1.5 rounded-xl bg-slate-100 p-1">
          {(['ALL', 'CRITICAL', 'ELEVATED', 'STABLE'] as const).map((level) => (
            <button
              key={level}
              onClick={() => setRiskFilter(level)}
              className={`rounded-lg px-3 py-1.5 text-xs font-bold transition ${
                riskFilter === level
                  ? 'bg-white text-slate-900 shadow-xs'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              {level}
            </button>
          ))}
        </div>
        <div className="relative">
          <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search village or Sub-Centre…"
            className="w-64 rounded-xl border border-slate-200 bg-white py-2 pl-9 pr-3 text-xs outline-none focus:border-blue-500"
          />
        </div>
      </div>

      {/* Village Disease Matrix Table */}
      <section className="overflow-hidden rounded-2xl border border-slate-200/80 bg-white shadow-card">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-slate-50 text-[10px] font-bold uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-4 py-3">Village / Sub-Centre</th>
                <th className="px-2.5 py-3 text-right">Pop.</th>
                <th className="px-2.5 py-3 text-right">HTN</th>
                <th className="px-2.5 py-3 text-right">DM</th>
                <th className="px-2.5 py-3 text-right">Unctrl. BP</th>
                <th className="px-2.5 py-3 text-right">Anaemia (Sev.)</th>
                <th className="px-2.5 py-3 text-right">SAM / MAM</th>
                <th className="px-2.5 py-3 text-right">Diarrhoea</th>
                <th className="px-2.5 py-3 text-right">Neonatal</th>
                <th className="px-2.5 py-3 text-right">Pend. Esc.</th>
                <th className="px-4 py-3 text-center">Risk</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {isLoading ? (
                <tr>
                  <td colSpan={11} className="py-12 text-center text-slate-500">
                    Analyzing village disease records from Neon PostgreSQL…
                  </td>
                </tr>
              ) : filtered.length === 0 ? (
                <tr>
                  <td colSpan={11} className="py-12 text-center text-slate-500">
                    No villages match your filter.
                  </td>
                </tr>
              ) : (
                filtered.map((row) => (
                  <tr
                    key={row.village}
                    onClick={() => setSelected(row)}
                    className="cursor-pointer transition hover:bg-blue-50/40"
                  >
                    <td className="px-4 py-3">
                      <div className="font-bold text-slate-900">{row.village}</div>
                      <div className="text-[11px] text-slate-500">{row.sub_centre}</div>
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono">{row.population}</td>
                    <td className="px-2.5 py-3 text-right font-mono text-blue-700 font-semibold">
                      {row.htn_cases}
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono text-indigo-700 font-semibold">
                      {row.dm_cases}
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono">{row.uncontrolled_bp}</td>
                    <td className="px-2.5 py-3 text-right font-mono">
                      {row.anaemia_cases}{' '}
                      <span
                        className={
                          row.severe_anaemia_cases > 0
                            ? 'font-bold text-rose-600'
                            : 'text-slate-400'
                        }
                      >
                        ({row.severe_anaemia_cases})
                      </span>
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono">
                      <span className={row.sam_cases > 0 ? 'font-bold text-amber-600' : ''}>
                        {row.sam_cases}
                      </span>{' '}
                      / {row.mam_cases}
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono text-cyan-700 font-semibold">
                      {row.acute_diarrhoea}
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono">
                      <span className={row.neonatal_danger > 0 ? 'font-bold text-rose-700' : ''}>
                        {row.neonatal_danger}
                      </span>
                    </td>
                    <td className="px-2.5 py-3 text-right font-mono">
                      <span
                        className={
                          row.pending_escalations > 0 ? 'font-bold text-rose-600' : 'text-slate-500'
                        }
                      >
                        {row.pending_escalations}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-center">
                      <Badge
                        variant={
                          row.risk_level === 'CRITICAL'
                            ? 'rose'
                            : row.risk_level === 'ELEVATED'
                              ? 'amber'
                              : 'green'
                        }
                        size="sm"
                      >
                        {row.risk_level} ({row.risk_score})
                      </Badge>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Village Detail Modal */}
      <Modal
        isOpen={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={selected ? `${selected.village} — Disease & Clinical Profile` : ''}
        subtitle={
          selected
            ? `${selected.sub_centre}${selected.parent_phc ? ` · ${selected.parent_phc}` : ''} · ${selected.population} citizens`
            : ''
        }
        maxWidth="lg"
      >
        {selected && (
          <div className="space-y-4 text-xs">
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              <DetailTile label="HTN / 1000 pop" value={selected.htn_per_1000} />
              <DetailTile label="DM / 1000 pop" value={selected.dm_per_1000} />
              <DetailTile label="Anaemia % of ANC" value={`${selected.anaemia_rate_pct}%`} />
              <DetailTile label="Immunization" value={`${selected.immunization_coverage_pct}%`} />
            </div>
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
              <div className="text-[10px] font-bold uppercase text-slate-500">Assigned Staff</div>
              <div className="mt-1 text-slate-800">
                <b>ASHA:</b> {selected.assigned_asha || 'Check backup centres'}
              </div>
              <div className="mt-0.5 text-slate-800">
                <b>ANM:</b> {selected.assigned_anm || 'Check backup centres'}
              </div>
            </div>
            <div className="rounded-xl border border-rose-200 bg-rose-50/50 p-3.5">
              <div className="flex items-center gap-1.5 text-[10px] font-bold uppercase text-rose-700">
                <ShieldAlert className="h-3.5 w-3.5" /> Recommended IPHS Action Plan
              </div>
              <ul className="mt-2 list-disc space-y-1 pl-4 text-slate-800">
                {selected.recommended_actions.map((a) => (
                  <li key={a}>{a}</li>
                ))}
              </ul>
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
};

const DetailTile: React.FC<{ label: string; value: string | number }> = ({ label, value }) => (
  <div className="rounded-xl border border-slate-200 bg-white p-3 text-center">
    <div className="text-[10px] font-bold uppercase text-slate-500">{label}</div>
    <div className="mt-1 text-lg font-black text-slate-900">{value}</div>
  </div>
);
