import React, { useState, useEffect, useCallback } from 'react';
import { NavLink, Outlet } from 'react-router-dom';
import { BarChart3, CalendarDays, LayoutDashboard, Menu, UserCheck } from 'lucide-react';
import { Sidebar } from './Sidebar';
import { Navbar } from './Navbar';
import { FacilityRegistrationModal } from './FacilityRegistrationModal';
import { useAuth } from '../context/AuthContext';
import { NotificationItem } from '../types';
import { api } from '../lib/api';

export const Layout: React.FC = () => {
  const { needsFacilityRegistration } = useAuth();
  const [isRegisterModalOpen, setIsRegisterModalOpen] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);

  useEffect(() => {
    if (needsFacilityRegistration) {
      setIsRegisterModalOpen(true);
    }
  }, [needsFacilityRegistration]);

  const loadNotifications = useCallback(async () => {
    try {
      const data = await api.getNotifications();
      setNotifications(data);
    } catch (error: unknown) {
      console.warn('Unable to refresh workspace notifications.', error);
    }
  }, []);

  useEffect(() => {
    loadNotifications();
    const interval = setInterval(loadNotifications, 30000);
    return () => clearInterval(interval);
  }, [loadNotifications]);

  const unreadCount = notifications.filter((n) => !n.read).length;

  return (
    <div className="flex h-screen overflow-hidden bg-canvas font-sans text-ink">
      {/* Desktop Sidebar */}
      <div className="hidden shrink-0 lg:flex">
        <Sidebar
          onOpenRegisterModal={() => setIsRegisterModalOpen(true)}
          unreadCount={unreadCount}
        />
      </div>

      {/* Mobile Drawer Overlay */}
      {mobileMenuOpen && (
        <div className="fixed inset-0 z-50 flex lg:hidden">
          <div
            className="fixed inset-0 bg-black/45 animate-fade-in"
            onClick={() => setMobileMenuOpen(false)}
            aria-hidden="true"
          />
          <div className="relative z-10 flex h-full w-[276px] flex-col">
            <Sidebar
              onOpenRegisterModal={() => {
                setMobileMenuOpen(false);
                setIsRegisterModalOpen(true);
              }}
              unreadCount={unreadCount}
              onNavigate={() => setMobileMenuOpen(false)}
            />
          </div>
        </div>
      )}

      {/* Main Content Area */}
      <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
        <Navbar
          onToggleMobileMenu={() => setMobileMenuOpen(true)}
          notifications={notifications}
          onRefreshNotifications={loadNotifications}
        />

        <main className="flex-1 overflow-y-auto pb-20 lg:pb-0">
          <div className="mx-auto w-full max-w-[1440px] p-4 sm:p-6">
            <Outlet />
          </div>
        </main>
      </div>

      {/* Mobile-First Bottom Navigation */}
      <nav
        aria-label="Mobile quick navigation"
        className="fixed bottom-0 left-0 right-0 z-40 grid grid-cols-5 border-t border-line bg-surface lg:hidden"
      >
        {[
          { to: '/app/dashboard', label: 'Home', icon: LayoutDashboard },
          { to: '/app/analysis', label: 'Analysis', icon: BarChart3 },
          { to: '/app/calendar', label: 'Calendar', icon: CalendarDays },
          { to: '/app/asha-profiler', label: 'ASHAs', icon: UserCheck },
        ].map((item) => {
          const Icon = item.icon;
          return (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                `flex min-h-[60px] flex-col items-center justify-center gap-0.5 text-[12px] font-medium ${
                  isActive ? 'text-primary font-semibold' : 'text-muted'
                }`
              }
            >
              <Icon className="h-[22px] w-[22px]" strokeWidth={2} />
              <span>{item.label}</span>
            </NavLink>
          );
        })}
        <button
          type="button"
          onClick={() => setMobileMenuOpen(true)}
          className="flex min-h-[60px] flex-col items-center justify-center gap-0.5 text-[12px] font-medium text-muted"
          aria-label="More navigation options"
        >
          <Menu className="h-[22px] w-[22px]" strokeWidth={2} />
          <span>More</span>
        </button>
      </nav>

      {/* Facility Registration Modal */}
      <FacilityRegistrationModal
        isOpen={isRegisterModalOpen}
        onClose={() => setIsRegisterModalOpen(false)}
      />
    </div>
  );
};
