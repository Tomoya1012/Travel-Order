export type LeaveRole = 'EMPLOYEE' | 'DEPT_HEAD' | 'HR_STAFF' | 'HR_ADMIN' | 'APPROVER' | 'SYSTEM_ADMIN';
export type DecimalValue = string | number;

export interface LeaveUser {
  id: string;
  username: string;
  email: string;
  employee_id: string | null;
  role: LeaveRole;
}

export interface Employee {
  id: string;
  employee_no: string;
  full_name: string;
  department_id: string | null;
  position_title: string;
  salary_grade: number | null;
  employment_status: string;
  date_hired: string;
  separation_date: string | null;
  biometric_user_id: string | null;
  is_active: boolean;
  explicit_leave_rule?: string | null;
}

export interface Department {
  id: string;
  code: string;
  name: string;
  head_employee_id: string | null;
  is_active: boolean;
}

export interface LeaveType {
  code: string;
  name: string;
  description: string;
  annual_limit: DecimalValue | null;
  cumulative: boolean;
  deduction_pool: string;
  eligibility_statuses: string[];
  attachment_required: boolean;
  confidential_remarks: boolean;
  max_consecutive_days: DecimalValue | null;
  available_from_assumption?: boolean;
  rule_options?: Record<string, string | number | boolean>;
}

export interface LeaveApplication {
  id: string;
  version: number;
  employee_id: string;
  employee_name: string;
  leave_type_code: string;
  leave_type_name: string;
  start_date: string;
  end_date: string;
  working_days: DecimalValue;
  purpose: string;
  confidential_remarks?: string | null;
  status: string;
  document_number: string | null;
  certified_balance_snapshot: Record<string, string> | null;
  signatory_name_snapshot: string | null;
  signatory_title_snapshot: string | null;
  cancellation_remarks: string | null;
  created_at: string;
}

export type LeaveWorkflowAction = 'submit' | 'certify' | 'recommend' | 'approve' | 'disapprove';

export interface LeaveWorkflowChallenge {
  challenge: string;
  intent: unknown | null;
  preview: unknown | null;
  facts: unknown | null;
}

export interface LeaveWorkflowCommit {
  challenge: string;
  password_confirmation: string;
  signature_png_base64: string;
}

export interface LeaveWorkflowResult {
  id: string;
  status: string;
}

export interface LeaveSigningAuthority {
  signatory_type: 'MAYOR' | 'VICE_MAYOR';
  signatory_name: string;
}

export interface LedgerEntry {
  id: string;
  employee_id: string;
  effective_date: string;
  period_ym: string | null;
  event_type: string;
  vl_delta: DecimalValue;
  sl_delta: DecimalValue;
  other_delta: DecimalValue;
  source_ref_id: string | null;
  remarks: string | null;
  created_at: string;
}

export interface CalculatorRequest {
  employment_status: string;
  start_date: string;
  as_of_date: string;
  opening_vl: string;
  opening_sl: string;
  used_vl: string;
  used_sl: string;
  lwop_days: string;
  tardiness_hours: number;
  tardiness_minutes: number;
  undertime_hours: number;
  undertime_minutes: number;
  forecast_months: 0 | 3 | 6 | 12;
  planned_vl: string;
  planned_sl: string;
}

export interface CalculatorResult {
  arrangement: string;
  covered: boolean;
  as_of_date: string;
  start_date: string;
  service_years: number;
  service_months: number;
  residual_service_days: number;
  opening_vl: DecimalValue;
  opening_sl: DecimalValue;
  earned_vl: DecimalValue;
  earned_sl: DecimalValue;
  lwop_adjustment: DecimalValue;
  used_vl: DecimalValue;
  used_sl: DecimalValue;
  sl_charged_to_sl: DecimalValue;
  sl_fallback_to_vl: DecimalValue;
  tardiness_deduction_vl: DecimalValue;
  undertime_deduction_vl: DecimalValue;
  vl_balance: DecimalValue;
  sl_balance: DecimalValue;
  combined_remaining: DecimalValue;
  applied_rule: string;
  applied_table_rows: Array<{ table: string; period: string; row: string; credit: string }>;
  lwop_assumption: string;
  ledger_breakdown: Array<Record<string, string | DecimalValue>>;
  forecast: null | {
    target_date: string;
    months: number;
    earned_vl: DecimalValue;
    earned_sl: DecimalValue;
    projected_vl: DecimalValue;
    projected_sl: DecimalValue;
    vl_breakdown: string;
    sl_breakdown: string;
    warning: boolean;
  };
}

export interface MonthlyEmployeeInput {
  employee_id: string;
  lwop_days: string;
  tardiness_minutes: number;
  undertime_minutes: number;
  remarks?: string;
}

export interface MonthlyPreviewRow {
  employee_id: string;
  employee_no: string;
  full_name: string;
  eligible: boolean;
  already_posted?: boolean;
  posted?: boolean;
  monthly_credit?: DecimalValue;
  lwop_adjustment?: DecimalValue;
  tardiness_days?: DecimalValue;
  undertime_days?: DecimalValue;
  vl_net_delta?: DecimalValue;
  sl_net_delta?: DecimalValue;
  reason?: string | null;
}
