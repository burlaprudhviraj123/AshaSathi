import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  BookOpen,
  FilePlus2,
  FolderPlus,
  Search,
  Trash2,
  Upload,
} from 'lucide-react';
import { api, getErrorMessage } from '../lib/api';
import { ProtocolRule, ProtocolsResponse } from '../types';
import { Button } from '../components/ui/Button';
import { Badge } from '../components/ui/Badge';
import { Modal } from '../components/ui/Modal';
import { useToast } from '../components/ui/Toast';

export const ProtocolsPage: React.FC = () => {
  const { success, error: toastError } = useToast();
  const [data, setData] = useState<ProtocolsResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [selectedCategory, setSelectedCategory] = useState<string>('ALL');
  const [search, setSearch] = useState('');
  const [activeRule, setActiveRule] = useState<ProtocolRule | null>(null);

  // Add New Directory / Rule state
  const [addMode, setAddMode] = useState<'UPLOAD' | 'MANUAL'>('UPLOAD');
  const [newCategory, setNewCategory] = useState('');
  const [sectionId, setSectionId] = useState('');
  const [ruleTitle, setRuleTitle] = useState('');
  const [ruleText, setRuleText] = useState('');
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  const loadProtocols = useCallback(async () => {
    setIsLoading(true);
    try {
      setData(await api.getProtocols());
    } catch (err) {
      toastError(getErrorMessage(err, 'Unable to load protocol directories'));
    } finally {
      setIsLoading(false);
    }
  }, [toastError]);

  useEffect(() => {
    loadProtocols();
  }, [loadProtocols]);

  const filteredRules = useMemo(() => {
    if (!data) return [];
    const q = search.trim().toLowerCase();
    return data.results.filter((r) => {
      if (selectedCategory !== 'ALL' && r.category.toUpperCase() !== selectedCategory) return false;
      if (!q) return true;
      return (
        r.section_id.toLowerCase().includes(q) ||
        r.title.toLowerCase().includes(q) ||
        r.category.toLowerCase().includes(q) ||
        r.text.toLowerCase().includes(q)
      );
    });
  }, [data, selectedCategory, search]);

  const handleUploadBook = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedFile) {
      toastError('Please select a .md or .txt protocol book file');
      return;
    }
    const categoryCode = newCategory.trim().toUpperCase();
    if (!categoryCode) {
      toastError('Enter a directory code (e.g. ANC, TB, MAL, PNC)');
      return;
    }
    setIsSaving(true);
    try {
      const res = await api.uploadProtocolBook(selectedFile, categoryCode);
      success(`Uploaded ${res.uploaded_file} — ${res.saved_count} rule(s) saved to ${res.category}`);
      setSelectedFile(null);
      setNewCategory('');
      await loadProtocols();
      setSelectedCategory(res.category);
    } catch (err) {
      toastError(getErrorMessage(err, 'Failed to upload protocol book'));
    } finally {
      setIsSaving(false);
    }
  };

  const handleAddRule = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newCategory.trim() || !ruleTitle.trim() || !ruleText.trim()) {
      toastError('Directory code, title, and rule text are required');
      return;
    }
    setIsSaving(true);
    try {
      const res = await api.createProtocolRule({
        section_id: sectionId.trim() || undefined,
        category: newCategory.trim().toUpperCase(),
        title: ruleTitle.trim(),
        text: ruleText.trim(),
      });
      success(
        `${res.created ? 'Added' : 'Updated'} rule ${res.protocol.section_id} in ${res.protocol.category}`,
      );
      setSectionId('');
      setRuleTitle('');
      setRuleText('');
      await loadProtocols();
      setSelectedCategory(res.protocol.category);
    } catch (err) {
      toastError(getErrorMessage(err, 'Failed to save protocol rule'));
    } finally {
      setIsSaving(false);
    }
  };

  const handleDeleteRule = async (rule: ProtocolRule) => {
    if (!window.confirm(`Delete protocol rule "${rule.section_id}: ${rule.title}" from Neon?`)) {
      return;
    }
    try {
      await api.deleteProtocolRule(rule.section_id);
      success(`Deleted ${rule.section_id}`);
      setActiveRule(null);
      await loadProtocols();
    } catch (err) {
      toastError(getErrorMessage(err, 'Failed to delete rule'));
    }
  };

  return (
    <div className="mx-auto max-w-7xl space-y-6">
      <header className="flex flex-col justify-between gap-4 border-b border-slate-200/80 pb-5 sm:flex-row sm:items-end">
        <div>
          <div className="mb-1 text-xs font-bold uppercase tracking-widest text-blue-600">
            Upload Book · Digitized Clinical Rules
          </div>
          <h1 className="flex items-center gap-2.5 text-2xl font-extrabold tracking-tight text-slate-900">
            <BookOpen className="h-7 w-7 text-blue-600" />
            Protocol Directories & Book Upload
          </h1>
          <p className="mt-1 text-sm text-slate-500">
            Live rules from the Neon PostgreSQL <code className="rounded bg-slate-100 px-1.5 py-0.5 text-xs font-bold text-slate-700">protocols</code> table
            {data ? ` · ${data.total_directories} directories · ${data.total_rules} digitized rules` : ''}.
          </p>
        </div>
      </header>

      {/* Add New Directory Section (PHC only) */}
      {data?.can_edit && (
        <section className="rounded-2xl border border-blue-200/80 bg-gradient-to-br from-blue-50/70 via-white to-teal-50/40 p-5 shadow-card sm:p-6">
          <div className="mb-4 flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
            <div>
              <h2 className="flex items-center gap-2 text-base font-extrabold text-slate-900">
                <FolderPlus className="h-5 w-5 text-blue-600" />
                Add New Directory
              </h2>
              <p className="text-xs text-slate-500">
                Upload a Markdown/text protocol book (.md / .txt) or add a new clinical rule straight into Neon.
              </p>
            </div>
            <div className="flex gap-1.5 rounded-xl bg-slate-100 p-1 w-fit">
              <button
                type="button"
                onClick={() => setAddMode('UPLOAD')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-bold transition ${
                  addMode === 'UPLOAD' ? 'bg-white text-blue-600 shadow-xs' : 'text-slate-600'
                }`}
              >
                <Upload className="h-3.5 w-3.5" /> Upload Book
              </button>
              <button
                type="button"
                onClick={() => setAddMode('MANUAL')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-bold transition ${
                  addMode === 'MANUAL' ? 'bg-white text-blue-600 shadow-xs' : 'text-slate-600'
                }`}
              >
                <FilePlus2 className="h-3.5 w-3.5" /> Add Single Rule
              </button>
            </div>
          </div>

          {addMode === 'UPLOAD' ? (
            <form onSubmit={handleUploadBook} className="grid gap-3 md:grid-cols-[1fr_1.4fr_auto] md:items-end">
              <label className="block text-xs font-bold text-slate-700">
                Directory Code (existing or new)
                <input
                  required
                  value={newCategory}
                  onChange={(e) => setNewCategory(e.target.value.toUpperCase())}
                  placeholder="e.g. TB, MAL, PNC, ANC"
                  className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-xs font-semibold outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/20"
                />
              </label>
              <label className="block text-xs font-bold text-slate-700">
                Protocol Book File (.md or .txt, max 5 MB)
                <input
                  required
                  type="file"
                  accept=".md,.txt,.markdown"
                  onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
                  className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs text-slate-600 file:mr-3 file:rounded-lg file:border-0 file:bg-blue-50 file:px-3 file:py-1 file:text-xs file:font-bold file:text-blue-700 hover:file:bg-blue-100"
                />
              </label>
              <Button type="submit" isLoading={isSaving} icon={<Upload className="h-4 w-4" />}>
                Upload to Neon
              </Button>
            </form>
          ) : (
            <form onSubmit={handleAddRule} className="space-y-3">
              <div className="grid gap-3 sm:grid-cols-3">
                <label className="block text-xs font-bold text-slate-700">
                  Directory Code *
                  <input
                    required
                    value={newCategory}
                    onChange={(e) => setNewCategory(e.target.value.toUpperCase())}
                    placeholder="e.g. TB, PNC, ANC"
                    className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-xs font-semibold outline-none focus:border-blue-500"
                  />
                </label>
                <label className="block text-xs font-bold text-slate-700">
                  Section ID (optional)
                  <input
                    value={sectionId}
                    onChange={(e) => setSectionId(e.target.value)}
                    placeholder="e.g. TB-1.1"
                    className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-xs outline-none focus:border-blue-500"
                  />
                </label>
                <label className="block text-xs font-bold text-slate-700">
                  Rule Title *
                  <input
                    required
                    value={ruleTitle}
                    onChange={(e) => setRuleTitle(e.target.value)}
                    placeholder="e.g. Sputum screening for TB"
                    className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-xs outline-none focus:border-blue-500"
                  />
                </label>
              </div>
              <label className="block text-xs font-bold text-slate-700">
                Digitized Protocol Rule Text *
                <textarea
                  required
                  rows={3}
                  value={ruleText}
                  onChange={(e) => setRuleText(e.target.value)}
                  placeholder="Enter clinical guidelines, thresholds, dosage, or escalation steps…"
                  className="mt-1.5 w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-xs outline-none focus:border-blue-500"
                />
              </label>
              <div className="flex justify-end">
                <Button type="submit" isLoading={isSaving} icon={<FilePlus2 className="h-4 w-4" />}>
                  Save Rule to Directory
                </Button>
              </div>
            </form>
          )}
        </section>
      )}

      {/* Existing Directories Section */}
      <section className="space-y-4">
        <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
          <div>
            <h2 className="text-lg font-extrabold text-slate-900">Existing Directories</h2>
            <p className="text-xs text-slate-500">
              Select a directory below to inspect its digitized protocol rules from Neon PostgreSQL.
            </p>
          </div>
          <div className="relative">
            <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search section ID, title, or rule text…"
              className="w-72 rounded-xl border border-slate-200 bg-white py-2 pl-9 pr-3 text-xs outline-none focus:border-blue-500"
            />
          </div>
        </div>

        {/* Directory Cards */}
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
          <button
            type="button"
            onClick={() => setSelectedCategory('ALL')}
            className={`rounded-2xl border p-4 text-left transition ${
              selectedCategory === 'ALL'
                ? 'border-blue-500 bg-blue-600 text-white shadow-md'
                : 'border-slate-200 bg-white text-slate-800 hover:border-blue-300'
            }`}
          >
            <div className="text-[10px] font-bold uppercase tracking-wider opacity-80">
              ALL DIRECTORIES
            </div>
            <div className="mt-1 text-2xl font-black">{data?.total_rules ?? 0}</div>
            <div className="text-[11px] opacity-85">{data?.total_directories ?? 0} categories</div>
          </button>

          {data?.directories.map((dir) => {
            const active = selectedCategory === dir.category.toUpperCase();
            return (
              <button
                key={dir.category}
                type="button"
                onClick={() => setSelectedCategory(dir.category.toUpperCase())}
                className={`rounded-2xl border p-4 text-left transition ${
                  active
                    ? 'border-teal-500 bg-teal-600 text-white shadow-md'
                    : 'border-slate-200 bg-white text-slate-800 hover:border-teal-300'
                }`}
              >
                <div className="flex items-center justify-between">
                  <span className="font-mono text-[11px] font-black uppercase">{dir.category}</span>
                  <span
                    className={`rounded-full px-2 py-0.5 text-[10px] font-bold ${
                      active ? 'bg-white/20 text-white' : 'bg-slate-100 text-slate-700'
                    }`}
                  >
                    {dir.rule_count}
                  </span>
                </div>
                <div className={`mt-2 text-xs font-bold leading-snug ${active ? 'text-white' : 'text-slate-700'}`}>
                  {dir.label}
                </div>
              </button>
            );
          })}
        </div>

        {/* Rules List */}
        <div className="rounded-2xl border border-slate-200/80 bg-white shadow-card overflow-hidden">
          <div className="border-b border-slate-100 bg-slate-50/70 px-5 py-3 text-xs font-bold text-slate-600">
            Showing {filteredRules.length} digitized rule(s)
            {selectedCategory !== 'ALL' ? ` in ${selectedCategory}` : ''}
          </div>
          {isLoading ? (
            <div className="py-12 text-center text-sm text-slate-500">
              Loading protocol rules from Neon PostgreSQL…
            </div>
          ) : filteredRules.length === 0 ? (
            <div className="py-12 text-center text-sm text-slate-500">
              No protocol rules matched your filter.
            </div>
          ) : (
            <div className="divide-y divide-slate-100">
              {filteredRules.map((rule) => (
                <button
                  key={rule.section_id}
                  type="button"
                  onClick={() => setActiveRule(rule)}
                  className="flex w-full items-start justify-between gap-4 px-5 py-4 text-left transition hover:bg-blue-50/40"
                >
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <Badge variant="blue" size="sm">
                        {rule.section_id}
                      </Badge>
                      <Badge variant="teal" size="sm">
                        {rule.category}
                      </Badge>
                      <span className="text-sm font-bold text-slate-900">{rule.title}</span>
                    </div>
                    <p className="mt-1.5 line-clamp-2 text-xs text-slate-500">
                      {rule.text.replace(/^#+\s*/gm, '').replace(/\*\*/g, '')}
                    </p>
                  </div>
                  <span className="shrink-0 text-xs font-bold text-blue-600">Read →</span>
                </button>
              ))}
            </div>
          )}
        </div>
      </section>

      {/* Rule Detail Modal */}
      <Modal
        isOpen={Boolean(activeRule)}
        onClose={() => setActiveRule(null)}
        title={activeRule ? `${activeRule.section_id} — ${activeRule.title}` : ''}
        subtitle={activeRule ? `${activeRule.category_label} (${activeRule.category})` : ''}
        maxWidth="lg"
      >
        {activeRule && (
          <div className="space-y-4">
            <div className="max-h-[55vh] overflow-y-auto rounded-xl border border-slate-200 bg-slate-50 p-4 text-xs leading-relaxed text-slate-800 whitespace-pre-wrap font-mono">
              {activeRule.text}
            </div>
            <div className="flex items-center justify-between border-t border-slate-100 pt-3">
              {data?.can_edit ? (
                <Button
                  variant="outline"
                  size="sm"
                  icon={<Trash2 className="h-3.5 w-3.5 text-rose-600" />}
                  onClick={() => handleDeleteRule(activeRule)}
                  className="border-rose-200 text-rose-600 hover:bg-rose-50"
                >
                  Delete Rule
                </Button>
              ) : (
                <span />
              )}
              <Button variant="outline" size="sm" onClick={() => setActiveRule(null)}>
                Close
              </Button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
};
