import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { ApiError } from '../../services/apiClient';
import { leaveService } from '../../services/leaveService';
import type { Department, Employee, LeaveApplication, LeaveType, LeaveUser } from '../../types/leave';
import { EmployeeLeaveCard } from './EmployeeLeaveCard';
import { EmployeeRoster } from './EmployeeRoster';
import { LeaveApplications } from './LeaveApplications';
import { LeaveCalculator } from './LeaveCalculator';
import { MonthlyBatchClose } from './MonthlyBatchClose';

type Section = 'dashboard' | 'calculator' | 'roster' | 'applications' | 'monthly-close' | 'card';
const SECTIONS: Array<{ id: Section; label: string }> = [
  { id: 'dashboard', label: 'Overview' }, { id: 'calculator', label: 'Calculator & forecast' },
  { id: 'roster', label: 'Employees' }, { id: 'applications', label: 'Applications' },
  { id: 'monthly-close', label: 'Monthly batch close' }, { id: 'card', label: 'Employee leave card' },
];
const HR_ROLES = new Set(['HR_STAFF', 'HR_ADMIN', 'SYSTEM_ADMIN']);

function sectionFromPath(): Section {
  const value = window.location.pathname.split('/').filter(Boolean)[1] as Section | undefined;
  return SECTIONS.some((row) => row.id === value) ? value! : 'dashboard';
}

function LoginPanel({ onSuccess }: { onSuccess: (user: LeaveUser) => void }) {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError('');
    const data = new FormData(event.currentTarget);
    try { onSuccess(await leaveService.login(String(data.get('username') || ''), String(data.get('password') || ''))); }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to sign in.'); }
    finally { setBusy(false); }
  }
  return <div className="leave-login-wrap"><form className="card leave-login" onSubmit={submit}>
    <span className="leave-eyebrow">Separate HRMIS service</span><h1>Leave Management</h1><p>Sign in with your HRMIS account. Your session is stored in an HTTP-only cookie.</p>
    <label>Username or email<input name="username" autoComplete="username" required /></label><label>Password<input type="password" name="password" autoComplete="current-password" required /></label>
    {error && <div className="alert alert-error">{error}</div>}<button className="btn btn-primary" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
    <small>Local backend: {import.meta.env.VITE_API_BASE_URL || 'http://localhost:8000/api/v1'}</small>
  </form></div>;
}

