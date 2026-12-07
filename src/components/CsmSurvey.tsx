import { useState, type FormEvent } from 'react';
import { isSupabaseConfigured, supabase } from '../lib/supabase';

type ClientType = 'Citizen' | 'Business' | 'Government' | '';
type SexType = 'Male' | 'Female' | '';
export type SqdRating =
  | 'Strongly Disagree'
  | 'Disagree'
  | 'Neither Agree nor Disagree'
  | 'Agree'
  | 'Strongly Agree'
  | 'N/A'
  | '';

export interface CsmFormState {
  controlNo: string;
  clientType: ClientType;
  date: string;
  sex: SexType;
  age: string;
  regionOfResidence: string;
  serviceAvailed: string;
  cc1: string;
  cc2: string;
  cc3: string;
  sqd: Record<string, SqdRating>;
  suggestions: string;
  email: string;
  contactNo: string;
}

const SQD_QUESTIONS: { id: string; text: string }[] = [
  { id: 'SQD0', text: 'I am satisfied with the service that I availed.' },
  { id: 'SQD1', text: 'I spent a reasonable amount of time for my transaction.' },
  {
    id: 'SQD2',
    text: "The office followed the transaction's requirements and steps based on the information provided.",
  },
  {
    id: 'SQD3',
    text: 'The steps (including payment) I needed to do for my transaction were easy and simple.',
  },
  {
    id: 'SQD4',
    text: 'I easily found information about my transaction from the office or its website.',
  },
  { id: 'SQD5', text: 'I paid a reasonable amount of fees for my transaction.' },
  {
    id: 'SQD6',
    text: 'I feel the office was fair to everyone, or "walang palakasan", during my transaction.',
  },
  {
    id: 'SQD7',
    text: 'I was treated courteously by the staff, and (if asked for help) the staff was helpful.',
  },
  {
    id: 'SQD8',
    text: 'I got what I needed from the government office, or (if denied) denial of request was sufficiently explained to me.',
  },
];

const SQD_COLUMNS: { value: SqdRating; label: string; face?: 'sd' | 'd' | 'n' | 'a' | 'sa' }[] = [
  { value: 'Strongly Disagree', label: 'Strongly Disagree', face: 'sd' },
  { value: 'Disagree', label: 'Disagree', face: 'd' },
  { value: 'Neither Agree nor Disagree', label: 'Neither Agree nor Disagree', face: 'n' },
  { value: 'Agree', label: 'Agree', face: 'a' },
  { value: 'Strongly Agree', label: 'Strongly Agree', face: 'sa' },
  { value: 'N/A', label: 'N/A' },
];

function FaceIcon({ type }: { type: 'sd' | 'd' | 'n' | 'a' | 'sa' }) {
  return (
    <svg className="csm-face-icon" viewBox="0 0 36 36" aria-hidden="true">
      <circle cx="18" cy="18" r="15" fill="none" stroke="currentColor" strokeWidth="2.4" />
      <circle cx="12.5" cy="14" r="1.8" fill="currentColor" />
      <circle cx="23.5" cy="14" r="1.8" fill="currentColor" />
      {type === 'sd' && (
        <>
          <path d="M10 10.5 L15 12.5" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
          <path d="M26 10.5 L21 12.5" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" />
          <path
            d="M11.5 25 C14 21, 22 21, 24.5 25"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.2"
            strokeLinecap="round"
          />
        </>
      )}
      {type === 'd' && (
        <path
          d="M12 24.5 C14.5 22, 21.5 22, 24 24.5"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.2"
          strokeLinecap="round"
        />
      )}
      {type === 'n' && (
        <line
          x1="12"
          y1="23.5"
          x2="24"
          y2="23.5"
          stroke="currentColor"
          strokeWidth="2.2"
          strokeLinecap="round"
        />
      )}
      {type === 'a' && (
        <path
          d="M12 21.5 C14.5 24.5, 21.5 24.5, 24 21.5"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.2"
          strokeLinecap="round"
        />
      )}
      {type === 'sa' && (
        <path
          d="M11 20.5 C13.5 26, 22.5 26, 25 20.5 Z"
          fill="currentColor"
          stroke="currentColor"
          strokeWidth="1.6"
          strokeLinejoin="round"
        />
      )}
    </svg>
  );
}

