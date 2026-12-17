You are working on a production-oriented government LGU Employee Leave
Management System that will later expand into an Attendance/HRMIS system.

Before changing code, read this entire specification and inspect the existing
repository. Do not redesign established workflows without explicitly explaining
the reason and getting approval.

============================================================
PROJECT
============================================================

Project:
LGU Employee Leave Management System / future HRMIS

Organization:
Philippine Local Government Unit (LGU)

Expected users:
Maximum approximately 200 employees.

Primary priority:
LEAVE MANAGEMENT.

Attendance with QR scanning is Phase 2 and must NOT complicate the V1 leave
implementation unnecessarily.

The system must be designed with Philippine government cybersecurity,
privacy, auditability, and eventual DICT/PNPKI compatibility in mind.

============================================================
TECHNOLOGY STACK
============================================================

Preferred development environment:
- Visual Studio Code

Backend:
- Java 21 LTS
- Spring Boot 3.x
- Maven / Maven Wrapper

Spring components:
- Spring MVC
- Spring Security
- Spring Data JPA
- Hibernate
- Bean Validation
- Spring Boot Actuator
- Thymeleaf

Frontend:
- Thymeleaf
- Bootstrap 5
- Minimal JavaScript only where required

Database:
- PostgreSQL

Database migrations:
- Flyway

Database GUI:
- DBeaver Community

PDF:
- Apache PDFBox

Live handwritten signatures:
- JavaScript Signature Pad or equivalent canvas-based implementation

Testing:
- JUnit 5
- Mockito
- Testcontainers with PostgreSQL where appropriate

API testing:
- Bruno or Postman

Source control:
- Git
- Private repository

Deployment target:
- Linux / Ubuntu Server LTS
- Nginx reverse proxy
- HTTPS only
- PostgreSQL must NOT be exposed publicly

Potential future technologies:
- PNPKI digital signatures
- JavaFX gate attendance terminal
- SQLite offline attendance cache
- USB QR scanner

DO NOT introduce React, Angular, Vue, Node.js frontend frameworks,
microservices, Kubernetes, or other major frameworks unless there is a
demonstrated technical requirement.

Prefer a maintainable modular monolithic Spring Boot architecture.

============================================================
CANONICAL GOVERNMENT FORM
============================================================

The official final leave document must be:

CIVIL SERVICE FORM NO. 6
REVISED 2020
APPLICATION FOR LEAVE

The project will use the official secured CSC Form No. 6 Revised 2020 supplied
by the project owner as the canonical document/template.

The system is NOT creating a replacement leave form.

Instead:

User-friendly web application
        ->
database/workflow
        ->
populate the official Civil Service Form No. 6 Revised 2020
        ->
final PDF for printing/download/archive

The web UI does not need to visually imitate the PDF exactly.

It should instead collect the same information in a mobile-friendly,
accessible manner and populate the correct locations in Form 6.

============================================================
FORM 6 RESPONSIBILITIES
============================================================

Sections 1-5:
Mostly populated automatically from employee master data.

Section 6:
Completed by the employee through the web application.

Section 6 includes:
- Type of Leave
- Details of Leave
- Number of Working Days Applied For
- Inclusive Dates
- Commutation
- Signature of Applicant

Section 7.A:
HR Certification of Leave Credits.

Section 7.B:
Department Head Recommendation:
- For approval
- For disapproval with reason

Sections 7.C / 7.D:
Final authorized official:
- Mayor, or
- Vice Mayor depending on routing

Includes:
- Approved days with pay
- Approved days without pay
- Other approved days
- Disapproval reason
- Authorized official signature

============================================================
V1 USER ROLES
============================================================

Roles must support many-to-many assignment because an official can also be
an employee.

Initial roles:

EMPLOYEE
DEPARTMENT_HEAD
HR
MAYOR
VICE_MAYOR
SYSTEM_ADMIN

SYSTEM_ADMIN is NOT automatically an approving authority.

Separation of duties is mandatory.

Examples:

Employee:
- create own leave application
- view own balances
- view own leave history
- sign own application

Department Head:
- all normal employee privileges
- act on Section 7.B only for employees within authorized scope

HR:
- normal employee privileges
- maintain/verify leave balances
- certify Section 7.A
- perform final HR validation
- finalize/post approved leave transactions
- print/archive forms where permitted

Mayor:
- normal employee privileges
- final approval/disapproval for configured applicants

