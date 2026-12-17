const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8000/api/v1').replace(/\/$/, '');

export class ApiError extends Error {
  status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method || 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  if (method === 'POST' || method === 'PATCH') {
    let csrf = readCookie('XSRF-TOKEN');
    if (!csrf) {
      const tokenResponse = await fetch(`${API_BASE_URL}/auth/csrf`, { credentials: 'include' });
      if (tokenResponse.ok) {
        const tokenBody = await tokenResponse.json() as { token?: string };
        csrf = tokenBody.token || readCookie('XSRF-TOKEN');
      }
    }
    if (csrf) headers.set('X-XSRF-TOKEN', csrf);
  }
  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...init,
    method,
    credentials: 'include',
    headers: {
      ...(init.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
      ...Object.fromEntries(headers.entries()),
    },
  });
  if (response.status === 204) return undefined as T;
  const contentType = response.headers.get('content-type') || '';
  const body = contentType.includes('application/json') || contentType.includes('+json') ? await response.json() : await response.text();
  if (!response.ok) {
    const responseDetail = typeof body === 'object' && body !== null && 'detail' in body ? body.detail : undefined;
    const detail = Array.isArray(responseDetail)
      ? responseDetail.map((entry: unknown) => {
          if (typeof entry !== 'object' || entry === null) return String(entry);
          const validation = entry as { loc?: unknown[]; msg?: unknown };
          const field = Array.isArray(validation.loc) ? validation.loc.filter((part) => part !== 'body').map(String).join('.') : '';
          const message = typeof validation.msg === 'string' ? validation.msg : 'Invalid value.';
          return field ? `${field}: ${message}` : message;
        }).join('; ')
      : typeof responseDetail === 'string'
        ? responseDetail
        : `Request failed (${response.status}).`;
    throw new ApiError(response.status, detail);
  }
  return body as T;
}

function readCookie(name: string): string | undefined {
  if (typeof document === 'undefined') return undefined;
  const prefix = `${name}=`;
  const item = document.cookie.split(';').map((value) => value.trim()).find((value) => value.startsWith(prefix));
  return item ? decodeURIComponent(item.slice(prefix.length)) : undefined;
}

export const apiClient = {
  get: <T>(path: string) => request<T>(path),
  post: <T>(path: string, data?: unknown) => request<T>(path, { method: 'POST', body: data === undefined ? undefined : JSON.stringify(data) }),
  patch: <T>(path: string, data?: unknown) => request<T>(path, { method: 'PATCH', body: data === undefined ? undefined : JSON.stringify(data) }),
  upload: <T>(path: string, file: File) => {
    const form = new FormData();
    form.append('file', file);
    return request<T>(path, { method: 'POST', body: form });
  },
};

export { API_BASE_URL };
