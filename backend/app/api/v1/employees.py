from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.roles import Role, current_user, require_roles
from app.db.session import get_db
from app.models import AuditLog, Department, Employee, User
from app.schemas.department import DepartmentCreate, DepartmentOut
from app.schemas.employee import EmployeeCreate, EmployeeOut
from app.schemas.user import UserCreate
from app.core.security import hash_password
from app.api.v1.dependencies import scoped_employee_ids

router = APIRouter(tags=["employees and departments"])


@router.get("/employees", response_model=list[EmployeeOut])
def list_employees(db: Session = Depends(get_db), user: User = Depends(current_user)):
    query = select(Employee).order_by(Employee.full_name)
    ids = scoped_employee_ids(db, user)
    if ids is not None:
        query = query.where(Employee.id.in_(ids)) if ids else query.where(Employee.id == "")
    return [EmployeeOut.model_validate(row, from_attributes=True) for row in db.scalars(query).all()]


@router.post("/employees", response_model=EmployeeOut, status_code=201)
def create_employee(payload: EmployeeCreate, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_STAFF, Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    if payload.department_id and not db.get(Department, payload.department_id):
        raise HTTPException(422, "Department was not found.")
    employee = Employee(**payload.model_dump())
    db.add(employee)
    db.flush()
    db.add(AuditLog(actor_id=user.id, action="EMPLOYEE_CREATED", entity_type="employee", entity_id=employee.id, after_json={"employee_no": employee.employee_no, "department_id": employee.department_id, "employment_status": employee.employment_status}))
    db.commit()
    return EmployeeOut.model_validate(employee, from_attributes=True)


@router.get("/departments", response_model=list[DepartmentOut])
def list_departments(db: Session = Depends(get_db), user: User = Depends(current_user)):
    query = select(Department).order_by(Department.name)
    if user.role == "DEPT_HEAD" and user.employee_id:
        employee = db.get(Employee, user.employee_id)
        query = query.where(Department.id == employee.department_id) if employee and employee.department_id else query.where(Department.id == "")
    elif user.role not in {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN", "APPROVER"} and user.role != "EMPLOYEE":
        raise HTTPException(403, "This account cannot list departments.")
    return [DepartmentOut.model_validate(row, from_attributes=True) for row in db.scalars(query).all()]


@router.post("/departments", response_model=DepartmentOut, status_code=201)
def create_department(payload: DepartmentCreate, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    head = db.get(Employee, payload.head_employee_id) if payload.head_employee_id else None
    if payload.head_employee_id and not head:
        raise HTTPException(422, "Department head employee was not found.")
    department = Department(**payload.model_dump())
    db.add(department)
    db.flush()
    if head:
        head.department_id = department.id
    db.add(AuditLog(actor_id=user.id, action="DEPARTMENT_CREATED", entity_type="department", entity_id=department.id, after_json={"code": department.code, "name": department.name, "head_employee_id": department.head_employee_id}))
    db.commit()
    return DepartmentOut.model_validate(department, from_attributes=True)


@router.post("/users", status_code=201)
def create_user(payload: UserCreate, db: Session = Depends(get_db), user: User = Depends(require_roles(Role.HR_ADMIN, Role.SYSTEM_ADMIN))):
    if payload.employee_id and not db.get(Employee, payload.employee_id):
        raise HTTPException(422, "Employee was not found.")
    account = User(username=payload.username, email=payload.email.lower(), password_hash=hash_password(payload.password), employee_id=payload.employee_id, role=payload.role, is_active=True)
    db.add(account)
    db.flush()
    db.add(AuditLog(actor_id=user.id, action="USER_CREATED", entity_type="user", entity_id=account.id, after_json={"username": account.username, "employee_id": account.employee_id, "role": account.role}))
    db.commit()
    return {"id": account.id, "username": account.username, "email": account.email, "employee_id": account.employee_id, "role": account.role}
