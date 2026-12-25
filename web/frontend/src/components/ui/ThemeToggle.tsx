import React from 'react';
import { Monitor, Moon, Sun } from 'lucide-react';
import { ThemeMode, useTheme } from '../../context/ThemeContext';

const options: Array<{ id: ThemeMode; label: string; icon: React.ReactNode }> = [
  { id: 'light', label: 'Light', icon: <Sun className="h-[18px] w-[18px]" strokeWidth={2} /> },
  { id: 'dark', label: 'Dark', icon: <Moon className="h-[18px] w-[18px]" strokeWidth={2} /> },
  { id: 'system', label: 'Auto', icon: <Monitor className="h-[18px] w-[18px]" strokeWidth={2} /> },
];

export const ThemeToggle: React.FC<{ compact?: boolean }> = ({ compact = false }) => {
  const { mode, setMode } = useTheme();

  if (compact) {
    const nextMode: ThemeMode = mode === 'light' ? 'dark' : mode === 'dark' ? 'system' : 'light';
    const current = options.find((o) => o.id === mode) || options[0];
    return (
      <button
        type="button"
        onClick={() => setMode(nextMode)}
        title={`Theme: ${current.label} (tap to switch)`}
        aria-label={`Switch theme, current mode is ${current.label}`}
        className="inline-flex h-12 min-w-12 items-center justify-center gap-1.5 rounded-[8px] border border-line bg-surface px-3 text-sm font-medium text-ink hover:bg-[var(--surface-subtle)]"
      >
        {current.icon}
        <span className="hidden sm:inline">{current.label}</span>
      </button>
    );
  }

  return (
    <div
      role="radiogroup"
      aria-label="Color theme"
      className="inline-flex rounded-[8px] border border-line bg-[var(--surface-subtle)] p-1"
    >
      {options.map((opt) => {
        const active = mode === opt.id;
        return (
          <button
            key={opt.id}
            type="button"
            role="radio"
            aria-checked={active}
            onClick={() => setMode(opt.id)}
            className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-[6px] px-3 text-sm font-medium transition-colors ${
              active
                ? 'bg-surface text-primary shadow-xs'
                : 'text-muted hover:text-ink'
            }`}
          >
            {opt.icon}
            <span>{opt.label}</span>
          </button>
        );
      })}
    </div>
  );
};
