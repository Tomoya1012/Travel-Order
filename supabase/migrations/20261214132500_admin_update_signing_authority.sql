-- Allow active HR/Admin users to update signing_authority on pending or approved travel orders
CREATE OR REPLACE FUNCTION public.admin_update_signing_authority(
  p_order_id uuid,
  p_signing_authority text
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
begin
  if not public.is_active_admin() then
    raise exception 'Unauthorized: HR/Admin access required.';
  end if;

  if p_signing_authority not in ('MAYOR', 'VICE_MAYOR') then
    raise exception 'Invalid signing authority.';
  end if;

  select * into v_admin from public.admin_users where id = auth.uid();
  select * into v_row from public.travel_orders where id = p_order_id for update;

  if not found then
    raise exception 'Application not found.';
  end if;

  if v_row.status in ('REJECTED', 'CANCELLED') then
    raise exception 'Cannot change signing authority for rejected or cancelled travel orders.';
  end if;

  if v_row.signing_authority = p_signing_authority then
    return v_row;
  end if;

  if v_row.status = 'APPROVED' then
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
      ' to ' || p_signing_authority || '.'
  );

  return v_row;
end;
$function$;

REVOKE ALL ON FUNCTION public.admin_update_signing_authority(uuid, text) FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.admin_update_signing_authority(uuid, text) TO authenticated, postgres;