Vice Mayor:
- normal employee privileges
- final approval/disapproval for configured applicants
- currently expected to sign for SB Councilors

System Admin:
- user/account administration
- roles
- system configuration
- departments
- technical administration

System Admin must NOT be able to sign Sections 7.A, 7.B, or 7.C/7.D simply
because of being an administrator.

============================================================
AUTHORITATIVE V1 WORKFLOW
============================================================

The workflow currently approved for implementation is:

1. User logs in.

2. Employee clicks:
   "Application for Leave"

3. Employee chooses final approving authority:
   - Mayor
   - Vice Mayor

   This manual selection is acceptable for V1.
   Later this may be automated based on office/employee classification.

4. System retrieves current available leave credits:
   - Vacation Leave (VL)
   - Sick Leave (SL)

5. System creates a DRAFT leave application.

6. Sections 1-5 of Form 6 are auto-populated from employee master data:
   - Office/Department
   - Name
   - Date of Filing
   - Position
   - Salary

7. Employee completes Section 6:
   - leave type
   - applicable details
   - inclusive dates
   - commutation
   - other required details

8. System calculates working days using:
   - employee work schedule
   - weekends/non-working days
   - holidays
   - applicable future scheduling rules

9. Employee signs in real time.

10. Employee submits.

11. Status becomes:
    PENDING_DEPARTMENT_HEAD

12. Department Head receives an in-system notification.

13. Department Head opens the application and completes Section 7.B:
    - recommend approval, or
    - recommend disapproval with reason

14. Department Head signs in real time or, in the future, with PNPKI.

15. If Department Head disapproves:
    application becomes REJECTED_DEPARTMENT_HEAD.
    No leave credits are deducted.

16. If Department Head recommends approval:
    application becomes PENDING_FINAL_APPROVER.

17. The selected Mayor or Vice Mayor receives a notification.

18. Mayor/Vice Mayor reviews the application and Section 7.B decision.

19. Mayor/Vice Mayor completes final approval/disapproval information
    corresponding to Sections 7.C/7.D.

20. Mayor/Vice Mayor signs:
    - live signature, or
    - PNPKI where available.

21. If final approver disapproves:
    application becomes REJECTED_FINAL_APPROVER.
    No leave credits are deducted.

22. If final approver approves:
    application becomes PENDING_HR.

23. HR receives a notification.

24. HR verifies:
    - application
    - current leave credits
    - amount to deduct
    - applicable supporting documents
    - CSC leave rules

25. HR completes Section 7.A:
    Certification of Leave Credits.

26. HR signs in real time or PNPKI.

27. HR can:
    - CERTIFY / APPROVE
    - RETURN
    - REJECT

28. ONLY after HR certifies/finalizes the application does the system
    update official leave balances.

29. HR finalization must execute as one atomic database transaction.

30. On successful completion:
    - create leave transaction
    - update current leave balance
    - update employee leave history
    - mark application COMPLETED
    - create audit entries
    - generate finalized Civil Service Form No. 6 Revised 2020
    - calculate/store document hash
    - preserve immutable final document
    - make document available for authorized printing/download/archive

HR FINALIZATION IS THE COMMIT POINT.

No leave-credit deduction occurs merely when the employee submits,
Department Head approves, or Mayor/Vice Mayor approves.

============================================================
LEAVE APPLICATION STATUS STATE MACHINE
============================================================

Initial statuses:

DRAFT

PENDING_DEPARTMENT_HEAD

REJECTED_DEPARTMENT_HEAD

PENDING_FINAL_APPROVER

REJECTED_FINAL_APPROVER

PENDING_HR

RETURNED_BY_HR

REJECTED_BY_HR

COMPLETED

CANCELLED

Avoid status names tied directly to Mayor/Vice Mayor where one generic final
approval stage is sufficient.

Store final approving authority separately.

============================================================
LEAVE CREDITS
============================================================

Current LGU leave credits are maintained manually.

There is an existing June 2026 Excel summary containing at least:

NAME
SL
VL

The real workbook cannot be provided because it contains private employee
information.

DO NOT require production employee data for development.

Use fictional/anonymized test data.

The existing June 2026 SL/VL balances will eventually become officially
verified OPENING BALANCES during system migration.

Do NOT pretend that the new system calculated historical balances before
cutover.

Example:

Employee:
TEST EMPLOYEE

