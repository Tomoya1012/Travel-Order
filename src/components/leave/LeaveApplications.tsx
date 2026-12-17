import { useRef, useState, type FormEvent, type PointerEvent } from 'react';
import { leaveService } from '../../services/leaveService';
import { decimal3 } from '../../utils/decimal';
import type { Department, Employee, LeaveApplication, LeaveRole, LeaveType, LeaveWorkflowAction, LeaveWorkflowChallenge, LeaveSigningAuthority } from '../../types/leave';

interface PendingWorkflowAction {
  application: LeaveApplication;
  action: LeaveWorkflowAction;
  challenge: LeaveWorkflowChallenge | null;
  signatory: LeaveSigningAuthority | null;
}

const HR_ROLES: LeaveRole[] = ['HR_STAFF', 'HR_ADMIN', 'SYSTEM_ADMIN'];

export function LeaveApplications({ userRole, userEmployeeId, employees, departments, leaveTypes, applications, reload }: {
  userRole: LeaveRole; userEmployeeId: string | null; employees: Employee[]; departments: Department[]; leaveTypes: LeaveType[];
  applications: LeaveApplication[]; reload: () => Promise<void>;
}) {
  const [error, setError] = useState('');
  const [busyId, setBusyId] = useState('');
  const [printApplication, setPrintApplication] = useState<LeaveApplication | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [selectedType, setSelectedType] = useState('VL');
  const [pendingAction, setPendingAction] = useState<PendingWorkflowAction | null>(null);
  const [actionRemarks, setActionRemarks] = useState('');
  const [passwordConfirmation, setPasswordConfirmation] = useState('');
  const [hasSignature, setHasSignature] = useState(false);
  const [actionBusy, setActionBusy] = useState(false);
  const signatureCanvas = useRef<HTMLCanvasElement>(null);
  const signatureDrawing = useRef(false);
  const canFileForOther = HR_ROLES.includes(userRole);
  const chosenType = leaveTypes.find((type) => type.code === selectedType);

  function openAction(application: LeaveApplication, action: LeaveWorkflowAction) {
    setError(''); setActionRemarks(''); setPasswordConfirmation(''); setHasSignature(false);
    setPendingAction({ application, action, challenge: null, signatory: null });
  }

  async function prepareAction() {
    if (!pendingAction) return;
    setActionBusy(true); setError('');
    try {
      const signatory = pendingAction.action === 'approve' || pendingAction.action === 'disapprove'
        ? await leaveService.signingAuthority(pendingAction.application.id)
        : null;
      const challenge = await leaveService.prepareApplicationAction(
        pendingAction.application.id, pendingAction.action, pendingAction.application.version, actionRemarks.trim() || undefined,
      );
      setPendingAction({ ...pendingAction, challenge, signatory });
      setPasswordConfirmation(''); setHasSignature(false);
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to prepare this signing action.'); }
    finally { setActionBusy(false); }
  }

  async function commitAction() {
    if (!pendingAction?.challenge || !signatureCanvas.current || !hasSignature) {
      setError('Draw your signature before confirming this action.'); return;
    }
    if (!passwordConfirmation) { setError('Enter your current password to confirm this action.'); return; }
    setActionBusy(true); setBusyId(pendingAction.application.id); setError('');
    try {
      const signature = signatureCanvas.current.toDataURL('image/png').split(',')[1];
      await leaveService.commitApplicationAction(pendingAction.application.id, pendingAction.action, {
        challenge: pendingAction.challenge.challenge,
        password_confirmation: passwordConfirmation,
        signature_png_base64: signature,
      });
      setPendingAction(null); setPasswordConfirmation(''); setHasSignature(false); await reload();
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to complete the signed action.'); }
    finally { setActionBusy(false); setBusyId(''); }
  }

  function signaturePoint(canvas: HTMLCanvasElement, event: PointerEvent<HTMLCanvasElement>) {
    const rect = canvas.getBoundingClientRect();
    return { x: (event.clientX - rect.left) * canvas.width / rect.width, y: (event.clientY - rect.top) * canvas.height / rect.height };
  }

  function startSignature(event: PointerEvent<HTMLCanvasElement>) {
    const canvas = event.currentTarget;
    const context = canvas.getContext('2d');
    if (!context) return;
    event.preventDefault(); canvas.setPointerCapture(event.pointerId);
    const point = signaturePoint(canvas, event);
    context.beginPath(); context.moveTo(point.x, point.y); signatureDrawing.current = true;
  }

  function drawSignature(event: PointerEvent<HTMLCanvasElement>) {
    if (!signatureDrawing.current) return;
    const context = event.currentTarget.getContext('2d');
    if (!context) return;
    const point = signaturePoint(event.currentTarget, event);
    context.lineWidth = 4; context.lineCap = 'round'; context.lineJoin = 'round'; context.strokeStyle = '#111827';
    context.lineTo(point.x, point.y); context.stroke(); setHasSignature(true);
  }

  function endSignature(event: PointerEvent<HTMLCanvasElement>) {
    signatureDrawing.current = false;
    if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
  }

  function clearSignature() {
    const canvas = signatureCanvas.current;
    const context = canvas?.getContext('2d');
    if (canvas && context) context.clearRect(0, 0, canvas.width, canvas.height);
    setHasSignature(false);
  }

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(''); setBusyId('new');
    const form = event.currentTarget;
    const data = new FormData(form);
    try {
      await leaveService.createApplication({
        employee_id: canFileForOther ? String(data.get('employee_id') || '') || null : undefined,
        leave_type_code: selectedType, start_date: String(data.get('start_date')), end_date: String(data.get('end_date')),
        working_days: String(data.get('working_days')), purpose: String(data.get('purpose') || ''),
        confidential_remarks: String(data.get('confidential_remarks') || '') || null,
        attachment_ref: String(data.get('attachment_ref') || '') || null,
        emergency_filing: data.get('emergency_filing') === 'on',
      });
      form.reset(); setShowForm(false); await reload();
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to create application.'); }
    finally { setBusyId(''); }
  }

  async function print(app: LeaveApplication) {
    setBusyId(app.id); setError('');
    try {
      const verified = await leaveService.printableApplication(app.id);
      if (verified.status !== 'APPROVED') throw new Error('Only an approved leave application can be printed as valid.');
      setPrintApplication(verified);
      window.setTimeout(() => { document.body.classList.add('leave-print-mode'); window.print(); }, 50);
    } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to prepare the print form.'); }
    finally { setBusyId(''); }
  }

  const printValue = (key: string) => printApplication?.certified_balance_snapshot?.[key] || '—';

  return <section className="leave-panel">
    <div className="leave-panel-heading"><div><h2>Leave applications</h2><p>Draft, submit, certify, recommend, approve, disapprove, and cancel applications by role.</p></div><button className="btn btn-primary" type="button" onClick={() => setShowForm((value) => !value)}>{showForm ? 'Close form' : 'New application'}</button></div>
    {showForm && <form className="leave-form leave-application-form" onSubmit={create}>
      {canFileForOther && <label>Employee<select name="employee_id" defaultValue="" required><option value="">Select an employee</option>{employees.map((employee) => <option key={employee.id} value={employee.id}>{employee.employee_no} · {employee.full_name}</option>)}</select></label>}
      <label>Leave type<select value={selectedType} onChange={(event) => setSelectedType(event.target.value)}>{leaveTypes.map((type) => <option key={type.code} value={type.code}>{type.code} · {type.name}</option>)}</select></label>
      <label>Start date<input type="date" name="start_date" required /></label><label>End date<input type="date" name="end_date" required /></label>
      <label>Working days<input type="number" name="working_days" min="0.001" step="0.001" required /></label>
      <label>Purpose / brief details<textarea name="purpose" rows={2} maxLength={4000} /></label>
      {chosenType?.confidential_remarks && <label className="leave-form-wide">Confidential remarks (visible only to the applicant)<textarea name="confidential_remarks" rows={3} maxLength={4000} /><small>Keep sensitive medical or wellness details here. These remarks are excluded from HR and department views.</small></label>}
      {chosenType?.attachment_required && <label>Attachment reference<input name="attachment_ref" maxLength={500} required placeholder="Local file reference or document ID" /></label>}
      {selectedType === 'WL' && <label className="leave-check"><input type="checkbox" name="emergency_filing" /> Emergency filing exception</label>}
      <div className="leave-form-wide leave-type-note">{chosenType?.description}</div>
      <button className="btn btn-primary leave-form-wide" disabled={busyId === 'new'}>{busyId === 'new' ? 'Saving…' : 'Save draft'}</button>
    </form>}
    {error && <div className="alert alert-error" role="alert">{error}</div>}
    <div className="leave-application-list">
      {applications.map((app) => <article key={app.id} className="leave-application-card">
        <div className="leave-application-main">
          <div className="leave-app-title-row"><h3>{app.leave_type_code} · {app.employee_name}</h3><span className={`leave-status leave-status-${app.status.toLowerCase()}`}>{app.status.replace(/_/g, ' ')}</span></div>
          <div className="leave-app-meta"><span>{app.start_date} to {app.end_date}</span><span>{decimal3(app.working_days)} working days</span>{app.document_number && <strong>Leave No. {app.document_number}</strong>}</div>
          <p className="leave-app-purpose">{app.purpose || 'No purpose details provided.'}</p>
          {app.cancellation_remarks && <p className="leave-cancel-note">Cancellation: {app.cancellation_remarks}</p>}
          {app.status === 'APPROVED' && <p className="leave-app-signatory">Signed by {app.signatory_name_snapshot || '—'} · {app.signatory_title_snapshot || '—'}</p>}
        </div>
        <div className="leave-app-actions">
          {app.status === 'DRAFT' && userRole === 'EMPLOYEE' && app.employee_id === userEmployeeId && <button className="btn btn-secondary btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'submit')}>Submit</button>}
          {app.status === 'SUBMITTED' && userRole === 'DEPT_HEAD' && <div className="leave-approval-controls"><button className="btn btn-primary btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'recommend')}>Recommend</button><button className="btn btn-outline btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'disapprove')}>Recommend disapproval</button></div>}
          {app.status === 'RECOMMENDED' && userRole === 'APPROVER' && <div className="leave-approval-controls"><button className="btn btn-primary btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'approve')}>Approve</button><button className="btn btn-outline btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'disapprove')}>Disapprove</button></div>}
          {app.status === 'HR_CERTIFIED' && userRole === 'HR_ADMIN' && <button className="btn btn-secondary btn-sm" disabled={busyId === app.id} onClick={() => openAction(app, 'certify')}>HR certify</button>}
          {app.status === 'APPROVED' && <button className="btn btn-primary btn-sm" disabled={busyId === app.id} onClick={() => void print(app)}>View / Print CS Form No. 6</button>}
          {app.status === 'APPROVED' && userRole === 'HR_ADMIN' && <button className="btn btn-outline btn-sm" onClick={() => { const remarks = window.prompt('Enter required cancellation remarks:'); if (remarks?.trim()) void (async () => { setBusyId(app.id); setError(''); try { await leaveService.cancelApplication(app.id, remarks); await reload(); } catch (reason) { setError(reason instanceof Error ? reason.message : 'Unable to cancel leave.'); } finally { setBusyId(''); } })(); }}>Cancel approved leave</button>}
        </div>
      </article>)}
      {!applications.length && <div className="leave-empty-card">No leave applications are available for this account.</div>}
    </div>
    {printApplication && <div className="leave-print-paper leave-cs-form">
      <header className="leave-form-heading"><img src="/assets/seal-anda.png" alt="Municipality of Anda seal" /><div><small>Republic of the Philippines</small><strong>Municipality of Anda, Pangasinan</strong><b>CS FORM NO. 6 · REVISED 2020</b><span>APPLICATION FOR LEAVE</span></div><div className="leave-form-number">Leave No.<br /><strong>{printApplication.document_number}</strong></div></header>
      <div className="leave-form-grid-print"><p><b>1. OFFICE / DEPARTMENT</b><span>{departments.find((department) => department.id === employees.find((e) => e.id === printApplication.employee_id)?.department_id)?.name || 'Municipal Government of Anda'}</span></p><p><b>2. NAME</b><span>{printApplication.employee_name}</span></p><p><b>3. DATE OF FILING</b><span>{new Date(printApplication.created_at).toLocaleDateString()}</span></p><p><b>4. POSITION</b><span>{employees.find((e) => e.id === printApplication.employee_id)?.position_title || '—'}</span></p><p><b>5. SALARY</b><span>On file</span></p></div>
      <div className="leave-form-grid-print"><p><b>6.A TYPE OF LEAVE</b><span>{printApplication.leave_type_code} · {printApplication.leave_type_name}</span></p><p><b>6.B DETAILS / PURPOSE</b><span>{printApplication.purpose || '—'}</span></p><p><b>7. INCLUSIVE DATES</b><span>{printApplication.start_date} to {printApplication.end_date}</span></p><p><b>8. NUMBER OF WORKING DAYS</b><span>{decimal3(printApplication.working_days)}</span></p></div>
      <section className="leave-form-certification"><h3>HR CERTIFICATION OF LEAVE CREDITS</h3><p>As of certification: {printApplication.certified_balance_snapshot?.certified_at || '—'}</p><div><span>VL Balance: {printValue('vl')}</span><span>SL Balance: {printValue('sl')}</span><span>Other Leave: {printValue('other')}</span></div></section>
      <section className="leave-form-approval"><div><b>RECOMMENDING APPROVAL</b><span>Department Head</span></div><div><b>APPROVED BY</b><strong>{printApplication.signatory_name_snapshot || '—'}</strong><span>{printApplication.signatory_title_snapshot || '—'}</span></div></section>
      <footer>Printed copy reflects the approved application and frozen HR certification snapshot.</footer>
    </div>}
    {pendingAction && <div className="leave-action-overlay" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget && !actionBusy) setPendingAction(null); }}>
      <section className="leave-action-modal" role="dialog" aria-modal="true" aria-labelledby="leave-action-title">
        <div className="leave-panel-heading"><div><h2 id="leave-action-title">Confirm {pendingAction.action.replace(/_/g, ' ')}</h2><p>{pendingAction.application.leave_type_code} · {pendingAction.application.employee_name} · {pendingAction.application.start_date} to {pendingAction.application.end_date}</p></div><button className="btn btn-outline btn-sm" type="button" disabled={actionBusy} onClick={() => setPendingAction(null)}>Close</button></div>
        {error && <div className="alert alert-error" role="alert">{error}</div>}
        {pendingAction.action !== 'submit' && <label className="leave-form-wide">Remarks {pendingAction.action === 'disapprove' ? '(required)' : '(optional)'}<textarea rows={3} maxLength={1000} value={actionRemarks} disabled={actionBusy || Boolean(pendingAction.challenge)} onChange={(event) => setActionRemarks(event.target.value)} /></label>}
        {pendingAction.signatory && <p className="leave-type-note">Assigned signing authority: {pendingAction.signatory.signatory_name} ({pendingAction.signatory.signatory_type.replace('_', ' ')})</p>}
        {!pendingAction.challenge ? <button className="btn btn-primary" type="button" disabled={actionBusy || pendingAction.action === 'disapprove' && !actionRemarks.trim()} onClick={() => void prepareAction()}>{actionBusy ? 'Preparing…' : 'Review and continue'}</button> : <>
          <div className="leave-action-review"><strong>Server prepared review</strong><pre>{JSON.stringify(pendingAction.challenge.preview ?? pendingAction.challenge.intent ?? pendingAction.challenge.facts, null, 2)}</pre></div>
          <label>Current password<input type="password" autoComplete="current-password" value={passwordConfirmation} onChange={(event) => setPasswordConfirmation(event.target.value)} /></label>
          <label>Draw your signature below</label><canvas ref={signatureCanvas} width={600} height={200} className="leave-signature-canvas" onPointerDown={startSignature} onPointerMove={drawSignature} onPointerUp={endSignature} onPointerCancel={endSignature} aria-label="Signature pad" />
          <div className="leave-actions"><button className="btn btn-outline btn-sm" type="button" disabled={actionBusy} onClick={clearSignature}>Clear signature</button><button className="btn btn-primary" type="button" disabled={actionBusy || !passwordConfirmation || !hasSignature} onClick={() => void commitAction()}>{actionBusy ? 'Signing…' : 'Confirm and sign'}</button></div>
        </>}
      </section>
    </div>}
  </section>;
}
