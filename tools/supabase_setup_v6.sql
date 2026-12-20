-- =====================================================================
-- 블로그도우미 수파베이스 추가 SQL V6 (2026-12-20) — 영상 사본 공유 (영상공유설계안_V01.md)
-- 여러 번 실행해도 괜찮다. 마이그레이션 이름 blogdoumi_video_v6.
-- 1) 보관함이 mp4(720p 사본, 25MB 까지)도 받기  2) 회원당 300MB  3) 정리 봇이 mp4 를 '안 쓰는 파일'로 잘못 지우지 않기 · 800MB 넘으면 영상부터
-- =====================================================================

update storage.buckets
   set file_size_limit = 26214400, allowed_mime_types = array['image/jpeg', 'video/mp4']
 where id = 'media';

-- 내 폴더 합계가 300MB 아래인가 (올리기·덮어쓰기 규칙에서 씀)
create or replace function public.media_room() returns boolean
language sql stable security definer set search_path = '' as $$
  select coalesce(sum((metadata ->> 'size')::bigint), 0) < 314572800
    from storage.objects
   where bucket_id = 'media' and (storage.foldername(name))[1] = auth.uid()::text;
$$;

-- 오래된 순 (용량 안전장치). 영상 사본을 먼저, 다음 줄인 사진, p_thumbs 면 썸네일까지
create or replace function public.bot_oldest(p_thumbs boolean, p_limit int) returns setof text
language sql stable security definer set search_path = '' as $$
  select name from storage.objects
   where bucket_id = 'media' and (p_thumbs or name not like '%\_t.jpg')
   order by (name like '%.mp4') desc, created_at limit least(greatest(p_limit, 1), 1000);
$$;

-- 어느 글(지우지 않은 글)에도 안 쓰이는 사진·썸네일·영상 사본 (하루 넘은 것만)
create or replace function public.bot_orphan_media() returns setof text
language sql stable security definer set search_path = '' as $$
  select o.name from storage.objects o
   where o.bucket_id = 'media' and o.created_at < now() - interval '1 day'
     and not exists (
       select 1 from public.posts p, jsonb_array_elements(coalesce(p.data -> 'media', '[]'::jsonb)) m
        where p.user_id::text = (storage.foldername(o.name))[1] and not p.deleted
          and m ->> 'id' = regexp_replace(storage.filename(o.name), '(_t\.jpg|\.jpg|\.mp4)$', ''));
$$;

revoke execute on function public.bot_oldest(boolean, int), public.bot_orphan_media() from public, anon, authenticated;
grant execute on function public.bot_oldest(boolean, int), public.bot_orphan_media() to service_role;

select '블로그도우미 영상 사본 V6 완료' as 결과;