Opening date:
defined migration/cutover date

Opening VL:
18.750

Opening SL:
30.000

Store these as auditable opening balance transactions.

============================================================
CSC LEAVE CALCULATIONS
============================================================

Leave accrual and calculations are based on applicable Civil Service Commission
Omnibus Rules on Leave and subsequent applicable CSC issuances.

DO NOT hard-code arbitrary leave computations without a documented business
rule.

The calculation engine should eventually support:
- VL
- SL
- accrual
- deductions
- adjustments
- applicable leave types
- effective dates
- working-day calculations
- future rule changes

Rules should be configurable/versionable where reasonable.

Do NOT simply implement:
balance += 1.25

without considering applicability, service, schedules, effective dates,
and validated CSC requirements.

For V1, build the data model and calculation service in a way that permits
the exact CSC rules to be implemented and tested.

============================================================
LEAVE BALANCE DESIGN
============================================================

Do NOT store only:

employee.vl
employee.sl

Use:

LEAVE_ACCOUNT
+
LEAVE_TRANSACTION ledger

The ledger must explain why every balance changed.

Transaction types may include:

OPENING_BALANCE
ACCRUAL
LEAVE_DEBIT
ADJUSTMENT_CREDIT
ADJUSTMENT_DEBIT
MONETIZATION
REVERSAL

Example:

Opening VL       +18.750
Monthly earning   +1.250
Approved leave    -3.000
-------------------------
Current            17.000

Never silently overwrite balances.

============================================================
PENDING APPLICATIONS
============================================================

An application should not immediately deduct leave credits.

Example:

Actual VL:
10.000

Pending application:
5.000

System may show:

Ledger balance:
10.000

Pending/reserved:
5.000

Available/projected:
5.000

Exact blocking/warning rules will be confirmed with HR.

Design the application so pending leave can be considered without corrupting
the official ledger.

============================================================
DATABASE / ERD
============================================================

Use PostgreSQL.

Prefer UUID primary keys for principal business entities.

Use TIMESTAMPTZ for auditable timestamps.

Use NUMERIC rather than floating point for leave credits and monetary values.

Core tables:

departments
positions
employees

user_accounts
roles
user_roles
signing_authorities

leave_types
leave_accounts
leave_transactions

leave_applications
leave_form_details
leave_application_days
leave_attachments

leave_recommendations
leave_final_decisions
leave_credit_certifications

signature_events
leave_documents

notifications
audit_logs
security_events

holidays
work_schedules
work_schedule_days
employee_schedule_assignments

============================================================
IMPORTANT TABLE REQUIREMENTS
============================================================

DEPARTMENTS

id UUID PK
code VARCHAR unique
name VARCHAR
active BOOLEAN
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ


POSITIONS

id UUID PK
title VARCHAR
active BOOLEAN
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ


EMPLOYEES

id UUID PK
employee_no VARCHAR unique not null
department_id UUID FK
position_id UUID FK
last_name VARCHAR
first_name VARCHAR
middle_name VARCHAR nullable
suffix VARCHAR nullable
salary NUMERIC
employment_status VARCHAR
date_hired DATE
active BOOLEAN
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ


USER_ACCOUNTS

id UUID PK
employee_id UUID FK unique nullable where appropriate
username VARCHAR unique
email VARCHAR unique nullable
password_hash VARCHAR
enabled BOOLEAN
account_locked BOOLEAN
failed_login_attempts INTEGER
last_login_at TIMESTAMPTZ nullable
password_changed_at TIMESTAMPTZ
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ


ROLES

id UUID PK
code VARCHAR unique
name VARCHAR
description TEXT


USER_ROLES

user_id UUID FK
role_id UUID FK
assigned_at TIMESTAMPTZ
assigned_by UUID FK

Composite unique/primary key as appropriate.


SIGNING_AUTHORITIES

Purpose:
Resolve current authorized official without hard-coding a person.

Fields:

id UUID PK
authority_type VARCHAR
user_id UUID FK
department_id UUID FK nullable
effective_from DATE
effective_to DATE nullable
active BOOLEAN
created_at TIMESTAMPTZ

Possible authority types:

DEPARTMENT_HEAD
HR_CERTIFIER
MAYOR
VICE_MAYOR

Support future OIC/delegated authority.


LEAVE_TYPES

