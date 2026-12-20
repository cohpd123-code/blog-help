-- 블로그도우미 수파베이스 보안 보강 V4 (2026-12-20 보안 점검)
-- 순서: supabase_setup.sql → v2 → v3 → 이 파일. 여러 번 실행해도 됨.
--
-- 1) 지운 글(deleted)은 한도 검사를 안 받으니, 큰 내용을 '지운 글'로 계속 보내 DB(500MB)를 채울 수 있었다
--    → 지운 글은 내용을 {id} 하나로 줄여 저장 (세 클라이언트 모두 원래 {id} 만 보냄)
-- 2) 사진 덮어쓰기(UPDATE, x-upsert)는 150MB 한도 검사가 없었다 → 덮어쓰기에도 media_room() 검사
-- 3) 로그아웃·임시 비밀번호·정지로 세션을 지워도, 이미 받은 로그인 표(1시간)는 계속 통했다
--    → is_approved()·is_admin() 이 '그 표의 세션이 아직 살아 있는지'도 본다 (수파베이스 공식 보안 지침)

create or replace function public.is_approved() returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.profiles where id = auth.uid() and status = 'approved')
     and exists (select 1 from auth.sessions
                  where id = nullif(auth.jwt() ->> 'session_id', '')::uuid and user_id = auth.uid());
$$;

create or replace function public.is_admin() returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.profiles
                  where id = auth.uid() and role = 'admin' and status = 'approved')
     and exists (select 1 from auth.sessions
                  where id = nullif(auth.jwt() ->> 'session_id', '')::uuid and user_id = auth.uid());
$$;

create or replace function public.push_post(p_id text, p_data jsonb, p_updated bigint, p_deleted boolean, p_base_rev integer)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  uid uuid := auth.uid();
  cur public.posts;
begin
  if uid is null or not public.is_approved() then
    raise exception 'not_approved';
  end if;
  if length(p_id) not between 1 and 64 then raise exception 'bad_id'; end if;
  if p_deleted then p_data := jsonb_build_object('id', p_id); end if;   -- 지운 글은 내용을 남기지 않는다
  if pg_column_size(p_data) > 2000000 then raise exception 'too_big'; end if;
  if not p_deleted and (select coalesce(sum(pg_column_size(data)), 0) from public.posts where user_id = uid and id <> p_id)
                       + pg_column_size(p_data) > 52428800 then
    raise exception 'quota';
  end if;

  select * into cur from public.posts where user_id = uid and id = p_id for update;
  if not found then
    insert into public.posts (user_id, id, data, updated, deleted, rev, synced_at)
    values (uid, p_id, p_data, p_updated, p_deleted, 1, now());
    return jsonb_build_object('ok', true, 'rev', 1);
  end if;

  if cur.rev <> p_base_rev then
    return jsonb_build_object('conflict', true, 'rev', cur.rev, 'data', cur.data,
                              'updated', cur.updated, 'deleted', cur.deleted);
  end if;

  update public.posts
     set data = p_data, updated = p_updated, deleted = p_deleted,
         rev = cur.rev + 1, synced_at = now()
   where user_id = uid and id = p_id;
  return jsonb_build_object('ok', true, 'rev', cur.rev + 1);
end $$;

-- 이미 지운 글에 남아 있던 내용도 비운다
update public.posts set data = jsonb_build_object('id', id) where deleted and data <> jsonb_build_object('id', id);

drop policy if exists "media 내 폴더 덮어쓰기" on storage.objects;
create policy "media 내 폴더 덮어쓰기" on storage.objects for update to authenticated
  using (bucket_id = 'media' and (storage.foldername(name))[1] = (select auth.uid()::text) and (select public.is_approved()))
  with check (bucket_id = 'media' and (storage.foldername(name))[1] = (select auth.uid()::text)
              and (select public.is_approved()) and (select public.media_room()));

select '블로그도우미 보안 보강 V4 완료' as 결과;
