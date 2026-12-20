-- 블로그도우미 수파베이스 v5 (평가 V02 3단계, 2026-12-20 사용자 결정 "표 더해 줘")
-- 달별 숫자(쿠팡·애드포스트 수익, 체험단 신청 수, 블로그 이웃 수, 하루 방문자, 인스타 팔로워)를 계정에 둔다.
-- 글(posts)과 따로: 글이 아니라서 목록·휴지통·봇 정리에 섞이지 않게. 회원이 지워지면 같이 지워진다.
-- 쓰기는 push_kv 함수로만: 달마다·칸마다 합친다(보낸 칸이 이김, 안 보낸 칸은 그대로) → 두 기기가 다른 칸을 고쳐도 잃지 않음.

create table if not exists public.user_kv (
  user_id   uuid not null references auth.users (id) on delete cascade,
  key       text not null check (key in ('monthly')),
  data      jsonb not null default '{}'::jsonb,
  synced_at timestamptz not null default now(),
  primary key (user_id, key)
);
alter table public.user_kv enable row level security;
revoke all on public.user_kv from anon, authenticated;
grant select on public.user_kv to authenticated;
drop policy if exists "내 값만, 승인된 회원만" on public.user_kv;
create policy "내 값만, 승인된 회원만" on public.user_kv for select to authenticated
  using (user_id = (select auth.uid()) and (select public.is_approved()));

-- 결과: 합친 뒤의 data 전체
create or replace function public.push_kv(p_key text, p_data jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  uid uuid := auth.uid();
  out jsonb;
  m text;
  f text;
begin
  if uid is null or not public.is_approved() then raise exception 'not_approved'; end if;
  if p_key is distinct from 'monthly' or jsonb_typeof(p_data) is distinct from 'object' then raise exception 'bad_key'; end if;
  if pg_column_size(p_data) > 65536 then raise exception 'too_big'; end if;
  select data into out from public.user_kv where user_id = uid and key = p_key for update;
  out := coalesce(out, '{}'::jsonb);
  for m in select jsonb_object_keys(p_data) loop
    continue when m !~ '^\d{4}-\d{2}$' or jsonb_typeof(p_data -> m) is distinct from 'object';
    for f in select jsonb_object_keys(p_data -> m) loop   -- 칸 값은 숫자 글자(빈 글자 = 지움)만
      continue when f !~ '^[a-z]{1,20}$' or jsonb_typeof(p_data -> m -> f) is distinct from 'string' or (p_data -> m ->> f) !~ '^\d{0,12}$';
      out := jsonb_set(out, array[m], coalesce(out -> m, '{}'::jsonb) || jsonb_build_object(f, p_data -> m -> f));
    end loop;
  end loop;
  if pg_column_size(out) > 65536 then raise exception 'too_big'; end if;
  insert into public.user_kv (user_id, key, data, synced_at) values (uid, p_key, out, now())
  on conflict (user_id, key) do update set data = excluded.data, synced_at = now();
  return out;
end $$;
revoke all on function public.push_kv(text, jsonb) from public, anon;
grant execute on function public.push_kv(text, jsonb) to authenticated;
