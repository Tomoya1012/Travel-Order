import { useEffect, useMemo, useState } from 'react';
import { leaveService } from '../../services/leaveService';
import { decimalUnits, formatDecimalUnits } from '../../utils/decimal';
import type { Department, Employee, LedgerEntry } from '../../types/leave';

export function EmployeeLeaveCard({ employees, departments, initialEmployeeId }: { employees: Employee[]; departments: Department[]; initialEmployeeId: string | null }) {
  const [employeeId, setEmployeeId] = useState(initialEmployeeId || employees[0]?.id || '');
  const [ledger, setLedger] = useState<LedgerEntry[]>([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const employee = employees.find((row) => row.id === employeeId);
  useEffect(() => { if (!employeeId && employees.length) setEmployeeId(initialEmployeeId || employees[0].id); }, [employeeId, employees, initialEmployeeId]);
  useEffect(() => { if (!employeeId) return; setBusy(true); void leaveService.ledger(employeeId).then(setLedger).catch((reason) => setError(reason.message)).finally(() => setBusy(false)); }, [employeeId]);

  const rows = useMemo(() => {
    let vl = 0n; let sl = 0n;
    return ledger.map((entry) => {
      vl += decimalUnits(entry.vl_delta); sl += decimalUnits(entry.sl_delta);
      return { entry, vl, sl };
    });
  }, [ledger]);
  const final = rows[rows.length - 1];

  function printCard() {
    document.body.classList.add('leave-print-mode');
    window.print();
  }

  return <section className="leave-panel">
    <div className="leave-panel-heading"><div><h2>Employee Leave Card</h2><p>Running VL, SL, other leave balances, ledger events, and remarks.</p></div><div className="leave-actions"><select aria-label="Select employee" value={employeeId} onChange={(event) => setEmployeeId(event.target.value)}>{employees.map((row) => <option key={row.id} value={row.id}>{row.employee_no} · {row.full_name}</option>)}</select><button className="btn btn-primary" disabled={!employee || busy} onClick={printCard}>Print leave card</button></div></div>
    {error && <div className="alert alert-error">{error}</div>}
    {employee && <>
      <div className="leave-kpis"><div><span>Vacation Leave</span><strong>{formatDecimalUnits(final?.vl || 0n)}</strong><small>Days</small></div><div><span>Sick Leave</span><strong>{formatDecimalUnits(final?.sl || 0n)}</strong><small>Days</small></div><div><span>Total VL + SL</span><strong>{formatDecimalUnits((final?.vl || 0n) + (final?.sl || 0n))}</strong><small>Days</small></div></div>
      <div className="leave-ledger-scroll"><table className="leave-table"><thead><tr><th>Effective date</th><th>Period</th><th>Event</th><th>VL Δ</th><th>SL Δ</th><th>Other Δ</th><th>Running VL</th><th>Running SL</th><th>Running total</th><th>Remarks</th></tr></thead><tbody>
        {rows.map(({ entry, vl, sl }) => <tr key={entry.id}><td>{entry.effective_date}</td><td>{entry.period_ym || '—'}</td><td>{entry.event_type}</td><td>{formatDecimalUnits(decimalUnits(entry.vl_delta))}</td><td>{formatDecimalUnits(decimalUnits(entry.sl_delta))}</td><td>{formatDecimalUnits(decimalUnits(entry.other_delta))}</td><td>{formatDecimalUnits(vl)}</td><td>{formatDecimalUnits(sl)}</td><td>{formatDecimalUnits(vl + sl)}</td><td>{entry.remarks || '—'}</td></tr>)}
        {!rows.length && <tr><td colSpan={10} className="leave-empty">No ledger entries posted.</td></tr>}
      </tbody></table></div>
      <div className="leave-print-paper leave-card-print">
        <h1>EMPLOYEE LEAVE CARD</h1><p>Municipality of Anda, Pangasinan</p><div className="leave-print-employee"><span><b>Employee No.</b> {employee.employee_no}</span><span><b>Name</b> {employee.full_name}</span><span><b>Department</b> {departments.find((department) => department.id === employee.department_id)?.name || '—'}</span><span><b>Position</b> {employee.position_title || '—'}</span></div>
        <table className="leave-table"><thead><tr><th>Date</th><th>Period</th><th>Particulars</th><th>VL Δ</th><th>SL Δ</th><th>Other Δ</th><th>VL Balance</th><th>SL Balance</th><th>Total</th><th>Remarks</th></tr></thead><tbody>{rows.map(({ entry, vl, sl }) => <tr key={entry.id}><td>{entry.effective_date}</td><td>{entry.period_ym || '—'}</td><td>{entry.event_type}</td><td>{formatDecimalUnits(decimalUnits(entry.vl_delta))}</td><td>{formatDecimalUnits(decimalUnits(entry.sl_delta))}</td><td>{formatDecimalUnits(decimalUnits(entry.other_delta))}</td><td>{formatDecimalUnits(vl)}</td><td>{formatDecimalUnits(sl)}</td><td>{formatDecimalUnits(vl + sl)}</td><td>{entry.remarks || ''}</td></tr>)}</tbody></table>
        <div className="leave-print-totals"><span>Current VL: <b>{formatDecimalUnits(final?.vl || 0n)}</b></span><span>Current SL: <b>{formatDecimalUnits(final?.sl || 0n)}</b></span><span>Total VL + SL: <b>{formatDecimalUnits((final?.vl || 0n) + (final?.sl || 0n))}</b></span></div>
        <div className="leave-print-signatures"><span>Prepared by</span><span>Certified correct</span><span>Employee signature</span></div>
      </div>
    </>}
  </section>;
}
