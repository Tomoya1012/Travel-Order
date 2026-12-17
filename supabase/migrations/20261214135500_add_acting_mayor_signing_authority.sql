-- Allow ACTING_MAYOR as a signing_authority on travel_orders
ALTER TABLE public.travel_orders
  DROP CONSTRAINT IF EXISTS travel_orders_signing_authority_check;

ALTER TABLE public.travel_orders
  ADD CONSTRAINT travel_orders_signing_authority_check
  CHECK (
    signing_authority = ANY (
      ARRAY['MAYOR'::text, 'VICE_MAYOR'::text, 'ACTING_MAYOR'::text]
    )
  );

-- Update admin_update_signing_authority to accept ACTING_MAYOR and custom acting mayor name
DROP FUNCTION IF EXISTS public.admin_update_signing_authority(uuid, text);

CREATE OR REPLACE FUNCTION public.admin_update_signing_authority(
  p_order_id uuid,
  p_signing_authority text,
  p_acting_mayor_name text DEFAULT NULL::text
)
  RETURNS public.travel_orders
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'public'
AS $function$
declare
  v_row public.travel_orders%rowtype;
  v_admin public.admin_users%rowtype;
  v_settings public.app_settings%rowtype;
  v_acting_name text;
begin
  if not public.is_active_admin() then
    raise exception 'Unauthorized: HR/Admin access required.';
  end if;

  if p_signing_authority not in ('MAYOR', 'VICE_MAYOR', 'ACTING_MAYOR') then
    raise exception 'Invalid signing authority.';
  end if;

  v_acting_name := nullif(trim(coalesce(p_acting_mayor_name, '')), '');
  if p_signing_authority = 'ACTING_MAYOR' and v_acting_name is null then
    raise exception 'Acting Municipal Mayor name is required.';
  end if;

  select * into v_admin from public.admin_users where id = auth.uid();
  select * into v_row from public.travel_orders where id = p_order_id for update;

  if not found then
    raise exception 'Application not found.';
  end if;

  if v_row.status in ('REJECTED', 'CANCELLED') then
    raise exception 'Cannot change signing authority for rejected or cancelled travel orders.';
  end if;

  if p_signing_authority = 'ACTING_MAYOR' then
    update public.travel_orders
    set
      signing_authority = 'ACTING_MAYOR',
      signatory_name_snapshot = v_acting_name,
      signatory_title_snapshot = 'Acting Municipal Mayor',
      updated_at = now()
    where id = p_order_id
    returning * into v_row;
  elsif v_row.status = 'APPROVED' then
    select * into v_settings from public.app_settings where id = 1;
    update public.travel_orders
    set
      signing_authority = p_signing_authority,
      signatory_name_snapshot = case
        when p_signing_authority = 'MAYOR' then v_settings.mayor_name
        else v_settings.vice_mayor_name
      end,
      signatory_title_snapshot = case
        when p_signing_authority = 'MAYOR' then v_settings.mayor_title
        else v_settings.vice_mayor_title
      end,
      updated_at = now()
    where id = p_order_id
    returning * into v_row;
  else
    update public.travel_orders
    set
      signing_authority = p_signing_authority,
      signatory_name_snapshot = null,
      signatory_title_snapshot = null,
      updated_at = now()
    where id = p_order_id
    returning * into v_row;
  end if;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'SIGNING_AUTHORITY_UPDATED',
    v_row.id,
    auth.uid(),
    v_admin.email,
    'Changed signing authority for ' || coalesce(v_row.travel_order_number, v_row.reference_number) ||
      ' to ' || p_signing_authority ||
      case when p_signing_authority = 'ACTING_MAYOR' then ' (' || v_acting_name || ')' else '' end || '.'
  );

  return v_row;
end;
$function$;

REVOKE ALL ON FUNCTION public.admin_update_signing_authority(uuid, text, text) FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.admin_update_signing_authority(uuid, text, text) TO authenticated, postgres;

-- Preserve typed ACTING_MAYOR signatory_name_snapshot when approving
CREATE OR REPLACE FUNCTION public.admin_approve_order(p_order_id uuid, p_remarks text DEFAULT NULL::text)
  RETURNS public.travel_orders
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'public'
AS $function$
declare
  v_row public.travel_orders%rowtype;
  v_admin public.admin_users%rowtype;
  v_settings public.app_settings%rowtype;
  v_seq integer;
  v_year text := extract(year from (now() at time zone 'Asia/Manila'))::int::text;
  v_to_number text;
  v_sig_name text;
  v_sig_title text;
begin
  if not public.is_active_admin() then
    raise exception 'Unauthorized: HR/Admin access required.';
  end if;

  select * into v_admin from public.admin_users where id = auth.uid();
  select * into v_row from public.travel_orders where id = p_order_id for update;

  if not found then
    raise exception 'Application not found.';
  end if;

  if v_row.status <> 'VERIFIED' then
    raise exception 'Only verified applications can be approved.';
  end if;

  select * into v_settings from public.app_settings where id = 1 for update;

  if not exists (
    select 1
    from public.travel_orders
    where travel_order_number like '%-' || v_year
  ) then
    v_seq := 1;
  else
    v_seq := greatest(v_settings.mayor_next_seq, v_settings.vice_mayor_next_seq);
  end if;

  if v_row.signing_authority = 'MAYOR' then
    v_sig_name := v_settings.mayor_name;
    v_sig_title := v_settings.mayor_title;
  elsif v_row.signing_authority = 'ACTING_MAYOR' then
    v_sig_name := coalesce(nullif(trim(v_row.signatory_name_snapshot), ''), v_settings.vice_mayor_name);
    v_sig_title := coalesce(nullif(trim(v_row.signatory_title_snapshot), ''), 'Acting Municipal Mayor');
  else
    v_sig_name := v_settings.vice_mayor_name;
    v_sig_title := v_settings.vice_mayor_title;
  end if;

  update public.app_settings
  set
    mayor_next_seq = v_seq + 1,
    vice_mayor_next_seq = v_seq + 1,
    updated_at = now()
  where id = 1;

  v_to_number := lpad(v_seq::text, 4, '0') || '-' || v_year;

  update public.travel_orders
  set
    status = 'APPROVED',
    travel_order_number = v_to_number,
    approval_date = now(),
    approved_by = auth.uid(),
    approved_by_email = v_admin.email,
    signatory_name_snapshot = v_sig_name,
    signatory_title_snapshot = v_sig_title,
    remarks = coalesce(nullif(trim(p_remarks), ''), remarks),
    updated_at = now()
  where id = p_order_id
  returning * into v_row;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'APPLICATION_APPROVED',
    v_row.id,
    auth.uid(),
    v_admin.email,
    'Approved ' || v_row.reference_number || ' and generated Travel Order #' || v_to_number ||
      ' (' || v_sig_title || ': ' || v_sig_name || ').'
  );

  return v_row;
end;
$function$;

REVOKE EXECUTE ON FUNCTION public.admin_approve_order(uuid, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.admin_approve_order(uuid, text) TO authenticated;
