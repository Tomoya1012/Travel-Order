from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Department, Employee, User

HR_ROLES = {"HR_STAFF", "HR_ADMIN", "SYSTEM_ADMIN"}


def scoped_employee_ids(session: Session, actor: User) -> list[str] | None:
    if actor.role in HR_ROLES or actor.role == "APPROVER":
        return None
    if not actor.employee_id:
        raise HTTPException(403, "This account is not linked to an employee record.")
    if actor.role == "EMPLOYEE":
        return [actor.employee_id]
    if actor.role == "DEPT_HEAD":
        employee = session.get(Employee, actor.employee_id)
        if not employee or not employee.department_id:
            return []
        department = session.get(Department, employee.department_id)
        if not department or department.head_employee_id != actor.employee_id:
            raise HTTPException(403, "This account is not the assigned department head.")
        return list(session.scalars(select(Employee.id).where(Employee.department_id == employee.department_id)).all())
    raise HTTPException(403, "This account cannot access employee leave records.")


def ensure_employee_scope(session: Session, actor: User, employee_id: str) -> None:
    ids = scoped_employee_ids(session, actor)
    if ids is not None and employee_id not in ids:
        raise HTTPException(404, "Employee record was not found.")