export function LeaveDashboard() {
  const [user, setUser] = useState<LeaveUser | null>(null);
  const [section, setSection] = useState<Section>(sectionFromPath);
  const [employees, setEmployees] = useState<Employee[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [leaveTypes, setLeaveTypes] = useState<LeaveType[]>([]);
  const [applications, setApplications] = useState<LeaveApplication[]>([]);
  const [selectedEmployeeId, setSelectedEmployeeId] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const reload = useCallback(async () => {
    const [employeeRows, appRows, typeRows, departmentRows] = await Promise.all([leaveService.employees(), leaveService.applications(), leaveService.leaveTypes(), leaveService.departments()]);
    setEmployees(employeeRows); setApplications(appRows); setLeaveTypes(typeRows); setDepartments(departmentRows);
    setSelectedEmployeeId((current) => current || user?.employee_id || employeeRows[0]?.id || null);
  }, [user]);

  useEffect(() => {
    let active = true;
    void leaveService.me().then((current) => {
      if (!active) return;
      setUser(current);
    }).catch((reason) => {
      if (!active) return;
      if (!(reason instanceof ApiError && reason.status === 401)) setError(reason instanceof Error ? reason.message : 'Unable to connect to the Leave API.');
    }).finally(() => { if (active) setLoading(false); });
    const onPopState = () => setSection(sectionFromPath());
    window.addEventListener('popstate', onPopState);
    const onAfterPrint = () => document.body.classList.remove('leave-print-mode');
    window.addEventListener('afterprint', onAfterPrint);
    return () => { active = false; window.removeEventListener('popstate', onPopState); window.removeEventListener('afterprint', onAfterPrint); document.body.classList.remove('leave-print-mode'); };
  }, []);

  useEffect(() => {
    if (!user) return;
    void reload().catch((reason) => setError(reason instanceof Error ? reason.message : 'Unable to load leave records.'));
  }, [user, reload]);

  const pendingCount = useMemo(() => applications.filter((app) => ['SUBMITTED', 'HR_CERTIFIED', 'RECOMMENDED'].includes(app.status)).length, [applications]);
  function navigate(next: Section) {
    setSection(next);
    const path = next === 'dashboard' ? '/leave' : `/leave/${next}`;
    window.history.pushState({}, '', path);
  }

  async function logout() {
    try { await leaveService.logout(); } catch { /* The local cookie may already be expired. */ }
    setUser(null); setEmployees([]); setApplications([]); setSection('dashboard'); window.history.pushState({}, '', '/leave');
  }

  if (loading) return <section className="card leave-loading">Connecting to Leave API…</section>;
  if (error && !user) return <section className="card leave-api-error"><h1>Leave API unavailable</h1><p>{error}</p><p>Start the local services with Docker Compose, then refresh this page.</p></section>;
  if (!user) return <LoginPanel onSuccess={(next) => { setError(''); setUser(next); }} />;

  const activeEmployee = employees.find((employee) => employee.id === selectedEmployeeId) || employees.find((employee) => employee.id === user.employee_id);
  return <div className="leave-module">
    <header className="leave-module-header"><div><span className="leave-eyebrow">Municipality of Anda · HRMIS</span><h1>Leave Management &amp; Leave Credits</h1><p>Signed in as {user.username} · {user.role.replace(/_/g, ' ')}</p></div><button className="btn btn-outline" onClick={() => void logout()}>Sign out</button></header>
    <nav className="leave-module-nav" aria-label="Leave management navigation">{SECTIONS.filter((item) => item.id !== 'monthly-close' || HR_ROLES.has(user.role)).map((item) => <button key={item.id} className={item.id === section ? 'active' : ''} onClick={() => navigate(item.id)}>{item.label}</button>)}</nav>
    {error && <div className="alert alert-error leave-connection-banner" role="alert">{error}<button type="button" onClick={() => { setError(''); void reload().catch((reason) => setError(reason.message)); }}>Retry</button></div>}

    {section === 'dashboard' && <section className="leave-overview">
      <div className="leave-overview-heading"><div><h2>Leave overview</h2><p>Private leave records are visible only to signed-in users with the correct employee or department scope.</p></div><button className="btn btn-primary" onClick={() => navigate('applications')}>Open applications</button></div>
      <div className="leave-kpis"><div><span>Visible employees</span><strong>{employees.length}</strong><small>Roster records in your scope</small></div><div><span>Pending applications</span><strong>{pendingCount}</strong><small>Submitted, certified, or recommended</small></div><div><span>Leave types</span><strong>{leaveTypes.length}</strong><small>Configured policy rows</small></div></div>
      {!activeEmployee && user.role !== 'EMPLOYEE' && <div className="leave-result-card"><h3>Start with the roster</h3><p>Add an employee and import verified opening VL and SL balances before submitting applications or closing a monthly batch.</p><button className="btn btn-secondary" onClick={() => navigate('roster')}>Open employee roster</button></div>}
      {activeEmployee && <div className="leave-result-card"><div className="leave-overview-heading"><div><h3>{activeEmployee.full_name}</h3><p>{activeEmployee.employee_no} · {activeEmployee.position_title || activeEmployee.employment_status}</p></div><button className="btn btn-outline" onClick={() => navigate('card')}>View leave card</button></div><p className="muted">Current credits come from posted ledger rows. Open the calculator for a what-if verification estimate.</p></div>}
    </section>}
    {section === 'calculator' && <LeaveCalculator key={activeEmployee?.id || 'empty'} employee={activeEmployee} />}
    {section === 'roster' && <EmployeeRoster role={user.role} onSelectEmployee={(employee) => { setSelectedEmployeeId(employee.id); navigate('card'); }} />}
    {section === 'applications' && <LeaveApplications userRole={user.role} userEmployeeId={user.employee_id} employees={employees} departments={departments} leaveTypes={leaveTypes} applications={applications} reload={reload} />}
    {section === 'monthly-close' && HR_ROLES.has(user.role) && <MonthlyBatchClose employees={employees} role={user.role} />}
    {section === 'card' && <EmployeeLeaveCard employees={employees} departments={departments} initialEmployeeId={selectedEmployeeId || user.employee_id} />}
    <footer className="leave-module-footer">Leave credits are calculated from configured CSC lookup rows and posted ledger events. Contact HR for certification of official balances.</footer>
  </div>;
}
