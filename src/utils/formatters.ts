import type { AdminTravelOrder, AuditLog, SigningAuthority, TravelOrderStatus } from '../types/travelOrder';

export function formatDateLong(value: string | null | undefined): string {
  if (!value) return '';
  const d = new Date(value.length === 10 ? `${value}T00:00:00` : value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleDateString('en-US', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
  });
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleString('en-US', {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

export function formatAuthorityLabel(authority: SigningAuthority): string {
  if (authority === 'MAYOR') return 'Municipal Mayor';
  if (authority === 'ACTING_MAYOR') return 'Acting Municipal Mayor';
  return 'Municipal Vice Mayor';
}

export function formatStatusLabel(status: TravelOrderStatus): string {
  switch (status) {
    case 'PENDING_REVIEW':
      return 'Pending Review';
    case 'FOR_VERIFICATION':
      return 'For Verification';
    case 'VERIFIED':
      return 'Verified';
    case 'APPROVED':
      return 'Approved';
    case 'CORRECTION_REQUESTED':
      return 'Correction Requested';
    case 'REJECTED':
      return 'Rejected';
    case 'CANCELLED':
      return 'Cancelled';
    default:
      return status;
  }
}

export function statusBadgeClass(status: TravelOrderStatus): string {
  switch (status) {
    case 'PENDING_REVIEW':
      return 'badge badge-pending';
    case 'FOR_VERIFICATION':
      return 'badge badge-review';
    case 'VERIFIED':
      return 'badge badge-verified';
    case 'APPROVED':
      return 'badge badge-approved';
    case 'CORRECTION_REQUESTED':
      return 'badge badge-correction';
    case 'REJECTED':
      return 'badge badge-rejected';
    case 'CANCELLED':
      return 'badge badge-cancelled';
    default:
      return 'badge';
  }
}

const FORMULA_PREFIX_RE = /^[\s\u0000-\u001F]*[=+\-@]/;

function escapeCsvCell(value: unknown): string {
  const str = value == null ? '' : String(value);
  const safe =
    FORMULA_PREFIX_RE.test(str) || str.startsWith('\t') || str.startsWith('\r')
      ? `'${str}`
      : str;
  return `"${safe.replace(/"/g, '""')}"`;
}

export function downloadFile(filename: string, content: string, mimeType: string): void {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  URL.revokeObjectURL(url);
}

function formatShortDateManila(value: string | null | undefined): string {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat('en-US', {
    timeZone: 'Asia/Manila',
    month: '2-digit',
    day: '2-digit',
    year: '2-digit',
  }).format(date);
}

function formatTravelDateRange(departureDate: string, returnDate: string): string {
  const dep = departureDate.split('-');
  const ret = returnDate.split('-');
  if (dep.length !== 3 || ret.length !== 3) {
    return departureDate === returnDate ? departureDate : `${departureDate} - ${returnDate}`;
  }

  const [depY, depM, depD] = dep;
  const [retY, retM, retD] = ret;
  const depYy = depY.slice(-2);
  const retYy = retY.slice(-2);

  if (departureDate === returnDate) {
    return `${depM}/${depD}/${depYy}`;
  }
  if (depY === retY && depM === retM) {
    return `${depM}/${depD}-${retD}/${depYy}`;
  }
  return `${depM}/${depD}/${depYy}-${retM}/${retD}/${retYy}`;
}

export function exportOrdersToCsv(orders: AdminTravelOrder[]): void {
  const headers = [
    'TO#',
    'Date Applied',
    'Date of travel',
    'Name',
    'Purpose',
    'Place/Destination',
  ];

  const rows = orders.map((o) =>
    [
      o.travel_order_number || '',
      formatShortDateManila(o.submission_date),
      formatTravelDateRange(o.departure_date, o.return_date),
      o.applicant_name,
      o.purpose,
      o.destination,
    ]
      .map(escapeCsvCell)
      .join(',')
  );

  const csv = '\uFEFF' + [headers.map(escapeCsvCell).join(','), ...rows].join('\r\n');
  const stamp = new Date().toISOString().slice(0, 10);
  downloadFile(`anda-travel-orders-${stamp}.csv`, csv, 'text/csv;charset=utf-8;');
}

export function exportAuditLogsToCsv(logs: AuditLog[]): void {
  const headers = ['Timestamp', 'Action', 'Travel Order ID', 'Actor', 'Description'];
  const rows = logs.map((l) =>
    [l.created_at, l.action, l.travel_order_id || '', l.actor_label, l.description]
      .map(escapeCsvCell)
      .join(',')
  );

  const csv = '\uFEFF' + [headers.map(escapeCsvCell).join(','), ...rows].join('\r\n');
  const stamp = new Date().toISOString().slice(0, 10);
  downloadFile(`anda-travel-order-audit-logs-${stamp}.csv`, csv, 'text/csv;charset=utf-8;');
}