id UUID PK
code VARCHAR unique
name VARCHAR
deduct_from_type_id UUID FK nullable
requires_credit BOOLEAN
max_days NUMERIC nullable
requires_attachment BOOLEAN
active BOOLEAN

Do not hard-code only VL and SL.

Form 6 includes multiple leave categories.


LEAVE_ACCOUNTS

id UUID PK
employee_id UUID FK
leave_type_id UUID FK
opening_balance NUMERIC
opening_balance_date DATE
current_balance NUMERIC
balance_as_of DATE
version BIGINT
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ

Unique:
(employee_id, leave_type_id)

Use optimistic locking/versioning where appropriate.


LEAVE_TRANSACTIONS

id UUID PK
leave_account_id UUID FK
leave_application_id UUID FK nullable
transaction_type VARCHAR
amount NUMERIC
balance_before NUMERIC
balance_after NUMERIC
effective_date DATE
remarks TEXT nullable
posted_by_user_id UUID FK
posted_at TIMESTAMPTZ

Leave transactions should be append-oriented.


LEAVE_APPLICATIONS

id UUID PK
application_no VARCHAR unique
employee_id UUID FK
leave_type_id UUID FK
status VARCHAR
final_approver_type VARCHAR
assigned_department_head_user_id UUID FK
assigned_final_approver_user_id UUID FK
date_filed DATE
start_date DATE
end_date DATE
working_days_applied NUMERIC
commutation_requested BOOLEAN
vl_balance_at_filing NUMERIC
sl_balance_at_filing NUMERIC
submitted_at TIMESTAMPTZ nullable
finalized_at TIMESTAMPTZ nullable
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
version BIGINT

Historical snapshot fields are required:

office_name_snapshot
employee_last_name_snapshot
employee_first_name_snapshot
employee_middle_name_snapshot
position_snapshot
salary_snapshot

Reason:
A completed 2026 Form 6 must not change simply because an employee changes
position, salary, name, or department in a later year.


LEAVE_FORM_DETAILS

One-to-one with leave application.

Fields should accommodate Form 6 Section 6.B including:

location_type
location_details
sick_treatment_type
illness_details
women_special_leave_details
study_leave_purpose
other_purpose
other_purpose_details
created_at
updated_at

Possible controlled values:

location_type:
WITHIN_PHILIPPINES
ABROAD

sick_treatment_type:
IN_HOSPITAL
OUT_PATIENT

study_leave_purpose:
MASTERS_DEGREE
BAR_BOARD_REVIEW

other_purpose:
MONETIZATION
TERMINAL_LEAVE
OTHER


LEAVE_APPLICATION_DAYS

id UUID PK
application_id UUID FK
leave_date DATE
credit_units NUMERIC
schedule_hours NUMERIC
created_at TIMESTAMPTZ

Use this to support:
- working-day calculation
- half days
- alternative schedules
- holidays
- future four-day workweek rules


LEAVE_ATTACHMENTS

id UUID PK
application_id UUID FK
attachment_type VARCHAR
original_filename VARCHAR
storage_key VARCHAR
mime_type VARCHAR
size_bytes BIGINT
sha256_hash VARCHAR
uploaded_by_user_id UUID FK
uploaded_at TIMESTAMPTZ

Do not store large uploaded files directly as database BLOBs unless a specific
design review determines otherwise.


LEAVE_RECOMMENDATIONS

Maps to Form 6 Section 7.B.

id UUID PK
application_id UUID unique FK
recommender_user_id UUID FK
recommendation VARCHAR
disapproval_reason TEXT nullable
signature_event_id UUID FK
acted_at TIMESTAMPTZ

Recommendations:
APPROVE
DISAPPROVE


LEAVE_FINAL_DECISIONS

Maps to Form 6 Sections 7.C/7.D.

id UUID PK
application_id UUID unique FK
approver_user_id UUID FK
approver_type VARCHAR
decision VARCHAR
days_with_pay NUMERIC
days_without_pay NUMERIC
other_days NUMERIC nullable
other_specification TEXT nullable
disapproval_reason TEXT nullable
signature_event_id UUID FK
acted_at TIMESTAMPTZ

approver_type:
MAYOR
VICE_MAYOR

decision:
APPROVED
DISAPPROVED


LEAVE_CREDIT_CERTIFICATIONS

Maps to Form 6 Section 7.A.

id UUID PK
application_id UUID unique FK
as_of_date DATE

vl_total_earned NUMERIC
sl_total_earned NUMERIC

