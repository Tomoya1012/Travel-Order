CREATE TABLE departments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(50) NOT NULL,
    name VARCHAR(200) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_departments_code UNIQUE (code),
    CONSTRAINT ck_departments_code_not_blank CHECK (btrim(code) <> ''),
    CONSTRAINT ck_departments_name_not_blank CHECK (btrim(name) <> '')
);

CREATE TABLE positions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(200) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_positions_title_not_blank CHECK (btrim(title) <> '')
);

CREATE TABLE employees (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_no VARCHAR(50) NOT NULL,
    department_id UUID NOT NULL,
    position_id UUID NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    first_name VARCHAR(100) NOT NULL,
    middle_name VARCHAR(100),
    suffix VARCHAR(20),
    salary NUMERIC(14, 2),
    employment_status VARCHAR(50),
    date_hired DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_employees_employee_no UNIQUE (employee_no),
    CONSTRAINT fk_employees_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT fk_employees_position FOREIGN KEY (position_id) REFERENCES positions (id),
    CONSTRAINT ck_employees_employee_no_not_blank CHECK (btrim(employee_no) <> ''),
    CONSTRAINT ck_employees_last_name_not_blank CHECK (btrim(last_name) <> ''),
    CONSTRAINT ck_employees_first_name_not_blank CHECK (btrim(first_name) <> ''),
    CONSTRAINT ck_employees_salary_nonnegative CHECK (salary >= 0)
);

CREATE INDEX idx_employees_department_id ON employees (department_id);
CREATE INDEX idx_employees_position_id ON employees (position_id);

CREATE TABLE user_accounts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_id UUID,
    username VARCHAR(100) NOT NULL,
    email VARCHAR(254),
    password_hash VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    account_locked BOOLEAN NOT NULL DEFAULT FALSE,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    last_login_at TIMESTAMPTZ,
    password_changed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_accounts_employee_id UNIQUE (employee_id),
    CONSTRAINT uq_user_accounts_username UNIQUE (username),
    CONSTRAINT uq_user_accounts_email UNIQUE (email),
    CONSTRAINT fk_user_accounts_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_user_accounts_username_not_blank CHECK (btrim(username) <> ''),
    CONSTRAINT ck_user_accounts_password_hash_not_blank CHECK (btrim(password_hash) <> ''),
    CONSTRAINT ck_user_accounts_failed_login_attempts_nonnegative CHECK (failed_login_attempts >= 0)
);

CREATE TABLE roles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description TEXT,
    CONSTRAINT uq_roles_code UNIQUE (code),
    CONSTRAINT ck_roles_code_not_blank CHECK (btrim(code) <> ''),
    CONSTRAINT ck_roles_name_not_blank CHECK (btrim(name) <> '')
);

CREATE TABLE user_roles (
    user_id UUID NOT NULL,
    role_id UUID NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assigned_by UUID,
    CONSTRAINT pk_user_roles PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES user_accounts (id),
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id),
    CONSTRAINT fk_user_roles_assigned_by FOREIGN KEY (assigned_by) REFERENCES user_accounts (id)
);

COMMENT ON COLUMN user_roles.assigned_by IS
    'Nullable for bootstrap/system assignments before an assigning user account exists.';

CREATE INDEX idx_user_roles_role_id ON user_roles (role_id);
CREATE INDEX idx_user_roles_assigned_by ON user_roles (assigned_by);

CREATE TABLE signing_authorities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    authority_type VARCHAR(30) NOT NULL,
    user_id UUID NOT NULL,
    department_id UUID,
    effective_from DATE NOT NULL,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_signing_authorities_user FOREIGN KEY (user_id) REFERENCES user_accounts (id),
    CONSTRAINT fk_signing_authorities_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_signing_authorities_type CHECK (
        authority_type IN ('DEPARTMENT_HEAD', 'HR_CERTIFIER', 'MAYOR', 'VICE_MAYOR')
    ),
    CONSTRAINT ck_signing_authorities_effective_dates CHECK (
        effective_to IS NULL OR effective_to >= effective_from
    ),
    CONSTRAINT ck_signing_authorities_department_head_scope CHECK (
        authority_type <> 'DEPARTMENT_HEAD' OR department_id IS NOT NULL
    )
);

CREATE INDEX idx_signing_authorities_user_id ON signing_authorities (user_id);
CREATE INDEX idx_signing_authorities_department_id ON signing_authorities (department_id);
CREATE INDEX idx_signing_authorities_active_scope
    ON signing_authorities (authority_type, department_id, effective_from, effective_to)
    WHERE active = TRUE;

-- Application entity callbacks maintain updated_at on changes; the defaults also
-- timestamp rows created directly during controlled setup or migration operations.
-- Signing assignments are separate from roles: SYSTEM_ADMIN is never implicitly
-- an approving authority. Authorization checks belong to the later workflow module.
