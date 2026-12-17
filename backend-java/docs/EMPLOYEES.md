# Employee master-data maintenance

Account provisioning and assisted password recovery have since been added;
see [ACCOUNTS.md](ACCOUNTS.md) for the confirmed support policy and workflow.

This module adds `/employees`, `/employees/new`, and `/employees/{id}/edit` to
the [organization and authentication foundation](ORGANIZATION.md). Authorized
staff can create, edit, deactivate, and reactivate employee records. Records
are preserved rather than deleted, including their account and organization
references. Login/account activation remains a separate responsibility.

## Access policy and unresolved personnel rules

Employee maintenance includes access to salary and personnel details. The
confirmed default is **HR and SYSTEM_ADMIN**, as requested by the project owner.
Other roles do not grant employee maintenance access. The policy is enforced on
HTTP routes and service methods, and navigation follows the same setting.

The LGU can configure `hrmis.employee.maintenance-roles`, or the equivalent
`HRMIS_EMPLOYEE_MAINTENANCEROLES` environment variable:

| Value | Permitted roles |
| --- | --- |
| `HR` | HR only |
| `HR,SYSTEM_ADMIN` (default) | HR and System Admin |
| `SYSTEM_ADMIN` | System Admin only |
| Empty string | No employee maintenance access |

Other role names reject startup. This module creates no users or role assignments.
The one-time bootstrap account has only SYSTEM_ADMIN and can maintain employees,
including salary, under the confirmed default policy. Account provisioning and
account recovery remain subsequent work. Existing deployments with an explicit
HR-only override must change it to `HR,SYSTEM_ADMIN` to adopt this policy.

The existing schema determines required fields: employee number, department,
position, first name, and last name. Salary, hire date, employment status,
middle name, and suffix remain optional. Employment status is a bounded text
field reflecting the personnel record, not a fabricated list of government
classifications. No leave eligibility, accrual, or salary-based calculation
depends on it. Confirm required field completeness and controlled employment
statuses with HR before using these records in the leave workflow.

## Validation and historical records

Employee numbers remain unique and case-sensitive. Text fields remove surrounding
whitespace; blank optional text becomes null. Salary is a decimal with at most
12 integer digits and 2 decimal places, and cannot be negative. Excess decimal
places are rejected before PostgreSQL could round them. Invalid dates, UUIDs,
missing required fields, and invalid assignments produce a controlled 400.

New assignments require active departments and positions. Existing inactive
assignments remain selectable on the employee's edit form so unrelated details
can be corrected without forcing reassignment. Shared database row locks hold
the selected department and position stable while the employee transaction
commits. No new organization-maintenance permission is granted to HR.

V5 adds an employee version column. Hidden form versions and JPA optimistic
locking prevent stale submissions from overwriting newer changes. Duplicate
numbers and stale edits return 409 without altering the saved record. Reload
the saved version before reapplying changes. Missing employees return 404.

Each create/update/deactivation/reactivation records the actor and a full
before/after personnel snapshot in the append-only audit table. Audit writes
and employee writes share one transaction, so an audit failure rolls back the
employee change. Audit snapshots include salary and must receive the same
restricted access and retention treatment as employee records. There is no
public audit endpoint. The employee list omits salary; the restricted edit form
displays it. HTML output is escaped, forms use CSRF tokens, and only DTO fields
can be submitted. No user-account or role fields are bound from employee forms.

Employee updates do not create or alter finalized leave documents. Those
documents and their immutable snapshots belong to the later leave module.

## Files and schema

| Files | Purpose |
| --- | --- |
| `employee/controller/`, `employee/dto/`, `employee/service/` | Employee forms, views, access policy, guarded transactions and controllers |
| `employee/entity/Employee.java`, `employee/repository/EmployeeRepository.java` | Employee updates, versioning and ordered reads |
| `organization/*/*Repository.java` | Locked assignment lookup for employee writes |
| `security/SecurityConfiguration.java` | Configurable employee route/service policy |
| `templates/employees/`, `templates/home.html`, `templates/fragments/layout.html` | Personnel screens and role-aware navigation |
| `db/migration/V5__version_employee_master_data.sql` | Employee optimistic-lock version; V1-V4 unchanged |
| `src/test/java/gov/lgu/hrmis/employee/EmployeeAccessTest.java` | Explicit policy configuration and failure behavior |
| `src/test/java/gov/lgu/hrmis/persistence/EmployeeWorkflowIT.java` | Real login, role/CSRF boundaries, validation, transactions and rendered forms |

## Build and verify

Use the [existing startup and administrator setup instructions](ORGANIZATION.md).
Run `./mvnw.cmd verify` for unit/MVC tests and packaging, and
`./mvnw.cmd -Pintegration verify` for PostgreSQL integration tests. As before,
integration tests require Docker or the explicit `TEST_DATABASE_*` variables.
They create isolated schemas and use only fictional personnel records.

On 2026-09-09, Java 21.0.12.1 / PostgreSQL 17.11 `-Pintegration verify` passed
all 87 tests: 45 unit/MVC tests and 42 PostgreSQL integration tests, including
15 employee workflow cases. There were no failures, errors, or skips. This used
the external test database option; Docker startup was not exercised. Reports
are in `target/surefire-reports` and `target/failsafe-reports`.

The full 87-test suite also passed after confirming HR and SYSTEM_ADMIN access.
Employee workflow tests use the application's default policy and exercise
salary access, updates, deactivation/reactivation, and actor audit records for
each permitted role; the other four roles remain denied.

The packaged JAR also passed actual HTTP checks for administrator bootstrap,
login, department/position setup, configured SYSTEM_ADMIN employee access via
`HRMIS_EMPLOYEE_MAINTENANCEROLES`, employee creation, salary omission from the
list, hire-date rendering on edit, deactivation, and logout. This override was
limited to the smoke-test process. The default was subsequently updated to
HR and SYSTEM_ADMIN following the project owner's access-policy confirmation.
The temporary application was stopped, its isolated schema removed, and the
test database stopped. No application-database users or personnel were seeded.

The next module is account provisioning and recovery, followed by explicit
signing-authority management. Leave types/accounts and opening-balance ledger
work follow those foundations. Government approvals and attendance have not
been implemented.
