import React, { useState } from 'react';
import { Bell, CheckCircle, ChevronRight, Home, Menu, RefreshCw } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { NotificationItem } from '../types';
import { api, getErrorMessage } from '../lib/api';
import { useToast } from './ui/Toast';
import { ThemeToggle } from './ui/ThemeToggle';

interface NavbarProps {
  onToggleMobileMenu: () => void;
  notifications: NotificationItem[];
  onRefreshNotifications: () => void;
}

export const Navbar: React.FC<NavbarProps> = ({
  onToggleMobileMenu,
  notifications,
  onRefreshNotifications,
}) => {
  const { facility, refreshFacility, checkConnection } = useAuth();
  const { success, error: toastError } = useToast();
  const [showNotifMenu, setShowNotifMenu] = useState(false);
  const [isRefreshing, setIsRefreshing] = useState(false);

  const unreadList = notifications.filter((n) => !n.read);

  const handleRefresh = async () => {
    setIsRefreshing(true);
    try {
      await Promise.all([refreshFacility(), checkConnection(), onRefreshNotifications()]);
      success('Workspace refreshed');
    } catch (error: unknown) {
      toastError(getErrorMessage(error, 'Unable to refresh the workspace.'));
    } finally {
      setIsRefreshing(false);
    }
  };

  const handleMarkRead = async (id: number) => {
    try {
      await api.markNotificationRead(id);
      onRefreshNotifications();
    } catch (error: unknown) {
      toastError(getErrorMessage(error, 'Unable to update notification.'));
    }
  };

  return (
    <header className="sticky top-0 z-30 flex min-h-[64px] items-center justify-between border-b border-line bg-surface px-4">
      <div className="flex min-w-0 items-center gap-3">
        <button
          type="button"
          onClick={onToggleMobileMenu}
          aria-label="Open navigation menu"
          className="inline-flex h-12 w-12 items-center justify-center rounded-[8px] border border-line bg-surface text-ink hover:bg-[var(--surface-subtle)] lg:hidden"
        >
          <Menu className="h-[22px] w-[22px]" strokeWidth={2} />
        </button>

        {/* Mobile Brand */}
        <div className="flex items-center gap-2 lg:hidden">
          <img src="/app_icon.svg" alt="ArogyaSathi" className="h-8 w-8 rounded-[8px]" />
          <span className="truncate font-serif text-[18px] font-semibold text-ink">
            ArogyaSathi
          </span>
        </div>

        {/* Desktop Breadcrumbs */}
        <div className="hidden items-center gap-2 text-sm lg:flex">
          <div className="flex items-center gap-1.5 text-muted">
            <Home className="h-[18px] w-[18px]" strokeWidth={2} />
            <span>ArogyaSathi</span>
          </div>
          <ChevronRight className="h-4 w-4 text-muted" strokeWidth={2} />
          <span className="font-semibold text-ink">
            {facility ? facility.name : 'Setup Facility'}
          </span>
          {facility && (
            <>
              <ChevronRight className="h-4 w-4 text-muted" strokeWidth={2} />
              <span className="rounded-[8px] border border-line bg-[var(--surface-subtle)] px-2.5 py-0.5 text-[13px] font-medium text-muted">
                {facility.district}
              </span>
            </>
          )}
        </div>
      </div>

      <div className="flex items-center gap-2">
        <ThemeToggle compact />

        <button
          type="button"
          onClick={handleRefresh}
          disabled={isRefreshing}
          title="Refresh workspace"
          aria-label="Refresh workspace"
          className="inline-flex h-12 w-12 items-center justify-center rounded-[8px] border border-line bg-surface text-ink hover:bg-[var(--surface-subtle)]"
        >
          <RefreshCw
            className={`h-[20px] w-[20px] ${isRefreshing ? 'animate-spin' : ''}`}
            strokeWidth={2}
          />
        </button>

        <div className="relative">
          <button
            type="button"
            onClick={() => setShowNotifMenu(!showNotifMenu)}
            className="relative inline-flex h-12 w-12 items-center justify-center rounded-[8px] border border-line bg-surface text-ink hover:bg-[var(--surface-subtle)]"
            aria-label={`Notifications${unreadList.length ? `, ${unreadList.length} unread` : ''}`}
          >
            <Bell className="h-[22px] w-[22px]" strokeWidth={2} />
            {unreadList.length > 0 && (
              <span className="absolute right-2.5 top-2.5 h-2.5 w-2.5 rounded-full bg-[var(--status-urgent-text)] ring-2 ring-[var(--surface)]" />
            )}
          </button>

          {showNotifMenu && (
            <div className="absolute right-0 z-50 mt-2 w-80 rounded-[12px] border border-line bg-surface py-1 shadow-modal sm:w-96">
              <div className="flex items-center justify-between border-b border-line px-4 py-3">
                <div className="flex items-center gap-2">
                  <span className="text-sm font-semibold text-ink">Alerts</span>
                  {unreadList.length > 0 && (
                    <span className="status-urgent rounded-[8px] px-2 py-0.5 text-[12px] font-semibold">
                      {unreadList.length} new
                    </span>
                  )}
                </div>
                <button
                  type="button"
                  onClick={() => setShowNotifMenu(false)}
                  className="text-sm font-medium text-muted hover:text-ink"
                >
                  Close
                </button>
              </div>

              <div className="max-h-80 divide-y divide-[var(--border)] overflow-y-auto">
                {notifications.length === 0 ? (
                  <div className="py-8 text-center text-sm text-muted">
                    No active notifications.
                  </div>
                ) : (
                  notifications.map((notif) => (
                    <div
                      key={notif.id}
                      className={`flex items-start gap-3 p-3.5 ${
                        !notif.read ? 'bg-[var(--accent-soft)]' : ''
                      }`}
                    >
                      <div className="min-w-0 flex-1">
                        <div className="text-sm font-semibold leading-snug text-ink">
                          {notif.title}
                        </div>
                        <div className="mt-0.5 line-clamp-2 text-[13px] text-muted">
                          {notif.message}
                        </div>
                      </div>
                      {!notif.read && (
                        <button
                          type="button"
                          onClick={() => handleMarkRead(notif.id)}
                          className="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-[8px] text-muted hover:bg-surface hover:text-primary"
                          title="Mark as read"
                          aria-label="Mark notification as read"
                        >
                          <CheckCircle className="h-5 w-5" strokeWidth={2} />
                        </button>
                      )}
                    </div>
                  ))
                )}
              </div>
            </div>
          )}
        </div>
      </div>
    </header>
  );
};