vl_less_application NUMERIC
sl_less_application NUMERIC

vl_balance NUMERIC
sl_balance NUMERIC

decision VARCHAR
remarks TEXT nullable
certified_by_user_id UUID FK
signature_event_id UUID FK
certified_at TIMESTAMPTZ

decision:
CERTIFIED
RETURNED
REJECTED


SIGNATURE_EVENTS

Each signature belongs to ONE specific signing event.

Fields:

id UUID PK
application_id UUID FK
signer_user_id UUID FK

form_section VARCHAR

signature_method VARCHAR

signature_storage_key VARCHAR nullable
signature_sha256 VARCHAR nullable

document_hash_before_sign VARCHAR

certificate_serial VARCHAR nullable
certificate_fingerprint VARCHAR nullable

signed_at TIMESTAMPTZ
ip_address INET
user_agent TEXT
created_at TIMESTAMPTZ

form_section:

APPLICANT_6D
SECTION_7A
SECTION_7B
SECTION_7C_7D

signature_method:

LIVE
PNPKI


LEAVE_DOCUMENTS

id UUID PK
application_id UUID FK
document_type VARCHAR
version_no INTEGER
storage_key VARCHAR
sha256_hash VARCHAR
generated_at TIMESTAMPTZ
final_document BOOLEAN
created_by_user_id UUID FK

Example types:

FORM6_DRAFT
FORM6_FINAL

Final documents are immutable.


NOTIFICATIONS

id UUID PK
recipient_user_id UUID FK
application_id UUID FK
notification_type VARCHAR
title VARCHAR
message TEXT
read_at TIMESTAMPTZ nullable
created_at TIMESTAMPTZ


AUDIT_LOGS

id UUID PK
actor_user_id UUID FK nullable
entity_type VARCHAR
entity_id UUID
action VARCHAR
before_data JSONB nullable
after_data JSONB nullable
ip_address INET nullable
user_agent TEXT nullable
created_at TIMESTAMPTZ


SECURITY_EVENTS

id UUID PK
event_type VARCHAR
severity VARCHAR
user_id UUID nullable
ip_address INET nullable
details JSONB
detected_at TIMESTAMPTZ
resolved_at TIMESTAMPTZ nullable


HOLIDAYS

id UUID PK
holiday_date DATE
name VARCHAR
holiday_type VARCHAR
active BOOLEAN


WORK_SCHEDULES

id UUID PK
name VARCHAR
active BOOLEAN


WORK_SCHEDULE_DAYS

id UUID PK
schedule_id UUID FK
day_of_week SMALLINT
working BOOLEAN
hours NUMERIC


EMPLOYEE_SCHEDULE_ASSIGNMENTS

id UUID PK
employee_id UUID FK
schedule_id UUID FK
effective_from DATE
effective_to DATE nullable

============================================================
LIVE SIGNATURE REQUIREMENTS
============================================================

Most LGU users currently do NOT have PNPKI.

Therefore V1 MUST support live handwritten signatures.

Supported input:
- touchscreen
- stylus
- mouse
- trackpad

Do NOT implement a reusable profile signature.

BAD:

users.signature.png

This is prohibited.

A user must perform a new signature action for each leave transaction.

Capture signature through canvas.

Prefer converting captured signature to a safe raster representation such
as PNG.

Do not blindly store arbitrary SVG supplied from the browser.

Each signing event must record:

- authenticated signer
- application
- relevant Form 6 section
- decision
- timestamp
- document/application hash
- IP address
- user agent/session context
- signature hash
- signature method

Before an important official signs, require re-authentication.

Recommended:

Click SIGN
   ->
confirm password/PIN/MFA as configured
   ->
draw signature
   ->
confirm
   ->
record signature event

============================================================
PNPKI
============================================================

PNPKI support is planned but must NOT block V1.

signature_method must support:

LIVE
PNPKI

It must be possible for different signers on the same application to use
different methods.

Example:

Employee      LIVE
Dept Head     LIVE
Mayor         PNPKI
HR            LIVE

Do NOT implement PNPKI based on assumptions.

Actual PNPKI integration must be confirmed with DICT/LGU ICT regarding
certificate/token/client/signing workflow before implementation.

Architecture must allow PNPKI integration later without redesigning the leave
workflow.

============================================================
DOCUMENT INTEGRITY
============================================================

