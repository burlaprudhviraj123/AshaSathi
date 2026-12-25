import React from 'react';
import { AlertCircle, CheckCircle2, Clock } from 'lucide-react';

interface BadgeProps {
  children: React.ReactNode;
  variant?:
    | 'blue'
    | 'teal'
    | 'green'
    | 'amber'
    | 'rose'
    | 'red'
    | 'slate'
    | 'purple'
    | 'pink'
    | 'urgent'
    | 'due'
    | 'done';
  size?: 'sm' | 'md';
  dot?: boolean;
  showIcon?: boolean;
  className?: string;
}

export const Badge: React.FC<BadgeProps> = ({
  children,
  variant = 'blue',
  size = 'md',
  dot = false,
  showIcon = false,
  className = '',
}) => {
  const variantStyles = {
    urgent: 'status-urgent',
    due: 'status-due',
    done: 'status-done',
    blue: 'bg-[var(--accent-soft)] text-[var(--accent)] border border-line',
    teal: 'bg-[var(--accent-soft)] text-[var(--accent)] border border-line',
    green: 'status-done',
    amber: 'status-due',
    rose: 'status-urgent',
    red: 'status-urgent',
    pink: 'status-urgent',
    slate: 'bg-[var(--surface-subtle)] text-muted border border-line',
    purple: 'bg-[var(--accent-soft)] text-[var(--accent)] border border-line',
  };

  const statusIcon =
    showIcon && (variant === 'urgent' || variant === 'rose' || variant === 'red') ? (
      <AlertCircle className="h-3.5 w-3.5 shrink-0" strokeWidth={2} />
    ) : showIcon && (variant === 'due' || variant === 'amber') ? (
      <Clock className="h-3.5 w-3.5 shrink-0" strokeWidth={2} />
    ) : showIcon && (variant === 'done' || variant === 'green' || variant === 'teal') ? (
      <CheckCircle2 className="h-3.5 w-3.5 shrink-0" strokeWidth={2} />
    ) : null;

  const sizeStyles = {
    sm: 'px-2.5 py-0.5 text-[12px] leading-snug',
    md: 'px-3 py-1 text-[13px] leading-snug',
  };

  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-[8px] font-semibold tracking-normal ${variantStyles[variant]} ${sizeStyles[size]} ${className}`}
    >
      {statusIcon || (dot && <span className="h-2 w-2 rounded-full bg-current opacity-80" />)}
      {children}
    </span>
  );
};
