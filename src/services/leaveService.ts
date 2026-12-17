import { apiClient } from './apiClient';
import type {
  CalculatorRequest, CalculatorResult, Department, Employee, LeaveApplication,
  LeaveType, LeaveUser, LedgerEntry, MonthlyEmployeeInput, MonthlyPreviewRow,
  LeaveSigningAuthority, LeaveWorkflowAction, LeaveWorkflowChallenge, LeaveWorkflowCommit, LeaveWorkflowResult,
} from '../types/leave';

export const leaveService = {
  me: () => apiClient.get<LeaveUser>('/auth/me'),
  login: (username: string, password: string) => apiClient.post<LeaveUser>('/auth/login', { username, password }),
  logout: () => apiClient.post<void>('/auth/logout'),
  employees: () => apiClient.get<Employee[]>('/employees'),
  createEmployee: (value: Partial<Employee> & { employee_no: string; full_name: string; employment_status: string; date_hired: string }) => apiClient.post<Employee>('/employees', value),
  departments: () => apiClient.get<Department[]>('/departments'),
  createDepartment: (value: { code: string; name: string; head_employee_id: string | null }) => apiClient.post<Department>('/departments', value),
  leaveTypes: () => apiClient.get<LeaveType[]>('/leave-types'),
  calculate: (value: CalculatorRequest) => apiClient.post<CalculatorResult>('/leave/calculator', value),
  applications: () => apiClient.get<LeaveApplication[]>('/applications'),
  createApplication: (value: Record<string, unknown>) => apiClient.post<LeaveApplication>('/applications', value),
  prepareApplicationAction: (id: string, action: LeaveWorkflowAction, version: number, remarks?: string) =>
    apiClient.post<LeaveWorkflowChallenge>(`/applications/${encodeURIComponent(id)}/${action}/challenge`, { version, remarks }),
  commitApplicationAction: (id: string, action: LeaveWorkflowAction, value: LeaveWorkflowCommit) =>
    apiClient.post<LeaveWorkflowResult>(`/applications/${encodeURIComponent(id)}/${action}`, value),
  signingAuthority: (id: string, signatory_type?: string) =>
    apiClient.post<LeaveSigningAuthority>(`/applications/${encodeURIComponent(id)}/signing-authority`, { signatory_type }),
  cancelApplication: (id: string, cancellation_remarks: string) => apiClient.post<LeaveApplication>(`/applications/${encodeURIComponent(id)}/cancel`, { cancellation_remarks }),
  printableApplication: (id: string) => apiClient.get<LeaveApplication>(`/applications/${encodeURIComponent(id)}/print`),
  ledger: (employeeId: string) => apiClient.get<LedgerEntry[]>(`/employees/${encodeURIComponent(employeeId)}/ledger`),
  balance: (employeeId: string) => apiClient.get<Record<string, string>>(`/employees/${encodeURIComponent(employeeId)}/balance`),
  importOpeningBalances: (file: File) => apiClient.upload<{ imported: number }>('/employees/opening-balances/import', file),
  previewBatch: (period_ym: string, employees: MonthlyEmployeeInput[]) => apiClient.post<{ period_ym: string; rows: MonthlyPreviewRow[] }>('/monthly-batches/preview', { period_ym, employees }),
  closeBatch: (period_ym: string, employees: MonthlyEmployeeInput[]) => apiClient.post<{ period_ym: string; rows: MonthlyPreviewRow[] }>('/monthly-batches/close', { period_ym, employees }),
};
