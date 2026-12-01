-- Allow each applicant one approved Travel Order download. Active HR/Admin users
-- remain unlimited through both the admin print RPC and name-search print RPC.
alter table public.travel_orders
  add column if not exists applicant_downloaded_at timestamptz;

create or replace function public.get_travel_order_by_token(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_row public.travel_orders%rowtype;
  v_settings public.app_settings%rowtype;
begin
  if length(trim(coalesce(p_token, ''))) < 16 then
    return null;
  end if;

  select * into v_row
  from public.travel_orders
  where tracking_token = trim(p_token);

  if not found then
    return null;
  end if;

  select * into v_settings from public.app_settings where id = 1;

  return jsonb_build_object(
    'id', v_row.id,
    'reference_number', v_row.reference_number,
    'tracking_token', v_row.tracking_token,
    'travel_order_number', case when v_row.status = 'APPROVED' then v_row.travel_order_number else null end,
    'signing_authority', v_row.signing_authority,
    'applicant_name', v_row.applicant_name,
    'position', v_row.position,
    'destination', v_row.destination,
    'departure_date', v_row.departure_date,
    'return_date', v_row.return_date,
    'purpose', v_row.purpose,
    'transportation', v_row.transportation,
    'accommodation_type', v_row.accommodation_type,
    'persons_contacted', v_row.persons_contacted,
    'department_head', v_row.department_head,
    'status', v_row.status,
    'submission_date', v_row.submission_date,
    'review_started_at', v_row.review_started_at,
    'verification_date', v_row.verification_date,
    'approval_date', v_row.approval_date,
    'remarks', v_row.remarks,
    'print_count', v_row.print_count,
    'applicant_downloaded_at', v_row.applicant_downloaded_at,
    'signatory_name', coalesce(
      v_row.signatory_name_snapshot,
      case when v_row.signing_authority = 'MAYOR' then v_settings.mayor_name else v_settings.vice_mayor_name end
    ),
    'signatory_title', coalesce(
      v_row.signatory_title_snapshot,
      case when v_row.signing_authority = 'MAYOR' then v_settings.mayor_title else v_settings.vice_mayor_title end
    )
  );
end;
$$;

create or replace function public.record_travel_order_print(
  p_order_id uuid,
  p_tracking_token text default null
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_row public.travel_orders%rowtype;
  v_actor text;
  v_actor_id uuid := null;
  v_is_admin boolean := false;
begin
  select * into v_row
  from public.travel_orders
  where id = p_order_id
  for update;

  if not found then
    raise exception 'Travel order not found.';
  end if;

  if v_row.status <> 'APPROVED' then
    raise exception 'Only approved Travel Orders can be printed.';
  end if;

  if public.is_active_admin() then
    select coalesce(email, full_name) into v_actor from public.admin_users where id = auth.uid();
    v_actor_id := auth.uid();
    v_is_admin := true;
  elsif p_tracking_token is not null and trim(p_tracking_token) = v_row.tracking_token then
    if v_row.applicant_downloaded_at is not null then
      raise exception 'This approved Travel Order has already been downloaded by the applicant.';
    end if;
    v_actor := v_row.applicant_name || ' (Applicant)';
  else
    raise exception 'Unauthorized print action.';
  end if;

  update public.travel_orders
  set
    print_count = print_count + 1,
    last_printed_at = now(),
    applicant_downloaded_at = case
      when v_is_admin then applicant_downloaded_at
      else now()
    end,
    updated_at = now()
  where id = v_row.id;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'TRAVEL_ORDER_PRINTED',
    v_row.id,
    v_actor_id,
    coalesce(v_actor, 'System'),
    'Printed Travel Order #' || coalesce(v_row.travel_order_number, v_row.reference_number)
  );
end;
$$;

create or replace function public.get_approved_travel_order_for_name_print(
  p_reference_number text,
  p_applicant_name text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_order public.travel_orders%rowtype;
  v_settings public.app_settings%rowtype;
  v_is_admin boolean := false;
begin
  if length(trim(coalesce(p_reference_number, ''))) = 0
     or length(trim(p_reference_number)) > 50 then
    raise exception 'A valid application reference is required.';
  end if;

  if length(trim(coalesce(p_applicant_name, ''))) = 0
     or length(trim(p_applicant_name)) > 150 then
    raise exception 'A valid applicant name is required.';
  end if;

  select * into v_order
  from public.travel_orders
  where reference_number = trim(p_reference_number)
    and lower(trim(applicant_name)) = lower(trim(p_applicant_name))
    and status = 'APPROVED'
  for update;

  if not found then
    raise exception 'Approved Travel Order not found for the provided name and reference.';
  end if;

  v_is_admin := public.is_active_admin();

  if not v_is_admin and v_order.applicant_downloaded_at is not null then
    raise exception 'This approved Travel Order has already been downloaded by the applicant.';
  end if;

  select * into v_settings from public.app_settings where id = 1;

  update public.travel_orders
  set
    print_count = print_count + 1,
    last_printed_at = now(),
    applicant_downloaded_at = case
      when v_is_admin then applicant_downloaded_at
      else now()
    end,
    updated_at = now()
  where id = v_order.id;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'TRAVEL_ORDER_PRINTED',
    v_order.id,
    null,
    v_order.applicant_name || ' (Name search)',
    'Printed approved Travel Order #' || v_order.travel_order_number || ' from name search.'
  );

  return jsonb_build_object(
    'travel_order_number', v_order.travel_order_number,
    'order_date', coalesce(v_order.approval_date, v_order.submission_date),
    'signing_authority', v_order.signing_authority,
    'signatory_name', coalesce(
      v_order.signatory_name_snapshot,
      case when v_order.signing_authority = 'MAYOR' then v_settings.mayor_name else v_settings.vice_mayor_name end
    ),
    'signatory_title', coalesce(
      v_order.signatory_title_snapshot,
      case when v_order.signing_authority = 'MAYOR' then v_settings.mayor_title else v_settings.vice_mayor_title end
    ),
    'applicant_name', v_order.applicant_name,
    'position', v_order.position,
    'destination', v_order.destination,
    'departure_date', v_order.departure_date,
    'return_date', v_order.return_date,
    'purpose', v_order.purpose,
    'transportation', v_order.transportation,
    'accommodation_type', v_order.accommodation_type,
    'persons_contacted', v_order.persons_contacted,
    'department_head', v_order.department_head,
    'reference_number', v_order.reference_number
  );
end;
$$;
