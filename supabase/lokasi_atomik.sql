-- Jalankan sekali di Supabase -> SQL Editor. Hanya menambah fungsi baru.
create or replace function public.withlis_loc(p_code text, p_id text, p_loc jsonb)
returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or length(p_code) < 3 or length(p_code) > 64
     or p_id is null or length(p_id) > 64
     or p_loc is null or jsonb_typeof(p_loc) <> 'object' or octet_length(p_loc::text) > 4096 then
    return false;
  end if;
  update public.withlis_space s
     set data = jsonb_set(s.data, '{locs}',
           (case when jsonb_typeof(s.data->'locs') = 'object' then s.data->'locs' else '{}'::jsonb end)
           || jsonb_build_object(p_id, p_loc)),
         updated_at = now()
   where s.code = p_code
     and s.data->'profile'->>'pairingCode' = p_code
     and octet_length(s.data::text) + octet_length(p_loc::text) <= 65536;
  return found;
end $$;

revoke all on function public.withlis_loc(text, text, jsonb) from public;
grant execute on function public.withlis_loc(text, text, jsonb) to anon;
