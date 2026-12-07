import { useCallback, useEffect, useState } from 'react';
import { ArrowLeft, Download, Printer, RefreshCw } from 'lucide-react';
import { supabase } from '../lib/supabase';
import { CsmSurvey, type SqdRating } from './CsmSurvey';

interface CsmResponseRow {
  id: string;
  control_no: string | null;
  client_type: string;
  survey_date: string | null;
  sex: string | null;
  age: number | null;
  region_of_residence: string | null;
  service_availed: string | null;
  cc1: string;
  cc2: string | null;
  cc3: string | null;
  sqd0: string;
  sqd1: string;
  sqd2: string;
  sqd3: string;
  sqd4: string;
  sqd5: string;
  sqd6: string;
  sqd7: string;
  sqd8: string;
  suggestions: string | null;
  email: string | null;
  contact_no: string | null;
  created_at: string;
}

function escapeCsvCell(value: string | number | null | undefined): string {
  const raw = value == null ? '' : String(value);
  const neutralized = /^[=+\-@\t\r]/.test(raw) ? `'${raw}` : raw;
  return `"${neutralized.replace(/"/g, '""')}"`;
}

export function CsmResponsesTab() {
  const [rows, setRows] = useState<CsmResponseRow[]>([]);
  const [selectedRow, setSelectedRow] = useState<CsmResponseRow | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadResponses = useCallback(async () => {
    if (!supabase) return;
    setLoading(true);
    setError(null);
    try {
      const { data, error: fetchError } = await supabase
        .from('csm_responses')
        .select('*')
        .order('created_at', { ascending: false });

      if (fetchError) throw fetchError;
      setRows((data as CsmResponseRow[]) || []);
    } catch (err) {
      const msg =
        err && typeof err === 'object' && 'message' in err && typeof err.message === 'string'
          ? err.message
          : 'Failed to load CSM responses.';
      setError(msg);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadResponses();
  }, [loadResponses]);

  const handleExportCsv = () => {
    const headers = [
      'Submitted At',
      'Control No',
      'Client Type',
      'Date',
      'Sex',
      'Age',
      'Region',
      'Service Availed',
      'CC1',
      'CC2',
      'CC3',
      'SQD0',
      'SQD1',
      'SQD2',
      'SQD3',
      'SQD4',
      'SQD5',
      'SQD6',
      'SQD7',
      'SQD8',
      'Suggestions',
      'Email',
      'Contact No',
    ];
    const lines = [
      headers.map(escapeCsvCell).join(','),
      ...rows.map((r) =>
        [
          new Date(r.created_at).toLocaleString(),
          r.control_no,
          r.client_type,
          r.survey_date,
          r.sex,
          r.age,
          r.region_of_residence,
          r.service_availed,
          r.cc1,
          r.cc2,
          r.cc3,
          r.sqd0,
          r.sqd1,
          r.sqd2,
          r.sqd3,
          r.sqd4,
          r.sqd5,
          r.sqd6,
          r.sqd7,
          r.sqd8,
          r.suggestions,
          r.email,
          r.contact_no,
        ]
          .map(escapeCsvCell)
          .join(',')
      ),
    ];
    const blob = new Blob([lines.join('\r\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `csm-responses-${new Date().toISOString().slice(0, 10)}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  if (selectedRow) {
    return (
      <div className="csm-admin-preview">
        <div
          className="toolbar no-print"
          style={{ marginBottom: '1rem', justifyContent: 'space-between' }}
        >
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => setSelectedRow(null)}
          >
            <ArrowLeft size={15} />
            Back to List
          </button>
          <button type="button" className="btn btn-primary" onClick={() => window.print()}>
            <Printer size={15} />
            Print Form
          </button>
        </div>
        <CsmSurvey
          readOnly
          initialData={{
            controlNo: selectedRow.control_no || '',
            clientType: (selectedRow.client_type as 'Citizen' | 'Business' | 'Government') || '',
            date: selectedRow.survey_date || '',
            sex: (selectedRow.sex as 'Male' | 'Female') || '',
            age: selectedRow.age != null ? String(selectedRow.age) : '',
            regionOfResidence: selectedRow.region_of_residence || '',
            serviceAvailed: selectedRow.service_availed || '',
            cc1: selectedRow.cc1 || '',
            cc2: selectedRow.cc2 || '',
            cc3: selectedRow.cc3 || '',
            sqd: {
              SQD0: selectedRow.sqd0 as SqdRating,
              SQD1: selectedRow.sqd1 as SqdRating,
              SQD2: selectedRow.sqd2 as SqdRating,
              SQD3: selectedRow.sqd3 as SqdRating,
              SQD4: selectedRow.sqd4 as SqdRating,
              SQD5: selectedRow.sqd5 as SqdRating,
              SQD6: selectedRow.sqd6 as SqdRating,
              SQD7: selectedRow.sqd7 as SqdRating,
              SQD8: selectedRow.sqd8 as SqdRating,
            },
            suggestions: selectedRow.suggestions || '',
            email: selectedRow.email || '',
            contactNo: selectedRow.contact_no || '',
          }}
        />
      </div>
    );
  }

  return (
    <div className="csm-admin-tab">
      <div className="toolbar" style={{ marginBottom: '1rem', justifyContent: 'space-between' }}>
        <div>
          <strong>Submitted CSM Surveys:</strong> {rows.length}
        </div>
        <div style={{ display: 'flex', gap: '0.5rem' }}>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => void loadResponses()}
            disabled={loading}
          >
            <RefreshCw size={15} />
            Refresh
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={handleExportCsv}
            disabled={rows.length === 0}
          >
            <Download size={15} />
            Export CSV
          </button>
        </div>
      </div>

      {error && (
        <div className="alert alert-error" role="alert">
          {error}
        </div>
      )}

      {loading ? (
        <p>Loading CSM survey responses...</p>
      ) : rows.length === 0 ? (
        <p className="muted">No CSM survey responses submitted yet.</p>
      ) : (
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Submitted</th>
                <th>Client Type</th>
                <th>Service Availed</th>
                <th>CC1 / CC2 / CC3</th>
                <th>SQD0 (Overall)</th>
                <th>Suggestions</th>
                <th>Contact</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id}>
                  <td>{new Date(r.created_at).toLocaleString()}</td>
                  <td>
                    {r.client_type}
                    {r.sex ? ` · ${r.sex}` : ''}
                    {r.age ? ` (${r.age})` : ''}
                  </td>
                  <td>{r.service_availed || '—'}</td>
                  <td>
                    {r.cc1} / {r.cc2 || '—'} / {r.cc3 || '—'}
                  </td>
                  <td>{r.sqd0}</td>
                  <td>{r.suggestions || '—'}</td>
                  <td>{[r.email, r.contact_no].filter(Boolean).join(' / ') || '—'}</td>
                  <td>
                    <button
                      type="button"
                      className="btn btn-secondary"
                      onClick={() => setSelectedRow(r)}
                    >
                      <Printer size={14} />
                      View / Print
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