Every important signing/finalization event should be tied to a SHA-256 hash
of the relevant canonical application/document state.

Example:

Application data
     ->
canonical representation
     ->
SHA-256
     ->
stored with signature event

If signed content is changed later, integrity verification must detect it.

A live handwritten signature plus hash/audit trail is NOT equivalent to a
PNPKI digital signature.

Do not falsely label it as such.

============================================================
FINAL FORM 6 PDF
============================================================

Use Apache PDFBox.

The official supplied Civil Service Form No. 6 Revised 2020 PDF must be
treated as the controlled template/foundation.

Populate it using:
- employee snapshot data
- application data
- leave-credit certification
- Section 7.B result
- final approval result
- signatures

The official output must remain recognizable as the actual Civil Service
Form No. 6 Revised 2020.

Do NOT create a custom substitute as the official final form.

Draft forms may be regenerated.

FINALIZED forms must be immutable historical snapshots.

If an employee changes position later, old Form 6 documents must retain
the original position/salary/department recorded when finalized.

============================================================
SECURITY ARCHITECTURE
============================================================

Treat cybersecurity as a core requirement.

Production architecture:

Internet
    ->
Firewall / WAF / rate limiting
    ->
HTTPS
    ->
Nginx
    ->
Spring Boot
    ->
PostgreSQL / private file storage

PostgreSQL must NOT be directly accessible from the public Internet.

Use Spring Security.

For the browser application prefer secure server-side session authentication
unless another approach is approved.

Session cookies:
- Secure
- HttpOnly
- appropriate SameSite configuration

Use CSRF protection.

Password requirements:
- never plaintext
- never reversible encryption
- use modern secure password hashing supported by Spring Security
  such as Argon2id/bcrypt according to final configuration

Roles must be enforced on the SERVER.

Hiding buttons is not authorization.

Authorization checks must include:
- role
- employee ownership where applicable
- department scope
- assigned signing authority
- application state

Example:

Engineering Department Head must NOT be able to change a URL and approve
an HRMO employee's leave.

Return HTTP 403 when unauthorized.

============================================================
PRIVILEGED ACCOUNT SECURITY
============================================================

High-risk roles:

DEPARTMENT_HEAD
HR
MAYOR
VICE_MAYOR
SYSTEM_ADMIN

Support stronger authentication.

MFA should be planned/recommended for privileged users.

Every government-signing action should require re-authentication or an
equivalent strong confirmation mechanism.

Do not allow an unattended logged-in Mayor/HR session to sign with one click.

============================================================
FILE UPLOAD SECURITY
============================================================

Leave applications may contain medical certificates and sensitive supporting
documents.

Allowed file types should initially be tightly controlled, e.g.:
- PDF
- JPEG
- PNG

Validate:
- extension
- MIME type
- actual file signature/magic bytes
- maximum file size

Rename files using random/internal storage identifiers.

Store files outside the public web root.

Files must only be retrieved through authenticated + authorized access.

Plan malware scanning using ClamAV or equivalent.

Never expose:

/uploads/juan_medical_certificate.pdf

as a permanently public URL.

============================================================
DATA PRIVACY
============================================================

Minimize data collection.

Collect only information required by:
- Form 6
- CSC rules
- approved LGU workflow

Medical/illness details and supporting documents require especially careful
access controls.

Development/test environments MUST use fictional/anonymized data.

Never put real employee information into:
- source repository
- public GitHub
- sample SQL
- test fixtures
- developer documentation
- commits

Never commit:
- passwords
- API keys
- secrets
- .env files containing credentials
- production DB dumps
- real employee Excel files
- real supporting documents
- PNPKI private keys/certificates where prohibited

============================================================
DATABASE SECURITY / CONSISTENCY
============================================================

Use:
- primary keys
- foreign keys
- UNIQUE constraints
- CHECK constraints where appropriate
- NOT NULL where applicable
- transactions
- optimistic locking where applicable
- indexes for common secure lookup paths

Prevent:
- duplicate approval records
- duplicate leave deductions
- multiple finalizations of the same leave application
- signature reuse
- unauthorized cross-department approvals
- silent mutation of completed applications

HR finalization should lock/recheck the leave account and application state
before posting.

Example atomic transaction:

BEGIN

verify application status = PENDING_HR

verify HR is authorized

verify current leave account

verify application has not already posted a leave transaction

create leave transaction

update leave account

create leave-credit certification

create signature event

