import { useState, type FormEvent } from 'react';
import { leaveService } from '../../services/leaveService';
import { decimal3 } from '../../utils/decimal';
import type { CalculatorRequest, CalculatorResult, Employee } from '../../types/leave';

const todayManila = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Manila', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date());
const blankRequest = (employee?: Employee): CalculatorRequest => ({
  employment_status: employee?.employment_status || 'PERMANENT',
  start_date: employee?.date_hired || '2020-01-01',
  as_of_date: todayManila(),
  opening_vl: '0.000', opening_sl: '0.000', used_vl: '0.000', used_sl: '0.000', lwop_days: '0.000',
  tardiness_hours: 0, tardiness_minutes: 0, undertime_hours: 0, undertime_minutes: 0,
  forecast_months: 0, planned_vl: '0.000', planned_sl: '0.000',
});

const show = decimal3;

export function LeaveCalculator({ employee }: { employee?: Employee }) {
  const [form, setForm] = useState<CalculatorRequest>(() => blankRequest(employee));
  const [result, setResult] = useState<CalculatorResult | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const update = <K extends keyof CalculatorRequest>(key: K, value: CalculatorRequest[K]) => setForm((current) => ({ ...current, [key]: value }));

  async function calculate(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      setResult(await leaveService.calculate(form));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'Unable to calculate leave credits.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="leave-panel">
      <div className="leave-panel-heading">
        <div>
          <h2>Leave Credits Calculator &amp; Forecast</h2>
          <p>Verification estimate based on the selected service period and exact seeded CSC table rows.</p>
        </div>
        <button className="btn btn-outline" type="button" onClick={() => { setForm(blankRequest(employee)); setResult(null); setError(''); }}>Reset</button>
      </div>
      <form className="leave-form" onSubmit={calculate}>
        <div className="leave-form-section">
          <h3>Arrangement and service</h3>
          <div className="leave-form-grid">
            <label>Employment arrangement
              <select value={form.employment_status} onChange={(event) => update('employment_status', event.target.value)}>
                {['PERMANENT', 'TEMPORARY', 'COTERMINOUS', 'FIXED_TERM', 'CONTRACTUAL', 'CASUAL', 'SUBSTITUTE', 'JOB_ORDER', 'COS'].map((status) => <option key={status}>{status}</option>)}
              </select>
            </label>
            <label>Service start date<input type="date" value={form.start_date} onChange={(event) => update('start_date', event.target.value)} required /></label>
            <label>As-of date<input type="date" value={form.as_of_date} onChange={(event) => update('as_of_date', event.target.value)} required /></label>
          </div>
        </div>

        <div className="leave-form-section">
          <h3>Opening balances and approved usage</h3>
          <div className="leave-form-grid leave-form-grid-4">
            {([
              ['opening_vl', 'Opening VL'], ['opening_sl', 'Opening SL'], ['used_vl', 'Approved VL used'], ['used_sl', 'Approved SL used'],
            ] as const).map(([key, label]) => <label key={key}>{label} (days)<input type="number" min="0" step="0.001" value={form[key]} onChange={(event) => update(key, event.target.value)} /></label>)}
            <label>LWOP in one monthly period (days)<input type="number" min="0" max="30" step="0.5" value={form.lwop_days} onChange={(event) => update('lwop_days', event.target.value)} /><small>CSC table has exact half-day rows. Use a certified opening balance for LWOP history across multiple months.</small></label>
            <label>Tardiness (hours)<input type="number" min="0" max="8" step="1" value={form.tardiness_hours} onChange={(event) => update('tardiness_hours', Number(event.target.value))} /></label>
            <label>Tardiness (minutes)<input type="number" min="0" max="60" step="1" value={form.tardiness_minutes} onChange={(event) => update('tardiness_minutes', Number(event.target.value))} /></label>
            <label>Undertime (hours)<input type="number" min="0" max="8" step="1" value={form.undertime_hours} onChange={(event) => update('undertime_hours', Number(event.target.value))} /></label>
            <label>Undertime (minutes)<input type="number" min="0" max="60" step="1" value={form.undertime_minutes} onChange={(event) => update('undertime_minutes', Number(event.target.value))} /></label>
          </div>
        </div>

        <div className="leave-form-section">
          <h3>Forecast</h3>
          <div className="leave-form-grid leave-form-grid-4">
            <label>Horizon
              <select value={form.forecast_months} onChange={(event) => update('forecast_months', Number(event.target.value) as CalculatorRequest['forecast_months'])}>
                <option value={0}>None</option><option value={3}>+3 Mos</option><option value={6}>+6 Mos</option><option value={12}>+12 Mos</option>
              </select>
            </label>
            <label>Planned VL (days)<input type="number" min="0" step="0.001" value={form.planned_vl} onChange={(event) => update('planned_vl', event.target.value)} /></label>
            <label>Planned SL (days)<input type="number" min="0" step="0.001" value={form.planned_sl} onChange={(event) => update('planned_sl', event.target.value)} /></label>
            <div className="leave-inline-note">Forecast figures are estimates and do not post to the ledger.</div>
          </div>
        </div>

        <div className="leave-actions"><button className="btn btn-primary" disabled={busy}>{busy ? 'Calculating…' : 'Calculate balances'}</button></div>
      </form>
      {error && <div className="alert alert-error" role="alert">{error}</div>}

      {result && <div className="leave-results" aria-live="polite">
        {!result.covered && <div className="alert alert-warning">{result.arrangement}. Standard VL and SL accrual is not applied.</div>}
        <div className="leave-kpis">
          <div><span>VL Balance</span><strong>{show(result.vl_balance)}</strong><small>Days</small></div>
          <div><span>SL Balance</span><strong>{show(result.sl_balance)}</strong><small>Days</small></div>
          <div><span>Combined Remaining Credits</span><strong>{show(result.combined_remaining)}</strong><small>VL + SL</small></div>
        </div>
        <section className="leave-result-card">
          <h3>Applied assumptions and breakdown</h3>
          <dl className="leave-assumptions">
            <div><dt>Arrangement</dt><dd>{result.arrangement}</dd></div>
            <div><dt>Service period</dt><dd>{result.start_date} to {result.as_of_date} · {result.service_years} years, {result.service_months} months, {result.residual_service_days} residual days</dd></div>
            <div><dt>Opening balances used</dt><dd>VL {show(result.opening_vl)} · SL {show(result.opening_sl)}</dd></div>
            <div><dt>Rule applied</dt><dd>{result.applied_rule}</dd></div>
            <div><dt>LWOP assumption</dt><dd>{result.lwop_assumption}</dd></div>
            <div><dt>SL fallback</dt><dd>{show(result.sl_charged_to_sl)} charged to SL; {show(result.sl_fallback_to_vl)} charged to VL.</dd></div>
          </dl>
          <h4>Verified lookup rows applied</h4>
          <div className="leave-ledger-scroll"><table className="leave-table"><thead><tr><th>CSC table / rule</th><th>Period or input</th><th>Exact row</th><th>Credit</th></tr></thead><tbody>
            {result.applied_table_rows.map((row, index) => <tr key={`${row.table}-${index}`}><td>{row.table}</td><td>{row.period}</td><td>{row.row}</td><td>{row.credit}</td></tr>)}
            {!result.applied_table_rows.length && <tr><td colSpan={4} className="leave-empty">No statutory lookup row was needed for this arrangement and input.</td></tr>}
          </tbody></table></div>
          <div className="leave-ledger-scroll"><table className="leave-table"><thead><tr><th>Ledger event</th><th>VL change</th><th>SL change</th><th>Notes</th></tr></thead><tbody>
            {result.ledger_breakdown.map((row, index) => <tr key={`${row.event}-${index}`}><td>{row.event}</td><td>{show(row.vl_delta ?? 0)}</td><td>{show(row.sl_delta ?? 0)}</td><td>{row.credit_adjustment !== undefined ? `Credit adjustment ${show(row.credit_adjustment)}` : ''}</td></tr>)}
          </tbody></table></div>
        </section>
        {result.forecast && <section className="leave-result-card">
          <h3>Projected balances · {result.forecast.target_date}</h3>
          {result.forecast.warning && <div className="alert alert-warning">A projected balance is negative. Review planned usage and verified opening credits.</div>}
          <div className="leave-kpis"><div><span>Projected VL</span><strong>{show(result.forecast.projected_vl)}</strong><small>{result.forecast.vl_breakdown}</small></div><div><span>Projected SL</span><strong>{show(result.forecast.projected_sl)}</strong><small>{result.forecast.sl_breakdown}</small></div></div>
        </section>}
      </div>}
    </section>
  );
}
