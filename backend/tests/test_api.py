def test_leave_endpoints_require_login_and_employee_scope(client):
    assert client.get("/api/v1/employees").status_code == 401
    from conftest import login
    login(client, "applicant")
    response = client.get("/api/v1/employees")
    assert response.status_code == 200
    assert [row["employee_no"] for row in response.json()] == ["EMP-002"]
    assert client.get("/api/v1/audit-logs").status_code == 403
    assert client.post("/api/v1/monthly-batches/close", json={"period_ym": "2026-01", "employees": [{"employee_id": response.json()[0]["id"]}]}).status_code == 403


def test_hr_can_list_roster_and_employee_cannot_access_anonymous_search(client):
    from conftest import login
    login(client, "hradmin")
    response = client.get("/api/v1/employees")
    assert response.status_code == 200 and len(response.json()) == 2
    assert client.get("/api/v1/search?name=Test").status_code == 404


def test_leave_type_configuration_is_admin_only_and_audited(client):
    from conftest import login
    login(client, "applicant")
    assert client.patch("/api/v1/leave-types/WL", json={"annual_limit": "4.000"}).status_code == 403
    client.post("/api/v1/auth/logout")
    login(client, "hradmin")
    response = client.patch("/api/v1/leave-types/WL", json={"annual_limit": "4.000"})
    assert response.status_code == 200
    assert response.json()["annual_limit"] == "4.000"
    logs = client.get("/api/v1/audit-logs").json()
    assert any(row["action"] == "LEAVE_TYPE_UPDATED" for row in logs)


def test_wellness_sensitive_remarks_are_masked_from_hr_views(client):
    from conftest import login
    login(client, "applicant")
    created = client.post("/api/v1/applications", json={
        "leave_type_code": "WL", "start_date": "2026-12-25", "end_date": "2026-12-25", "working_days": "1.000",
        "purpose": "Wellness day", "confidential_remarks": "private health information", "emergency_filing": True,
    })
    assert created.status_code == 201
    application_id = created.json()["id"]
    assert created.json()["confidential_remarks"] == "private health information"
    maternity = client.post("/api/v1/applications", json={
        "leave_type_code": "ML", "start_date": "2026-12-25", "end_date": "2026-12-25", "working_days": "1.000",
        "purpose": "private maternity details", "attachment_ref": "HR-CASE-1",
    })
    assert maternity.status_code == 201
    client.post("/api/v1/auth/logout")
    login(client, "hradmin")
    listed = client.get("/api/v1/applications").json()
    row = next(item for item in listed if item["id"] == application_id)
    assert row["confidential_remarks"] is None
    assert row["purpose"] == "Confidential leave details"
    maternity_row = next(item for item in listed if item["id"] == maternity.json()["id"])
    assert maternity_row["purpose"] == "Confidential leave details"


def test_cs_form_print_endpoint_rejects_non_approved_applications(client):
    from conftest import login
    login(client, "applicant")
    created = client.post("/api/v1/applications", json={
        "leave_type_code": "VL", "start_date": "2026-12-25", "end_date": "2026-12-25", "working_days": "1.000",
    })
    assert created.status_code == 201
    assert client.get(f"/api/v1/applications/{created.json()['id']}/print").status_code == 404


def test_cancelled_applications_cannot_be_printed(client, db):
    from datetime import date
    from app.models import Employee, LeaveApplication, User
    from conftest import login
    employee = db.query(Employee).filter(Employee.employee_no == "EMP-002").one()
    actor = db.query(User).filter(User.username == "applicant").one()
    application = LeaveApplication(employee_id=employee.id, leave_type_code="VL", start_date=date(2026, 12, 20), end_date=date(2026, 12, 20), working_days="1.000", status="CANCELLED", created_by=actor.id)
    db.add(application); db.commit()
    login(client, "applicant")
    assert client.get(f"/api/v1/applications/{application.id}/print").status_code == 404


def test_opening_balance_import_allows_a_remarks_backed_negative_adjustment(client, db):
    from conftest import login
    from app.models import Employee
    employee = db.query(Employee).filter(Employee.employee_no == "EMP-002").one()
    employee_id = employee.id
    db.commit()
    login(client, "hrstaff")
    first = client.post(
        "/api/v1/employees/opening-balances/import",
        files={"file": ("opening.csv", "employee_no,cut_off_date,vl,sl\nEMP-002,2026-01-01,10.000,2.000\n", "text/csv")},
    )
    assert first.status_code == 200
    adjustment = client.post(
        "/api/v1/employees/opening-balances/import",
        files={"file": ("adjustment.csv", "employee_no,cut_off_date,vl,sl,event_type,remarks\nEMP-002,2026-01-02,-1.000,0.000,OPENING_ADJUSTMENT,Corrected opening VL\n", "text/csv")},
    )
    assert adjustment.status_code == 200
    ledger = client.get(f"/api/v1/employees/{employee_id}/ledger").json()
    assert [row["vl_delta"] for row in ledger] == ["10.000", "-1.000"]
    duplicate = client.post(
        "/api/v1/employees/opening-balances/import",
        files={"file": ("duplicate.csv", "employee_no,cut_off_date,vl,sl\nEMP-002,2026-01-03,8.000,2.000\n", "text/csv")},
    )
    assert duplicate.status_code == 422


def test_ledger_csv_hides_remarks_from_department_heads_and_approvers(client, db):
    from datetime import date
    from decimal import Decimal
    from app.models import Employee, LeaveLedger, User
    from conftest import login
    employee = db.query(Employee).filter(Employee.employee_no == "EMP-002").one()
    employee_id = employee.id
    admin = db.query(User).filter(User.username == "hradmin").one()
    db.add(LeaveLedger(
        employee_id=employee_id, effective_date=date(2026, 12, 1), event_type="OPENING_ADJUSTMENT",
        vl_delta=Decimal("0.000"), sl_delta=Decimal("0.000"), other_delta=Decimal("0.000"),
        actor_id=admin.id, remarks="HR only adjustment detail",
    ))
    db.commit()

    login(client, "depthead")
    department_csv = client.get(f"/api/v1/employees/{employee_id}/ledger.csv")
    assert department_csv.status_code == 200
    assert "HR only adjustment detail" not in department_csv.text
    client.post("/api/v1/auth/logout")

    login(client, "approver")
    approver_csv = client.get(f"/api/v1/employees/{employee_id}/ledger.csv")
    assert approver_csv.status_code == 200
    assert "HR only adjustment detail" not in approver_csv.text
    client.post("/api/v1/auth/logout")

    login(client, "hradmin")
    hr_csv = client.get(f"/api/v1/employees/{employee_id}/ledger.csv")
    assert hr_csv.status_code == 200
    assert "HR only adjustment detail" in hr_csv.text
