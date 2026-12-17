import { useEffect, useState, type FormEvent } from 'react';
import { leaveService } from '../../services/leaveService';
import type { Department, Employee, LeaveRole } from '../../types/leave';

const HR_ROLES: LeaveRole[] = ['HR_STAFF', 'HR_ADMIN', 'SYSTEM_ADMIN'];
const ADMIN_ROLES: LeaveRole[] = ['SYSTEM_ADMIN'];

export function EmployeeRoster({ role, onSelectEmployee }: { role: LeaveRole; onSelectEmployee: (employee: Employee) => void }) {
  const [employees, setEmployees] = useState<Employee[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [showForm, setShowForm] = useState(false);
  const [showDepartmentForm, setShowDepartmentForm] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  async function load() {
    setEmployees(await leaveService.employees());
  }
  useEffect(() => { void load().catch((reason) => setError(reason.message)); if (HR_ROLES.includes(role)) void leaveService.departments().then(setDepartments).catch(() => setDepartments([])); }, [role]);

  async function addEmployee(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true); setError(''); setMessage('');
    const form = event.currentTarget;
    const data = new FormData(form);
    try {
      await leaveService.createEmployee({
        employee_no: String(data.get('employee_no') || ''), full_name: String(data.get('full_name') || ''),
        position_title: String(data.get('position_title') || ''), employment_status: String(data.get('employment_status') || 'PERMANENT'),
        date_hired: String(data.get('date_hired') || ''), department_id: String(data.get('department_id') || '') || null,
        salary_grade: String(data.get('salary_grade') || '') ? Number(data.get('salary_grade')) : null,
        explicit_leave_rule: String(data.get('explicit_leave_rule') || '') || null,
      });
      form.reset(); setShowForm(false); setMessage('Employee record added.'); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to add employee.'); }
    finally { setBusy(false); }
  }

  async function addDepartment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(''); setMessage('');
    const data = new FormData(event.currentTarget);
    try {
      await leaveService.createDepartment({ code: String(data.get('code') || ''), name: String(data.get('name') || ''), head_employee_id: String(data.get('head_employee_id') || '') || null });
      setShowDepartmentForm(false); setMessage('Department added.');
      const nextDepartments = await leaveService.departments();
      setDepartments(nextDepartments); await load();
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to add department.'); }
    finally { setBusy(false); }
  }

  async function importCsv(file?: File) {
    if (!file) return;
    setBusy(true); setError(''); setMessage('');
    try { const result = await leaveService.importOpeningBalances(file); setMessage(`${result.imported} opening balance row(s) imported.`); }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to import opening balances.'); }
    finally { setBusy(false); }
  }

  const template = 'employee_no,cut_off_date,vl,sl,event_type,remarks\n';
  const templateUrl = `data:text/csv;charset=utf-8,${encodeURIComponent(template)}`;

  return <section className="leave-panel">
    <div className="leave-panel-heading"><div><h2>Employee roster &amp; opening balances</h2><p>Roster fields support future personnel and biometric system integration. Salary grade is metadata only.</p></div>
      {HR_ROLES.includes(role) && <div className="leave-actions">{ADMIN_ROLES.includes(role) && <button className="btn btn-secondary" onClick={() => setShowDepartmentForm((value) => !value)}>{showDepartmentForm ? 'Close department form' : 'Add department'}</button>}<button className="btn btn-primary" onClick={() => setShowForm((value) => !value)}>{showForm ? 'Close form' : 'Add employee'}</button></div>}
    </div>
    {showDepartmentForm && <form className="leave-form leave-employee-form" onSubmit={addDepartment}><label>Department code<input name="code" required maxLength={32} /></label><label>Department name<input name="name" required maxLength={160} /></label><label>Department head<select name="head_employee_id"><option value="">No head assigned</option>{employees.map((employee) => <option key={employee.id} value={employee.id}>{employee.employee_no} · {employee.full_name}</option>)}</select><small>Assigning a head links that employee to this department.</small></label><button className="btn btn-primary" disabled={busy}>Save department</button></form>}
    {HR_ROLES.includes(role) && <div className="leave-import-row"><div><strong>Opening balance import</strong><p>CSV columns: employee_no, cut_off_date, vl, sl. Duplicate openings require OPENING_ADJUSTMENT with remarks.</p></div><a className="btn btn-outline" href={templateUrl} download="leave-opening-balance-template.csv">Download CSV template</a><label className="btn btn-secondary">Import CSV<input className="sr-only" type="file" accept=".csv,text/csv" onChange={(event) => void importCsv(event.target.files?.[0])} disabled={busy} /></label></div>}
    {showForm && <form className="leave-form leave-employee-form" onSubmit={addEmployee}>
      <label>Employee number<input name="employee_no" required maxLength={40} /></label><label>Full name<input name="full_name" required maxLength={200} /></label>
      <label>Department<select name="department_id"><option value="">Select department</option>{departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}</select></label>
      <label>Position title<input name="position_title" maxLength={160} /></label>
      <label>Employment arrangement<select name="employment_status">{['PERMANENT', 'TEMPORARY', 'COTERMINOUS', 'FIXED_TERM', 'CONTRACTUAL', 'CASUAL', 'SUBSTITUTE', 'JOB_ORDER', 'COS'].map((value) => <option key={value}>{value}</option>)}</select></label>
      <label>Date hired<input type="date" name="date_hired" required /></label><label>Salary grade (optional metadata)<input type="number" name="salary_grade" min="1" max="40" /></label>
      <label className="leave-form-wide">Explicit contract leave rule (JO/COS only)<input name="explicit_leave_rule" maxLength={300} placeholder="CSC_STANDARD_1_25 when the contract adopts standard accrual" /><small>Other contract rules need manual HR review before accrual can be posted.</small></label>
      <button className="btn btn-primary" disabled={busy}>Save employee</button>
    </form>}
    {error && <div className="alert alert-error">{error}</div>}{message && <div className="alert alert-success">{message}</div>}
    <div className="leave-ledger-scroll"><table className="leave-table"><thead><tr><th>Employee No.</th><th>Name</th><th>Department</th><th>Position</th><th>Arrangement</th><th>Status</th><th></th></tr></thead><tbody>
      {employees.map((employee) => <tr key={employee.id}><td>{employee.employee_no}</td><td>{employee.full_name}</td><td>{departments.find((d) => d.id === employee.department_id)?.name || '—'}</td><td>{employee.position_title || '—'}</td><td>{employee.employment_status}{['JOB_ORDER', 'COS'].includes(employee.employment_status) && <small className="leave-row-note">No standard automatic accrual</small>}</td><td>{employee.is_active ? 'Active' : 'Inactive'}</td><td><button className="btn btn-outline btn-sm" onClick={() => onSelectEmployee(employee)}>View leave card</button></td></tr>)}
      {!employees.length && <tr><td colSpan={7} className="leave-empty">No employees are visible for this account.</td></tr>}
    </tbody></table></div>
  </section>;
}
