import React, { useState } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import {
  AlertCircle,
  ArrowLeft,
  ArrowRight,
  KeyRound,
  LockKeyhole,
  Mail,
  Phone,
  Stethoscope,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../components/ui/Toast';
import { ThemeToggle } from '../components/ui/ThemeToggle';
import { FacilityRole } from '../types';
import { getErrorMessage } from '../lib/api';

export const LoginPage: React.FC = () => {
  const navigate = useNavigate();
  const { loginWithEmail, loginWithOtp, requestOtp } = useAuth();
  const { success, error: toastError } = useToast();

  const [loginMethod, setLoginMethod] = useState<'email' | 'otp'>('email');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [phone, setPhone] = useState('');
  const [otp, setOtp] = useState('');
  const [otpRequested, setOtpRequested] = useState(false);
  const [role, setRole] = useState<FacilityRole>('PHC');
  const [isLoading, setIsLoading] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsLoading(true);
    setErrorMsg(null);
    try {
      if (loginMethod === 'email') {
        await loginWithEmail(email.trim(), password, role);
        success('Signed in successfully');
        navigate('/app/dashboard');
        return;
      }

      if (!otpRequested) {
        if (!phone.trim()) {
          setErrorMsg('Enter your registered 10-digit mobile number');
          return;
        }
        await requestOtp(phone.trim(), role);
        setOtpRequested(true);
        success('Verification code generated.');
        return;
      }

      if (!/^\d{6}$/.test(otp)) {
        setErrorMsg('Enter the six-digit verification code');
        return;
      }
      await loginWithOtp(phone.trim(), otp, role);
      success('Signed in successfully');
      navigate('/app/dashboard');
    } catch (error: unknown) {
      const msg = getErrorMessage(
        error,
        'Unable to sign in. Please verify your credentials and facility role.',
      );
      setErrorMsg(msg);
      toastError(msg);
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <div className="flex min-h-screen items-center justify-center bg-canvas p-4 font-sans text-ink sm:p-8">
      <div className="w-full max-w-[460px]">
        <div className="mb-5 flex items-center justify-between gap-3">
          <Link
            to="/"
            className="inline-flex min-h-[48px] items-center gap-2 rounded-[8px] px-2 text-sm font-semibold text-muted hover:text-ink"
          >
            <ArrowLeft className="h-[20px] w-[20px]" strokeWidth={2} />
            <span>Back to home</span>
          </Link>
          <ThemeToggle compact />
        </div>

        <div className="surface-card space-y-6 p-6 sm:p-8">
          <div className="flex items-center gap-3 border-b border-line pb-4">
            <img
              src="/app_icon.svg"
              alt="ArogyaSathi logo"
              className="h-11 w-11 rounded-[10px] border border-line"
            />
            <div>
              <div className="font-serif text-[20px] font-semibold leading-tight text-ink">
                ArogyaSathi
              </div>
              <div className="text-sm text-muted">Facility sign in</div>
            </div>
          </div>

          <div>
            <h1 className="font-serif text-[28px] font-semibold text-ink">
              Facility Sign In
            </h1>
            <p className="mt-1 text-base text-muted">
              Sign in to your facility account.
            </p>
          </div>

          {errorMsg && (
            <div
              role="alert"
              className="status-urgent flex items-start gap-2.5 rounded-[8px] p-3.5 text-sm font-medium"
            >
              <AlertCircle className="mt-0.5 h-5 w-5 shrink-0" strokeWidth={2} />
              <span>{errorMsg}</span>
            </div>
          )}

          <form onSubmit={handleSubmit} className="space-y-5">
            {/* Facility Role Switcher */}
            <div>
              <label className="mb-2 block text-sm font-semibold text-ink">Facility</label>
              <div className="grid grid-cols-1 gap-2 rounded-[8px] border border-line bg-[var(--surface-subtle)] p-1 sm:grid-cols-2">
                {(
                  [
                    ['PHC', 'Primary Health Centre (PHC)'],
                    ['SUBCENTRE', 'Sub-Centre (SC)'],
                  ] as const
                ).map(([value, label]) => {
                  const isSelected = role === value;
                  return (
                    <button
                      key={value}
                      type="button"
                      onClick={() => {
                        setRole(value);
                        setLoginMethod('email');
                        setOtpRequested(false);
                        setOtp('');
                        setErrorMsg(null);
                      }}
                      className={`min-h-[48px] rounded-[6px] px-3 py-2 text-sm font-semibold transition-colors ${
                        isSelected
                          ? 'bg-[var(--accent)] text-[var(--accent-text)]'
                          : 'text-muted hover:text-ink'
                      }`}
                    >
                      {label}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Login Method Toggle */}
            <div>
              <label className="mb-2 block text-sm font-semibold text-ink">
                Sign-in method
              </label>
              <div className="grid grid-cols-2 gap-2 rounded-[8px] border border-line bg-[var(--surface-subtle)] p-1">
                {(
                  [
                    ['email', 'Email & Password'],
                    ['otp', 'Mobile OTP'],
                  ] as const
                ).map(([value, label]) => {
                  const isSelected = loginMethod === value;
                  return (
                    <button
                      key={value}
                      type="button"
                      onClick={() => {
                        setLoginMethod(value);
                        setOtpRequested(false);
                        setOtp('');
                        setErrorMsg(null);
                      }}
                      className={`min-h-[48px] rounded-[6px] px-3 py-2 text-sm font-semibold transition-colors ${
                        isSelected
                          ? 'bg-[var(--accent)] text-[var(--accent-text)]'
                          : 'text-muted hover:text-ink'
                      }`}
                    >
                      {label}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Form Inputs (Single Column, Large 48px+) */}
            {loginMethod === 'email' ? (
              <div className="space-y-4">
                <div>
                  <label htmlFor="login-email" className="mb-1.5 block text-sm font-semibold text-ink">
                    Email address
                  </label>
                  <div className="relative">
                    <Mail
                      className="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-muted"
                      strokeWidth={2}
                    />
                    <input
                      id="login-email"
                      type="email"
                      required
                      aria-invalid={Boolean(errorMsg)}
                      autoComplete="username"
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      placeholder="name@facility.org"
                      className="min-h-[48px] w-full rounded-[8px] border border-line bg-surface py-3 pl-11 pr-4 text-base text-ink outline-none focus:border-[var(--accent)]"
                    />
                  </div>
                </div>

                <div>
                  <label htmlFor="login-password" className="mb-1.5 block text-sm font-semibold text-ink">
                    Password
                  </label>
                  <div className="relative">
                    <LockKeyhole
                      className="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-muted"
                      strokeWidth={2}
                    />
                    <input
                      id="login-password"
                      type="password"
                      required
                      aria-invalid={Boolean(errorMsg)}
                      autoComplete="current-password"
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="••••••••••••"
                      className="min-h-[48px] w-full rounded-[8px] border border-line bg-surface py-3 pl-11 pr-4 text-base text-ink outline-none focus:border-[var(--accent)]"
                    />
                  </div>
                </div>
              </div>
            ) : (
              <div className="space-y-4">
                <div>
                  <label htmlFor="login-phone" className="mb-1.5 block text-sm font-semibold text-ink">
                    Mobile number
                  </label>
                  <div className="relative">
                    <Phone
                      className="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-muted"
                      strokeWidth={2}
                    />
                    <input
                      id="login-phone"
                      type="tel"
                      required
                      aria-invalid={Boolean(errorMsg)}
                      autoComplete="tel"
                      value={phone}
                      onChange={(e) => setPhone(e.target.value)}
                      placeholder="10-digit mobile number"
                      disabled={otpRequested}
                      className="min-h-[48px] w-full rounded-[8px] border border-line bg-surface py-3 pl-11 pr-4 text-base text-ink outline-none focus:border-[var(--accent)] disabled:opacity-60"
                    />
                  </div>
                </div>

                {otpRequested && (
                  <div className="space-y-2">
                    <label htmlFor="login-otp" className="block text-sm font-semibold text-ink">
                      Verification code
                    </label>
                    <div className="relative">
                      <KeyRound
                        className="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-muted"
                        strokeWidth={2}
                      />
                      <input
                        id="login-otp"
                        type="text"
                        required
                        aria-invalid={Boolean(errorMsg)}
                        inputMode="numeric"
                        pattern="[0-9]{6}"
                        maxLength={6}
                        value={otp}
                        onChange={(e) => setOtp(e.target.value.replace(/\D/g, '').slice(0, 6))}
                        placeholder="••••••"
                        className="min-h-[48px] w-full rounded-[8px] border border-line bg-surface py-3 pl-11 pr-4 text-center font-mono text-lg font-bold tracking-[0.35em] text-ink outline-none focus:border-[var(--accent)]"
                      />
                    </div>
                    <button
                      type="button"
                      onClick={() => {
                        setOtpRequested(false);
                        setOtp('');
                      }}
                      className="min-h-[40px] text-sm font-semibold text-primary underline"
                    >
                      Change mobile number
                    </button>
                  </div>
                )}
              </div>
            )}

            <button
              type="submit"
              disabled={isLoading}
              className="flex min-h-[52px] w-full items-center justify-center gap-2 rounded-[8px] bg-[var(--accent)] px-5 py-3 text-base font-semibold text-[var(--accent-text)] transition-colors hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-60"
            >
              {isLoading ? (
                <div className="h-5 w-5 animate-spin rounded-full border-2 border-current border-t-transparent" />
              ) : (
                <Stethoscope className="h-[22px] w-[22px]" strokeWidth={2} />
              )}
              <span>
                {isLoading
                  ? 'Signing in...'
                  : loginMethod === 'email'
                    ? 'Sign in'
                    : otpRequested
                      ? 'Verify Code & Enter'
                      : 'Send Verification Code'}
              </span>
              {!isLoading && <ArrowRight className="h-[20px] w-[20px]" strokeWidth={2} />}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
};

export default LoginPage;