function createInitialState(): CsmFormState {
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Manila' }).format(new Date());
  return {
    controlNo: '',
    clientType: '',
    date: today,
    sex: '',
    age: '',
    regionOfResidence: '',
    serviceAvailed: '',
    cc1: '',
    cc2: '',
    cc3: '',
    sqd: {
      SQD0: '',
      SQD1: '',
      SQD2: '',
      SQD3: '',
      SQD4: '',
      SQD5: '',
      SQD6: '',
      SQD7: '',
      SQD8: '',
    },
    suggestions: '',
    email: '',
    contactNo: '',
  };
}

export function CsmSurvey({
  initialData,
  readOnly = false,
}: {
  initialData?: Partial<CsmFormState>;
  readOnly?: boolean;
} = {}) {
  const [form, setForm] = useState<CsmFormState>(() => ({
    ...createInitialState(),
    ...initialData,
    sqd: {
      ...createInitialState().sqd,
      ...(initialData?.sqd || {}),
    },
  }));
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleCc1Change = (value: string) => {
    if (readOnly) return;
    setForm((prev) => ({
      ...prev,
      cc1: prev.cc1 === value ? '' : value,
      ...(value === '4' && prev.cc1 !== '4' ? { cc2: '5', cc3: '4' } : {}),
    }));
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (readOnly) return;
    setError(null);

    if (!form.clientType) {
      setError('Client type is required: please check Citizen, Business, or Government.');
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    if (form.age.trim()) {
      const trimmedAge = form.age.trim();
      const parsedAge = Number(trimmedAge);
      if (!/^\d+$/.test(trimmedAge) || !Number.isInteger(parsedAge) || parsedAge < 1 || parsedAge > 120) {
        setError('Age is invalid: please enter a whole number between 1 and 120.');
        window.scrollTo({ top: 0, behavior: 'smooth' });
        return;
      }
    }
    if (!form.serviceAvailed.trim()) {
      setError('Service Availed is required: please enter the service you availed.');
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    if (!form.cc1) {
      setError("CC1 is required: please select your awareness of the Citizen's Charter (1–4).");
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    if (['1', '2', '3'].includes(form.cc1) && !form.cc2) {
      setError('CC2 is required: please indicate the visibility of the Citizen’s Charter (1–5).');
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    if (['1', '2', '3'].includes(form.cc1) && !form.cc3) {
      setError('CC3 is required: please indicate how much the Citizen’s Charter helped (1–4).');
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    const missingSqd = SQD_QUESTIONS.find((q) => !form.sqd[q.id]);
    if (missingSqd) {
      setError(`${missingSqd.id} is required: please select a rating for "${missingSqd.text}".`);
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }

    if (!isSupabaseConfigured || !supabase) {
      setError('Survey could not be submitted because Supabase is not configured.');
      window.scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }

    setSubmitting(true);
    try {
      const parsedAge = form.age.trim() ? Number.parseInt(form.age.trim(), 10) : null;
      const { error: insertError } = await supabase.from('csm_responses').insert({
        control_no: form.controlNo.trim() || null,
        client_type: form.clientType,
        survey_date: form.date || null,
        sex: form.sex || null,
        age: Number.isFinite(parsedAge) ? parsedAge : null,
        region_of_residence: form.regionOfResidence.trim() || null,
        service_availed: form.serviceAvailed.trim() || null,
        cc1: form.cc1,
        cc2: form.cc2 || null,
        cc3: form.cc3 || null,
        sqd0: form.sqd.SQD0,
        sqd1: form.sqd.SQD1,
        sqd2: form.sqd.SQD2,
        sqd3: form.sqd.SQD3,
        sqd4: form.sqd.SQD4,
        sqd5: form.sqd.SQD5,
        sqd6: form.sqd.SQD6,
        sqd7: form.sqd.SQD7,
        sqd8: form.sqd.SQD8,
        suggestions: form.suggestions.trim() || null,
        email: form.email.trim() || null,
        contact_no: form.contactNo.trim() || null,
      });
      if (insertError) {
        throw insertError;
      }

      setSubmitted(true);
    } catch (err) {
      const msg =
        err && typeof err === 'object' && 'message' in err && typeof err.message === 'string'
          ? err.message
          : 'Failed to submit survey. Please try again.';
      setError(msg);
    } finally {
      setSubmitting(false);
    }
  };

  const handleReset = () => {
    setForm(createInitialState());
    setSubmitted(false);
    setError(null);
  };

  return (
    <div className="csm-wrapper">
      {submitted && (
        <div className="alert alert-success no-print csm-banner">
          <div>
            <strong>Thank you!</strong> Your Client Satisfaction Measurement (CSM) response has
            been recorded.
          </div>
          <div className="csm-banner-actions">
            <button type="button" className="btn btn-secondary" onClick={() => window.print()}>
              Print Copy
            </button>
            <button type="button" className="btn btn-primary" onClick={handleReset}>
              Submit Another Response
            </button>
          </div>
        </div>
      )}

      {error && (
        <div className="alert alert-error no-print csm-banner" role="alert">
          {error}
        </div>
      )}

      <form className="csm-paper" onSubmit={handleSubmit} noValidate>
        {/* Top Row: Control No & ARTA Box */}
        <div className="csm-top-row">
          <label className="csm-control-no">
            <span>Control No:</span>
            <input
              type="text"
              className="csm-line-input csm-line-short"
              value={form.controlNo}
              readOnly={readOnly}
              onChange={(e) => !readOnly && setForm({ ...form, controlNo: e.target.value })}
              aria-label="Control No"
            />
          </label>

          <div className="csm-arta-box">
            <div>ANTI-RED TAPE AUTHORITY</div>
            <div>CLIENT SATISFACTION</div>
            <div>MEASUREMENT FORM</div>
            <div>PSA Approval No.: ARTA-2242-3</div>
            <div>Expires on 31 July 2023</div>
          </div>
        </div>

        {/* Header with Seal */}
        <div className="csm-header">
          <img
            src="/assets/seal-anda.png"
            alt="Municipality of Anda Seal"
            className="csm-seal"
          />
          <div className="csm-header-text">
            <div className="csm-republic">Republic of the Philippines</div>
            <div className="csm-republic">Province of Pangasinan</div>
            <div className="csm-municipality">MUNICIPALITY OF ANDA</div>
            <div className="csm-tagline">HELP US SERVE YOU BETTER!</div>
          </div>
        </div>

        <p className="csm-intro">
          This Client Satisfaction Measurement (CSM) tracks the customer experience of government
          offices. Your feedback on your <u>recently concluded</u> transaction will help this
          office provide a better service. Personal information shared will be kept confidential
          and you always have the option to not answer this form.
        </p>

        {/* Client Info */}
        <div className="csm-info-block">
          <div className="csm-info-row">
            <span className="csm-label">Client type:</span>
            {(['Citizen', 'Business', 'Government'] as const).map((type) => (
              <label key={type} className="csm-check-option">
                <input
                  type="checkbox"
                  checked={form.clientType === type}
                  disabled={readOnly}
                  onChange={() =>
                    !readOnly &&
                    setForm({ ...form, clientType: form.clientType === type ? '' : type })
                  }
                />
                <span className="csm-checkbox-box" aria-hidden="true">
                  {form.clientType === type ? '✓' : ''}
                </span>
                <span>
                  {type === 'Government' ? 'Government (Employee or another agency)' : type}
                </span>
              </label>
            ))}
          </div>

          <div className="csm-info-row csm-info-row-split">
            <label className="csm-inline-field">
              <span>Date:</span>
              <input
                type="date"
                className="csm-line-input"
                value={form.date}
                readOnly={readOnly}
                onChange={(e) => !readOnly && setForm({ ...form, date: e.target.value })}
              />
            </label>

            <div className="csm-inline-field">
              <span>Sex:</span>
              {(['Male', 'Female'] as const).map((sex) => (
                <label key={sex} className="csm-check-option">
                  <input
                    type="checkbox"
                    checked={form.sex === sex}
                    disabled={readOnly}
                    onChange={() =>
                      !readOnly && setForm({ ...form, sex: form.sex === sex ? '' : sex })
                    }
                  />
                  <span className="csm-checkbox-box" aria-hidden="true">
                    {form.sex === sex ? '✓' : ''}
                  </span>
                  <span>{sex}</span>
                </label>
              ))}
            </div>

            <label className="csm-inline-field">
              <span>Age:</span>
              <input
                type="number"
                min={1}
                max={120}
                step={1}
                className="csm-line-input csm-line-xs"
                value={form.age}
                readOnly={readOnly}
                onChange={(e) => !readOnly && setForm({ ...form, age: e.target.value })}
              />
            </label>
          </div>

          <div className="csm-info-row csm-info-row-split">
            <label className="csm-inline-field csm-grow">
              <span>Region of residence:</span>
              <input
                type="text"
                className="csm-line-input csm-line-flex"
                value={form.regionOfResidence}
                readOnly={readOnly}
                onChange={(e) =>
                  !readOnly && setForm({ ...form, regionOfResidence: e.target.value })
                }
              />
            </label>

            <label className="csm-inline-field csm-grow-lg">
              <span>Service Availed:</span>
              <input
                type="text"
                className="csm-line-input csm-line-flex"
                value={form.serviceAvailed}
                readOnly={readOnly}
                onChange={(e) => !readOnly && setForm({ ...form, serviceAvailed: e.target.value })}
              />
            </label>
          </div>
        </div>

        <hr className="csm-divider" />

        {/* Citizen's Charter Section */}
        <p className="csm-instructions">
          INSTRUCTIONS: <strong>Check mark ( ✓ )</strong> your answer to the Citizen&apos;s
          Charter (CC) questions. The Citizen&apos;s Charter is an official document that reflects
          the services of a government agency/office including its requirements, fees, and
          processing times among others.
        </p>

        {/* CC1 */}
        <div className="csm-cc-block">
          <div className="csm-cc-question">
            <span className="csm-cc-code">CC1</span>
            <span>Which of the following best describes your awareness of a CC?</span>
          </div>
          <div className="csm-cc-options csm-cc-col-1">
            {[
              { value: '1', label: "1. I know what a CC is and I saw this office's CC." },
              { value: '2', label: "2. I know what a CC is but I did NOT see this office's CC." },
              { value: '3', label: "3. I learned of the CC only when I saw this office's CC." },
              {
                value: '4',
                label:
                  "4. I do not know what a CC is and I did not see one in this office. (Answer 'N/A' on CC2 and CC3)",
              },
            ].map((opt) => (
              <label key={opt.value} className="csm-check-option">
                <input
                  type="checkbox"
                  checked={form.cc1 === opt.value}
                  disabled={readOnly}
                  onChange={() => handleCc1Change(opt.value)}
                />
                <span className="csm-checkbox-box" aria-hidden="true">
                  {form.cc1 === opt.value ? '✓' : ''}
                </span>
                <span>{opt.label}</span>
              </label>
            ))}
          </div>
        </div>

        {/* CC2 */}
        <div className="csm-cc-block">
          <div className="csm-cc-question">
            <span className="csm-cc-code">CC2</span>
            <span>
              If aware of CC (answered 1-3 in CC1), would you say that the CC of this office was
              ...?
            </span>
          </div>
          <div className="csm-cc-options csm-cc-col-2">
            {[
              { value: '1', label: '1. Easy to see' },
              { value: '4', label: '4. Not visible at all' },
              { value: '2', label: '2. Somewhat easy to see' },
              { value: '5', label: '5. N/A' },
              { value: '3', label: '3. Difficult to see' },
            ].map((opt) => (
              <label key={opt.value} className="csm-check-option">
                <input
                  type="checkbox"
                  checked={form.cc2 === opt.value}
                  disabled={readOnly}
                  onChange={() =>
                    !readOnly && setForm({ ...form, cc2: form.cc2 === opt.value ? '' : opt.value })
                  }
                />
                <span className="csm-checkbox-box" aria-hidden="true">
                  {form.cc2 === opt.value ? '✓' : ''}
                </span>
                <span>{opt.label}</span>
              </label>
            ))}
          </div>
        </div>

        {/* CC3 */}
        <div className="csm-cc-block">
          <div className="csm-cc-question">
            <span className="csm-cc-code">CC3</span>
            <span>
              If aware of CC (answered codes 1-3 in CC1), how much did the CC help you in your
              transaction?
            </span>
          </div>
          <div className="csm-cc-options csm-cc-col-2">
            {[
              { value: '1', label: '1. Helped very much' },
              { value: '3', label: '3. Did not help' },
              { value: '2', label: '2. Somewhat helped' },
              { value: '4', label: '4. N/A' },
            ].map((opt) => (
              <label key={opt.value} className="csm-check-option">
                <input
                  type="checkbox"
                  checked={form.cc3 === opt.value}
                  disabled={readOnly}
                  onChange={() =>
                    !readOnly && setForm({ ...form, cc3: form.cc3 === opt.value ? '' : opt.value })
                  }
                />
                <span className="csm-checkbox-box" aria-hidden="true">
                  {form.cc3 === opt.value ? '✓' : ''}
                </span>
                <span>{opt.label}</span>
              </label>
            ))}
          </div>
        </div>

        {/* SQD Table */}
        <div className="csm-sqd-instructions">
          <div>INSTRUCTIONS:</div>
          <div>
            For SQD 0-8, please put a <strong>check mark ( ✓ )</strong> on the column that best
            corresponds to your answer.
          </div>
        </div>

        <div className="csm-table-scroll">
          <table className="csm-sqd-table">
            <thead>
              <tr>
                <th className="csm-sqd-q-col" />
                {SQD_COLUMNS.map((col) => (
                  <th key={col.value} className="csm-sqd-rate-col">
                    {col.face ? (
                      <div className="csm-sqd-head-inner">
                        <FaceIcon type={col.face} />
                        <span>{col.label}</span>
                      </div>
                    ) : (
                      <div className="csm-sqd-head-inner">
                        <span className="csm-na-title">N/A</span>
                        <span className="csm-na-sub">Not Applicable</span>
                      </div>
                    )}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {SQD_QUESTIONS.map((q) => (
                <tr key={q.id}>
                  <td className="csm-sqd-question-cell">
                    <strong>{q.id}.</strong> {q.text}
                  </td>
                  {SQD_COLUMNS.map((col) => {
                    const selected = form.sqd[q.id] === col.value;
                    return (
                      <td key={col.value} className="csm-sqd-cell">
                        <button
                          type="button"
                          className={`csm-sqd-btn ${selected ? 'selected' : ''}`}
                          disabled={readOnly}
                          onClick={() =>
                            !readOnly &&
                            setForm((prev) => ({
                              ...prev,
                              sqd: { ...prev.sqd, [q.id]: selected ? '' : col.value },
                            }))
                          }
                          aria-label={`${q.id} - ${col.label}`}
                          aria-pressed={selected}
                        >
                          {selected ? '✓' : ''}
                        </button>
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {/* Open-ended & Optional Contact */}
        <div className="csm-open-section">
          <label className="csm-open-label">
            <span>Suggestions on how we can further improve our services (optional):</span>
            <textarea
              rows={2}
              className="csm-open-textarea"
              value={form.suggestions}
              readOnly={readOnly}
              onChange={(e) => !readOnly && setForm({ ...form, suggestions: e.target.value })}
            />
          </label>

          <label className="csm-contact-row">
            <span>Email address (optional):</span>
            <input
              type="email"
              className="csm-line-input csm-line-wide"
              value={form.email}
              readOnly={readOnly}
              onChange={(e) => !readOnly && setForm({ ...form, email: e.target.value })}
            />
          </label>

          <label className="csm-contact-row">
            <span>Contact No: (optional):</span>
            <input
              type="text"
              className="csm-line-input csm-line-wide"
              value={form.contactNo}
              readOnly={readOnly}
              onChange={(e) => !readOnly && setForm({ ...form, contactNo: e.target.value })}
            />
          </label>
        </div>

        <div className="csm-thank-you">THANK YOU!</div>

        {!readOnly && (
          <div className="csm-submit-row no-print">
            <button type="submit" className="btn btn-primary" disabled={submitting}>
              {submitting ? 'Submitting...' : 'Submit Survey'}
            </button>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={handleReset}
              disabled={submitting}
            >
              Clear Form
            </button>
          </div>
        )}
      </form>
    </div>
  );
}
