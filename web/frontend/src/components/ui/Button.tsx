import React from 'react';
import { Loader2 } from 'lucide-react';

interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'outline' | 'danger' | 'ghost' | 'success';
  size?: 'sm' | 'md' | 'lg';
  isLoading?: boolean;
  icon?: React.ReactNode;
}

export const Button: React.FC<ButtonProps> = ({
  children,
  variant = 'primary',
  size = 'md',
  isLoading = false,
  icon,
  className = '',
  disabled,
  ...props
}) => {
  const base =
    'inline-flex items-center justify-center rounded-[8px] font-semibold leading-snug transition-colors duration-150 ease-out focus-visible:outline-2 focus-visible:outline-offset-2 disabled:opacity-50 disabled:cursor-not-allowed select-none';

  const variants = {
    primary:
      'bg-[var(--accent)] text-[var(--accent-text)] hover:bg-[var(--accent-hover)] border border-transparent shadow-xs',
    secondary:
      'bg-[var(--surface-subtle)] text-ink border border-line hover:border-[var(--accent)]',
    outline:
      'bg-surface text-ink border border-line hover:bg-[var(--surface-subtle)]',
    danger:
      'bg-[var(--status-urgent-bg)] text-[var(--status-urgent-text)] border border-[var(--status-urgent-border)] hover:opacity-90',
    ghost:
      'bg-transparent text-muted hover:bg-[var(--surface-subtle)] hover:text-ink border border-transparent',
    success:
      'bg-[var(--status-done-bg)] text-[var(--status-done-text)] border border-[var(--status-done-border)] hover:opacity-90',
  };

  const sizes = {
    sm: 'text-sm min-h-[40px] px-3.5 py-2 gap-1.5',
    md: 'text-sm min-h-[48px] px-5 py-2.5 gap-2',
    lg: 'text-base min-h-[52px] px-6 py-3 gap-2.5',
  };

  return (
    <button
      className={`${base} ${variants[variant]} ${sizes[size]} ${className}`}
      disabled={disabled || isLoading}
      {...props}
    >
      {isLoading ? <Loader2 className="h-5 w-5 animate-spin text-current" /> : icon}
      {children}
    </button>
  );
};
