import React from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import {
  Activity,
  BarChart3,
  Bell,
  BookOpen,
  Building,
  CalendarDays,
  ClipboardList,
  FileSpreadsheet,
  LayoutDashboard,
  LogOut,
  MapPin,
  MessageCircle,
  Network,
  Package,
  PlusSquare,
  Settings,
  Tent,
  UserCheck,
  Users,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { Badge } from './ui/Badge';
import { ThemeToggle } from './ui/ThemeToggle';
import { getErrorMessage } from '../lib/api';
import { useToast } from './ui/Toast';

interface SidebarProps {
  onOpenRegisterModal: () => void;
  unreadCount: number;
  onNavigate?: () => void;
}

export const Sidebar: React.FC<SidebarProps> = ({
  onOpenRegisterModal,
  unreadCount,
  onNavigate,
}) => {
  const { facility, username, role, logout } = useAuth();
  const { error: toastError } = useToast();
  const navigate = useNavigate();

  const handleLogout = async () => {
    try {
      await logout();
    } catch (error: unknown) {
      toastError(getErrorMessage(error, 'The server could not confirm sign out.'));
    }
    navigate('/');
  };

  const isPhc = role === 'PHC' || facility?.facility_type === 'PHC';

  const navItems = [
    { label: 'Overview', to: '/app/dashboard', icon: LayoutDashboard },
    {
      label: isPhc ? 'PHC Analysis Board' : 'SC Operations Board',
      to: '/app/analysis',
      icon: BarChart3,
    },
    { label: 'Synced Calendar', to: '/app/calendar', icon: CalendarDays },
    { label: 'ASHA Profiler', to: '/app/asha-profiler', icon: UserCheck },
    { label: 'Village Disease Report', to: '/app/disease-report', icon: Activity },
    {
      label: isPhc ? 'Upload Book & Protocols' : 'Protocol Directory',
      to: '/app/protocols',
      icon: BookOpen,
    },
    { label: 'Sub-Centres & Camps', to: '/app/network', icon: Tent },
    { label: 'Clinical Registers', to: '/app/registers', icon: ClipboardList },
    { label: 'Inventory & Supplies', to: '/app/inventory', icon: Package },
    { label: 'Village Catchment', to: '/app/villages', icon: MapPin },
    { label: 'Staff Directory', to: '/app/staff', icon: Users },
    {
      label: isPhc ? 'SC Reports Inbox' : 'Reports to PHC',
      to: '/app/reports',
      icon: FileSpreadsheet,
    },
    { label: 'Affiliations', to: '/app/affiliations', icon: Network },
    { label: 'Facility Messages', to: '/app/communications', icon: MessageCircle },
    { label: 'Notifications', to: '/app/notifications', icon: Bell, count: unreadCount },
    { label: 'Facility Profile', to: '/app/settings', icon: Settings },
  ];

  return (
    <aside className="flex min-h-screen w-[276px] shrink-0 flex-col border-r border-line bg-surface text-ink select-none">
      {/* Brand Header */}
      <div className="px-4 pt-5 pb-4">
        <NavLink to="/app/dashboard" onClick={onNavigate} className="flex items-center gap-3">
          <img
            src="/app_icon.svg"
            alt="ArogyaSathi logo"
            className="h-10 w-10 rounded-[10px] border border-line"
          />
          <div className="min-w-0">
            <div className="font-serif text-[18px] font-semibold leading-tight text-ink">
              ArogyaSathi
            </div>
            <div className="text-[12px] font-medium text-muted">
              {isPhc ? 'PHC Portal' : 'Sub-Centre Portal'}
            </div>
          </div>
        </NavLink>
      </div>

      {/* Active Facility Card */}
      <div className="px-4 pb-3">
        <div className="rounded-[12px] border border-line bg-[var(--surface-subtle)] p-3.5">
          {facility ? (
            <div>
              <div className="flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 text-[12px] font-medium text-muted">
                  <Building className="h-4 w-4 text-primary" strokeWidth={2} /> Active Facility
                </span>
                <Badge variant={facility.facility_type === 'PHC' ? 'blue' : 'done'} size="sm">
                  {facility.facility_type === 'PHC' ? 'PHC' : 'SC'}
                </Badge>
              </div>
              <div className="mt-1.5 truncate text-[15px] font-semibold text-ink" title={facility.name}>
                {facility.name}
              </div>
              <div className="truncate text-[13px] text-muted">
                {facility.district}, {facility.state}
              </div>
              <div className="mt-2.5 flex items-center justify-between border-t border-line pt-2 text-[12px]">
                <span className="font-mono text-muted">{facility.code}</span>
                <span className="font-semibold text-[var(--status-done-text)]">Online</span>
              </div>
            </div>
          ) : (
            <div className="py-1 text-center">
              <p className="mb-2.5 text-sm text-muted">No facility registered yet</p>
              <button
                type="button"
                onClick={onOpenRegisterModal}
                className="inline-flex min-h-[48px] w-full items-center justify-center gap-2 rounded-[8px] bg-[var(--accent)] px-4 text-sm font-semibold text-[var(--accent-text)]"
              >
                <PlusSquare className="h-5 w-5" strokeWidth={2} /> Register Facility
              </button>
            </div>
          )}
        </div>
      </div>

      {/* Navigation Links */}
      <nav aria-label="Main navigation" className="flex-1 space-y-1 overflow-y-auto px-3 py-1">
        {navItems.map((item) => {
          const Icon = item.icon;
          return (
            <NavLink
              key={item.to}
              to={item.to}
              onClick={onNavigate}
              className={({ isActive }) =>
                `flex min-h-[48px] items-center justify-between gap-2 rounded-[8px] px-3 py-2 text-[14px] font-medium transition-colors duration-150 ${
                  isActive
                    ? 'bg-[var(--accent-soft)] font-semibold text-primary'
                    : 'text-ink hover:bg-[var(--surface-subtle)]'
                }`
              }
            >
              <div className="flex min-w-0 items-center gap-3">
                <Icon className="h-[22px] w-[22px] shrink-0" strokeWidth={2} />
                <span className="leading-snug">{item.label}</span>
              </div>
              {item.count !== undefined && item.count > 0 && (
                <span className="status-urgent rounded-[8px] px-2 py-0.5 text-[12px] font-semibold">
                  {item.count}
                </span>
              )}
            </NavLink>
          );
        })}
      </nav>

      {/* Theme Switcher & User Footer */}
      <div className="space-y-3 border-t border-line bg-[var(--surface-subtle)] p-3.5">
        <div className="flex justify-center">
          <ThemeToggle />
        </div>
        <div className="flex items-center justify-between gap-2 px-1">
          <div className="flex min-w-0 items-center gap-2.5">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[8px] bg-[var(--accent)] text-sm font-bold text-[var(--accent-text)]">
              {username.slice(0, 2).toUpperCase()}
            </div>
            <div className="min-w-0">
              <div className="truncate text-[13px] font-semibold text-ink">{username}</div>
              <div className="text-[12px] text-muted">
                {role === 'PHC' ? 'Medical Officer' : 'Sub-Centre Staff'}
              </div>
            </div>
          </div>
          <button
            type="button"
            onClick={handleLogout}
            title="Sign out"
            aria-label="Sign out"
            className="inline-flex h-12 w-12 shrink-0 items-center justify-center rounded-[8px] text-muted hover:bg-surface hover:text-[var(--status-urgent-text)]"
          >
            <LogOut className="h-[22px] w-[22px]" strokeWidth={2} />
          </button>
        </div>
      </div>
    </aside>
  );
};
