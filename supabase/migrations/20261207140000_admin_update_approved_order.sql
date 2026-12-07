CREATE OR REPLACE FUNCTION public.admin_update_approved_order(
  p_order_id uuid,
  p_applicant_name text,
  p_position text,
  p_destination text,
  p_departure_date date,
  p_return_date date,
  p_purpose text,
  p_transportation text,
  p_accommodation_type text,
  p_persons_contacted text,
  p_department_head text,
  p_remarks text DEFAULT NULL::text
)
  RETURNS public.travel_orders
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'public'
AS $function$
declare
  v_row public.travel_orders%rowtype;
  v_admin public.admin_users%rowtype;
begin
  if not public.is_active_admin() then
    raise exception 'Unauthorized: HR/Admin access required.';
  end if;

  select * into v_admin from public.admin_users where id = auth.uid();
  select * into v_row from public.travel_orders where id = p_order_id for update;

  if not found then
    raise exception 'Application not found.';
  end if;

  if v_row.status <> 'APPROVED' then
    raise exception 'Only approved travel orders can be edited here.';
  end if;

  if length(trim(coalesce(p_applicant_name, ''))) = 0
     or length(trim(coalesce(p_position, ''))) = 0
     or length(trim(coalesce(p_destination, ''))) = 0
     or length(trim(coalesce(p_purpose, ''))) = 0
     or length(trim(coalesce(p_transportation, ''))) = 0
     or length(trim(coalesce(p_accommodation_type, ''))) = 0
     or length(trim(coalesce(p_persons_contacted, ''))) = 0
     or length(trim(coalesce(p_department_head, ''))) = 0 then
    raise exception 'All travel order fields are required.';
  end if;

  if p_departure_date is null or p_return_date is null or p_return_date < p_departure_date then
    raise exception 'Return date cannot be earlier than departure date.';
  end if;

  update public.travel_orders
  set
    applicant_name = trim(p_applicant_name),
    position = trim(p_position),
    destination = trim(p_destination),
    departure_date = p_departure_date,
    return_date = p_return_date,
    purpose = trim(p_purpose),
    transportation = trim(p_transportation),
    accommodation_type = trim(p_accommodation_type),
    persons_contacted = trim(p_persons_contacted),
    department_head = trim(p_department_head),
    remarks = coalesce(nullif(trim(p_remarks), ''), remarks),
    updated_at = now()
  where id = p_order_id
  returning * into v_row;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'APPROVED_ORDER_EDITED',
    v_row.id,
    auth.uid(),
    v_admin.email,
    'Edited approved travel order ' || coalesce(v_row.travel_order_number, v_row.reference_number) ||
      case when length(trim(coalesce(p_remarks, ''))) > 0 then ' — Remarks: ' || trim(p_remarks) else '.' end
  );

  return v_row;
end;
$function$;

REVOKE ALL ON FUNCTION public.admin_update_approved_order(
  uuid, text, text, text, date, date, text, text, text, text, text, text
) FROM PUBLIC, anon, service_role;

GRANT EXECUTE ON FUNCTION public.admin_update_approved_order(
  uuid, text, text, text, date, date, text, text, text, text, text, text
) TO authenticated, postgres;
