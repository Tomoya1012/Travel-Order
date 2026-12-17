-- Allow CANCELLED status on travel_orders for last-minute cancelled approved travels
ALTER TABLE public.travel_orders
  DROP CONSTRAINT IF EXISTS travel_orders_status_check;

ALTER TABLE public.travel_orders
  ADD CONSTRAINT travel_orders_status_check
  CHECK (
    status = ANY (
      ARRAY[
        'PENDING_REVIEW'::text,
        'FOR_VERIFICATION'::text,
        'VERIFIED'::text,
        'APPROVED'::text,
        'CORRECTION_REQUESTED'::text,
        'REJECTED'::text,
        'CANCELLED'::text
      ]
    )
  );

-- Guarded RPC for active HR/Admin users to mark an APPROVED travel order as CANCELLED
CREATE OR REPLACE FUNCTION public.admin_cancel_approved_order(
  p_order_id uuid,
  p_remarks text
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

  if length(trim(coalesce(p_remarks, ''))) = 0 then
    raise exception 'Cancellation remarks are required.';
  end if;

  select * into v_admin from public.admin_users where id = auth.uid();
  select * into v_row from public.travel_orders where id = p_order_id for update;

  if not found then
    raise exception 'Application not found.';
  end if;

  if v_row.status <> 'APPROVED' then
    raise exception 'Only approved travel orders can be marked as cancelled.';
  end if;

  update public.travel_orders
  set
    status = 'CANCELLED',
    remarks = trim(p_remarks),
    updated_at = now()
  where id = p_order_id
  returning * into v_row;

  insert into public.audit_logs (action, travel_order_id, actor_id, actor_label, description)
  values (
    'APPROVED_ORDER_CANCELLED',
    v_row.id,
    auth.uid(),
    v_admin.email,
    'Cancelled approved travel order ' || coalesce(v_row.travel_order_number, v_row.reference_number) ||
      ' — Reason: ' || trim(p_remarks)
  );

  return v_row;
end;
$function$;

REVOKE ALL ON FUNCTION public.admin_cancel_approved_order(uuid, text) FROM PUBLIC, anon, service_role;
GRANT EXECUTE ON FUNCTION public.admin_cancel_approved_order(uuid, text) TO authenticated, postgres;
