create or replace function public.stats_top_by_device(
  p_kind text, p_from date, p_to date,
  p_tz text default 'America/Managua',
  p_limit integer default 5, p_offset integer default 0,
  p_exclude_videos boolean default false,
  p_device_label text default null)
returns jsonb language sql stable security invoker set search_path = '' as $$
  with w as (
    select e.*
    from public.listen_events e
    where e.user_id = (select auth.uid())
      and e.listened_at >= (p_from::timestamp at time zone p_tz)
      and e.listened_at <  (p_to::timestamp at time zone p_tz)
      and (p_device_label is null or
           (p_device_label in ('phone', 'desktop', 'tv') and e.device_label = p_device_label))
      and e.played_ms >= 30000
      and (not p_exclude_videos or not e.is_video)
  ),
  b as (
    select
      case p_kind
        when 'song' then w.video_id
        when 'artist' then coalesce(w.artist_id, nullif(w.artist, ''))
        when 'album' then w.album_id
        when 'playlist' then case when w.context_type = 'playlist' then w.context_id end
      end as k,
      w.*
    from w
  ),
  b2 as (select * from b where k is not null),
  per_dev as (select k, device_label, sum(played_ms)::bigint as ms from b2 group by 1, 2),
  agg as (
    select k,
           sum(played_ms)::bigint as ms,
           count(*)::int as plays,
           (array_agg(case p_kind when 'artist' then artist when 'album' then album_title when 'playlist' then context_name else title end order by listened_at desc))[1] as title,
           (array_agg(artist order by listened_at desc))[1] as artist,
           (array_agg(thumbnail_url order by listened_at desc) filter (where thumbnail_url is not null))[1] as thumb
    from b2
    group by k
    order by sum(played_ms) desc, count(*) desc, k
    limit least(greatest(p_limit, 0), 100) offset greatest(p_offset, 0)
  )
  select coalesce(jsonb_agg(jsonb_build_object(
      'key', a.k, 'title', a.title, 'subtitle', a.artist, 'thumbnail_url', a.thumb,
      'play_ms', a.ms, 'plays', a.plays,
      'devices', (select jsonb_object_agg(d.device_label, d.ms) from per_dev d where d.k = a.k))
    order by a.ms desc, a.plays desc, a.k), '[]'::jsonb)
  from agg a
$$;

revoke execute on function public.stats_top_by_device(text, date, date, text, integer, integer, boolean, text) from public, anon;
grant execute on function public.stats_top_by_device(text, date, date, text, integer, integer, boolean, text) to authenticated;
