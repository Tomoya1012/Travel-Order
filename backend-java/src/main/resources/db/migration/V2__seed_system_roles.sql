-- Seed role definitions only. Accounts, employees and signing assignments must
-- be provisioned separately; this migration contains no credentials or real people.
INSERT INTO roles (code, name, description) VALUES
    ('EMPLOYEE', 'Employee', 'Employee self-service access.'),
    ('DEPARTMENT_HEAD', 'Department Head', 'Department recommendation role; a scoped signing authority is also required.'),
    ('HR', 'Human Resources', 'Human resources administration, credit certification and finalization role.'),
    ('MAYOR', 'Mayor', 'Final approval role for the Mayor; a current signing authority is also required.'),
    ('VICE_MAYOR', 'Vice Mayor', 'Final approval role for the Vice Mayor; a current signing authority is also required.'),
    ('SYSTEM_ADMIN', 'System Administrator', 'Technical and account administration only; this role grants no signing authority.');