mark application COMPLETED

create audit records

record final document metadata

COMMIT

If any step fails:
ROLLBACK

The same application must never deduct leave twice.

============================================================
AUDIT LOGGING
============================================================

Audit all important actions:

LOGIN_SUCCESS
LOGIN_FAILURE
ACCOUNT_LOCKED

LEAVE_DRAFT_CREATED
LEAVE_SUBMITTED

RECOMMENDED_APPROVAL
RECOMMENDED_DISAPPROVAL

FINAL_APPROVED
FINAL_DISAPPROVED

HR_CERTIFIED
HR_RETURNED
HR_REJECTED

LEAVE_TRANSACTION_POSTED

DOCUMENT_GENERATED
DOCUMENT_FINALIZED

ROLE_ASSIGNED
ROLE_REMOVED

SIGNING_AUTHORITY_CHANGED

SECURITY events where appropriate.

Audit records should be append-oriented.

Normal users must not be able to edit/delete audit history.

============================================================
SECURITY EVENTS
============================================================

Examples:

BRUTE_FORCE_DETECTED
ACCOUNT_LOCKED
UNAUTHORIZED_ACCESS_ATTEMPT
MALWARE_UPLOAD_BLOCKED
PRIVILEGE_CHANGE
SIGNATURE_VALIDATION_FAILURE
DOCUMENT_HASH_MISMATCH

============================================================
WEB SECURITY
============================================================

Protect against at least:

SQL injection
XSS
CSRF
IDOR / broken object-level authorization
session fixation
session theft
brute force
malicious file uploads
clickjacking
open redirects
unsafe deserialization
path traversal
dependency vulnerabilities

Use:
- Spring Security
- JPA/prepared queries
- output escaping
- Content Security Policy
- security headers
- secure cookies
- authorization at service/controller boundary
- request validation
- rate limiting

Do not concatenate user input into SQL.

============================================================
DATABASE MIGRATIONS
============================================================

All schema changes must be implemented through Flyway.

Example:

src/main/resources/db/migration/

V1__create_identity_tables.sql
V2__create_leave_master_tables.sql
V3__create_leave_application_tables.sql
V4__create_leave_ledger.sql
V5__create_signature_tables.sql
V6__create_audit_security_tables.sql

Do not make undocumented production schema changes manually through DBeaver.

============================================================
CODE ARCHITECTURE
============================================================

Use a clean layered structure such as:

controller
service
repository
entity
dto
security
validation
document
notification
audit
config

Do not expose JPA entities directly as HTTP request/response objects.

Use DTOs.

Controllers should be thin.

Business rules belong primarily in services/domain components.

Database access belongs in repositories.

Authorization must not rely solely on UI logic.

Avoid huge "God classes".

============================================================
POSSIBLE PACKAGE STRUCTURE
============================================================

gov.lgu.hrmis

config
security

employee
    controller
    service
    repository
    entity
    dto

organization
    department
    position

leave
    application
    account
    transaction
    approval
    certification
    rules

signature

document

notification

audit

common

Package structure can be improved if needed, but keep modules understandable.

============================================================
NOTIFICATIONS
============================================================

V1 must support in-system notifications.

Example:

Employee submits
    ->
Department Head notified

Department Head approves
    ->
Mayor/Vice Mayor notified

Final approver approves
    ->
HR notified

HR completes/rejects
    ->
Employee notified

Email notification may be added later.

Do not make SMS/push/mobile apps required for V1.

============================================================
LEAVE TYPES
============================================================

Do not hard-code leave behavior everywhere.

Use LEAVE_TYPES.

Initial system must be capable of representing the leave categories found in
Civil Service Form No. 6 Revised 2020, including but not limited to:

Vacation Leave
Mandatory/Forced Leave
Sick Leave
Maternity Leave
Paternity Leave
Special Privilege Leave
Solo Parent Leave
Study Leave
10-Day VAWC Leave
Rehabilitation Privilege
Special Leave Benefits for Women
Special Emergency/Calamity Leave
Adoption Leave
Other purposes such as Monetization / Terminal Leave where applicable

Not all leave types deduct from VL/SL.

Use configuration/business rules rather than scattered string comparisons.

============================================================
FORM VALIDATION
============================================================

Eventually implement Form 6/CSC documentary rules in a central rules service.

Example:

Selected leave type
     ->
validation rule set
     ->
required fields
     ->
