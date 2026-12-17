import { useEffect, useMemo, useState } from 'react';
import { leaveService } from '../../services/leaveService';
import { decimal3 } from '../../utils/decimal';
import type { Employee, LeaveRole, MonthlyEmployeeInput, MonthlyPreviewRow } from '../../types/leave';

const currentPeriod = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Manila', year: 'numeric', month: '2-digit' }).format(new Date());

export function MonthlyBatchClose({ employees, role }: { employees: Employee[]; role: LeaveRole }) {
  const [period, setPeriod] = useState(currentPeriod());
  const [selected, setSelected] = useState<string[]>([]);
  const [values, setValues] = useState<Record<string, { lwop: string; tardiness: string; undertime: string }>>({});
  const [preview, setPreview] = useState<MonthlyPreviewRow[]>([]);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const canClose = role === 'HR_STAFF' || role === 'HR_ADMIN' || role === 'SYSTEM_ADMIN';

  useEffect(() => {
    setValues((current) => Object.fromEntries(employees.map((employee) => [employee.id, current[employee.id] || { lwop: '0.000', tardiness: '0', undertime: '0' }])));
  }, [employees]);

  const selectedEmployees = useMemo(() => employees.filter((employee) => selected.includes(employee.id)), [employees, selected]);
  function update(id: string, key: 'lwop' | 'tardiness' | 'undertime', value: string) {
    setPreview([]);
    setValues((current) => ({ ...current, [id]: { ...(current[id] || { lwop: '0.000', tardiness: '0', undertime: '0' }), [key]: value } }));
  }
  function payload(): MonthlyEmployeeInput[] {
    return selectedEmployees.map((employee) => ({ employee_id: employee.id, lwop_days: values[employee.id]?.lwop || '0.000', tardiness_minutes: Number(values[employee.id]?.tardiness || 0), undertime_minutes: Number(values[employee.id]?.undertime || 0) }));
  }
  async function runPreview() {
    setBusy(true); setError(''); setMessage('');
    try { const result = await leaveService.previewBatch(period, payload()); setPreview(result.rows); }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to preview batch.'); }
    finally { setBusy(false); }
  }
  async function closeBatch() {
    setBusy(true); setError(''); setMessage('');
    try { const result = await leaveService.closeBatch(period, payload()); setPreview(result.rows); setMessage(`Monthly batch for ${period} posted. Re-running the same period will not double-credit employees.`); }
    catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to close batch.'); }
    finally { setBusy(false); }
  }
  async function uploadCsv(file?: File) {
    if (!file) return;
    setError(''); setMessage('');
    try {
      const lines = (await file.text()).trim().split(/\r?\n/);
      const headers = (lines.shift() || '').split(',').map((value) => value.trim().toLowerCase());
      const index = (key: string) => headers.indexOf(key);
      const required = ['employee_no', 'lwop_days', 'tardiness_minutes', 'undertime_minutes'];
      if (required.some((key) => index(key) < 0)) throw new Error(`CSV columns required: ${required.join(', ')}.`);
      const byNo = new Map(employees.map((employee) => [employee.employee_no, employee]));
      const importValues: Record<string, { lwop: string; tardiness: string; undertime: string }> = {};
      const importIds: string[] = [];
      lines.filter(Boolean).forEach((line, row) => {
        const cells = line.split(',').map((value) => value.trim());
        const employee = byNo.get(cells[index('employee_no')] || '');
        if (!employee) throw new Error(`CSV row ${row + 2}: employee_no was not found.`);
        importValues[employee.id] = { lwop: cells[index('lwop_days')] || '0.000', tardiness: cells[index('tardiness_minutes')] || '0', undertime: cells[index('undertime_minutes')] || '0' };
        importIds.push(employee.id);
      });
      setValues((current) => ({ ...current, ...importValues }));
      setSelected([...new Set([...selected, ...importIds])]);
      setPreview([]);
      setMessage(`${importIds.length} attendance row(s) loaded for preview.`);
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to read attendance CSV.'); }
  }

  const csvTemplate = 'employee_no,lwop_days,tardiness_minutes,undertime_minutes\n';
  const templateUrl = `data:text/csv;charset=utf-8,${encodeURIComponent(csvTemplate)}`;

  return <section className="leave-panel">
    <div className="leave-panel-heading"><div><h2>Monthly batch close</h2><p>Enter or import monthly attendance, review CSC conversions, then post once for the selected period.</p></div></div>
    <div className="leave-batch-toolbar"><label>Period<input type="month" value={period} onChange={(event) => { setPeriod(event.target.value); setPreview([]); }} /></label><label className="btn btn-secondary">Upload attendance CSV<input className="sr-only" type="file" accept=".csv,text/csv" onChange={(event) => void uploadCsv(event.target.files?.[0])} /></label><a className="btn btn-outline" href={templateUrl} download="monthly-attendance-template.csv">Download template</a><span className="leave-batch-count">{selected.length} selected</span></div>
    {error && <div className="alert alert-error">{error}</div>}{message && <div className="alert alert-success">{message}</div>}
    <div className="leave-ledger-scroll"><table className="leave-table leave-batch-table"><thead><tr><th><input type="checkbox" aria-label="Select all employees" checked={employees.length > 0 && selected.length === employees.length} onChange={(event) => { setSelected(event.target.checked ? employees.map((employee) => employee.id) : []); setPreview([]); }} /></th><th>Employee</th><th>Arrangement</th><th>LWOP days</th><th>Tardiness minutes</th><th>Undertime minutes</th></tr></thead><tbody>
      {employees.map((employee) => <tr key={employee.id}><td><input type="checkbox" aria-label={`Select ${employee.full_name}`} checked={selected.includes(employee.id)} onChange={(event) => { setSelected((current) => event.target.checked ? [...current, employee.id] : current.filter((id) => id !== employee.id)); setPreview([]); }} /></td><td>{employee.employee_no} · {employee.full_name}</td><td>{employee.employment_status}{['JOB_ORDER', 'COS'].includes(employee.employment_status) && <small className="leave-row-note">No automatic accrual without an approved contract rule</small>}</td><td><input aria-label="LWOP days" type="number" min="0" max="30" step="0.5" value={values[employee.id]?.lwop || '0.000'} onChange={(event) => update(employee.id, 'lwop', event.target.value)} /></td><td><input aria-label="Tardiness minutes" type="number" min="0" value={values[employee.id]?.tardiness || '0'} onChange={(event) => update(employee.id, 'tardiness', event.target.value)} /></td><td><input aria-label="Undertime minutes" type="number" min="0" value={values[employee.id]?.undertime || '0'} onChange={(event) => update(employee.id, 'undertime', event.target.value)} /></td></tr>)}
    </tbody></table></div>
    <div className="leave-actions leave-batch-actions"><button className="btn btn-secondary" onClick={() => void runPreview()} disabled={busy || !selected.length}>{busy ? 'Working…' : 'Preview conversions'}</button>{canClose && <button className="btn btn-primary" onClick={() => void closeBatch()} disabled={busy || !selected.length || !preview.length}>Run Monthly Accrual</button>}</div>
    {preview.length > 0 && <div className="leave-result-card"><h3>Conversion preview · {period}</h3><div className="leave-ledger-scroll"><table className="leave-table"><thead><tr><th>Employee</th><th>Accrual</th><th>LWOP adjustment</th><th>Tardiness</th><th>Undertime</th><th>VL net</th><th>SL net</th><th>Result</th></tr></thead><tbody>
      {preview.map((row) => <tr key={row.employee_id}><td>{row.employee_no} · {row.full_name}</td>{row.eligible ? <><td>{decimal3(row.monthly_credit || '0')}</td><td>{decimal3(row.lwop_adjustment || '0')}</td><td>{decimal3(row.tardiness_days || '0')}</td><td>{decimal3(row.undertime_days || '0')}</td><td>{decimal3(row.vl_net_delta || '0')}</td><td>{decimal3(row.sl_net_delta || '0')}</td><td>{row.already_posted ? 'Already posted' : row.posted ? 'Posted' : 'Ready'}</td></> : <td colSpan={7} className="leave-warning-cell">{row.reason}</td>}</tr>)}
    </tbody></table></div><p className="muted">Tardiness and undertime reduce VL. JO/COS without a configured contract leave rule are listed as ineligible.</p></div>}
  </section>;
}