required attachment types
     ->
warnings/errors

Do not place all leave rules inside controller if/else statements.

============================================================
WORKING DAYS
============================================================

Do not calculate leave simply as:

endDate - startDate

Use:
- schedule
- workdays
- holidays
- leave_application_days

The resulting value populates:
NUMBER OF WORKING DAYS APPLIED FOR

Design for:
- half days
- future schedule variations
- non-standard workweeks

============================================================
HISTORICAL INTEGRITY
============================================================

Historical leave applications must remain historically accurate.

Do not use current employee values when reproducing a finalized old application.

Store snapshots for:
- name as required
- office/department
- position
- salary
- relevant approval identities/titles
- leave-credit certification
- final decision

Final documents must not silently change after later employee/profile updates.

============================================================
PHASE 2 ATTENDANCE - DO NOT IMPLEMENT YET
============================================================

Attendance will later use:

USB QR scanner
    ->
dedicated gate PC
    ->
JavaFX kiosk application
    ->
local SQLite queue for offline operation
    ->
Spring Boot API
    ->
PostgreSQL

QR is printed on employee ID.

Scanner is expected to behave like keyboard input.

Attendance must work temporarily offline and synchronize later.

Do NOT build this until the leave V1 is functional unless specifically
instructed.

============================================================
DEVELOPMENT PRIORITY
============================================================

Implement incrementally.

Recommended order:

1. Project/bootstrap configuration
2. Flyway setup
3. Organization master data
   - departments
   - positions
4. Employees
5. Authentication
6. Roles / RBAC
7. Signing authorities
8. Leave types
9. Leave accounts
10. Opening balance ledger
11. Leave application draft
12. Section 6 form details
13. working-day calculation
14. employee live signature
15. submission/state machine
16. Department Head Section 7.B
17. Mayor/Vice Mayor final decision
18. HR Section 7.A certification
19. atomic leave posting/finalization
20. Form 6 PDF generation
21. notifications
22. audit/security events
23. file upload/supporting documents
24. security hardening
25. integration tests
26. UAT support

Do not attempt the entire system in one code generation request.

============================================================
TESTING REQUIREMENTS
============================================================

Add tests for business-critical behavior.

Examples:

Employee cannot see another employee's private leave details without authority.

Department Head cannot approve another department's application.

HR cannot certify an application at the wrong workflow stage.

Mayor cannot act before Section 7.B is completed.

Rejected application does not deduct credits.

Pending application does not deduct official credits.

Completed application deducts exactly once.

Calling finalization twice does not duplicate deduction.

Leave balance cannot become corrupted by concurrent HR finalization.

Historical Form 6 snapshot does not change after employee promotion.

System Admin cannot sign government approval simply because they are admin.

Signature belongs to one application only.

Unauthorized attachment access returns forbidden.

Changing signed/finalized content is detected or prevented.

============================================================
CODING RULES FOR CODEX
============================================================

Before modifying files:

1. Inspect the repository.
2. Read existing documentation.
3. Explain any conflict between current code and this specification.
4. Preserve existing working functionality unless a change is required.
5. Make focused changes.
6. Do not invent government/CSC rules not provided by requirements.
7. When a business rule is uncertain, implement an abstraction/configuration
   point and flag the unresolved requirement instead of guessing.
8. Never add real personal data.
9. Never commit secrets.
10. Write migrations for schema changes.
11. Write tests for critical business logic.
12. Run relevant tests/build after changes.
13. Report:
    - files changed
    - schema changes
    - tests added/run
    - remaining issues
    - assumptions requiring confirmation

============================================================
CURRENT FIRST TASK
============================================================

Do NOT build the whole application immediately.

First inspect the repository.

If this is a new repository:

1. Create a clean Spring Boot Java 21 Maven project.
2. Configure PostgreSQL without embedding production credentials.
3. Configure Flyway.
4. Create the initial package structure.
5. Create the first database migration for:
   - departments
   - positions
   - employees
   - user_accounts
   - roles
   - user_roles
   - signing_authorities
6. Create matching JPA entities/repositories.
7. Seed only safe system role codes:
   EMPLOYEE
   DEPARTMENT_HEAD
   HR
   MAYOR
   VICE_MAYOR
   SYSTEM_ADMIN
8. Add basic tests.
9. Do not implement leave approval logic yet.
10. Show the implementation plan and changed files before proceeding to the
    next module.