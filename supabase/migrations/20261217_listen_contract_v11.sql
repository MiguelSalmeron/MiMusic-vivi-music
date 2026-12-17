begin;

revoke delete on public.listen_events from authenticated;
create schema if not exists mimusic_internal;
revoke all on schema mimusic_internal from public, anon;
grant usage on schema mimusic_internal to authenticated, service_role;

create or replace function mimusic_internal.clean_id(value text, kind text)
returns text language sql immutable strict set search_path = '' as $$
  select case
    when kind='artist' and btrim(value) ~ '^UC[A-Za-z0-9_-]{22}$' then btrim(value)
    when kind='album' and btrim(value) ~ '^MPRE[A-Za-z0-9_-]+$' then btrim(value)
  end
$$;

create or replace function mimusic_internal.device(value text)
returns text language plpgsql immutable strict set search_path = '' as $$
declare d text := public.normalize_device_label(value);
begin
  if d is null or d not in ('phone','desktop','tv') then
    raise exception 'Unknown device label: %', value using errcode='22023';
  end if;
  return d;
end
$$;

create or replace function public.listen_events_normalize()
returns trigger language plpgsql security invoker set search_path = '' as $$
begin
  if tg_op='INSERT' then
    if auth.uid() is not null and new.user_id is distinct from auth.uid() then
      raise exception 'Listen account mismatch' using errcode='42501';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(new.user_id::text, 41));
    if not pg_try_advisory_xact_lock(hashtextextended(new.id::text, 42)) then
      raise exception 'Concurrent listen identifier, retry transaction' using errcode='40001';
    end if;
  end if;
  new.device_label := mimusic_internal.device(coalesce(new.device_label,'phone'));
  new.device_id := nullif(btrim(new.device_id),'');
  new.artist_id := mimusic_internal.clean_id(new.artist_id,'artist');
  new.album_id := mimusic_internal.clean_id(new.album_id,'album');
  return new;
end
$$;

drop trigger if exists listen_events_normalize_biu on public.listen_events;
create trigger listen_events_normalize_biu before insert or update on public.listen_events
for each row execute function public.listen_events_normalize();

create or replace function public.ingest_listen_events_v2(p_events jsonb)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare
  uid_now uuid := auth.uid();
  item jsonb;
  incoming public.listen_events%rowtype;
  existing public.listen_events%rowtype;
  legacy boolean;
  matches uuid[];
  remote uuid;
  outcome text;
  reason text;
  receipts jsonb := '[]';
  seen jsonb := '{}';
  identity_key jsonb;
  pos integer := 0;
  added integer := 0;
  same integer := 0;
begin
  if uid_now is null then raise exception 'not authenticated' using errcode='28000'; end if;
  if jsonb_typeof(p_events) is distinct from 'array' or jsonb_array_length(p_events)>1000 then
    raise exception 'p_events must be an array of at most 1000 items' using errcode='22023';
  end if;
  perform pg_advisory_xact_lock(hashtextextended(uid_now::text, 41));
  for item in select value from jsonb_array_elements(p_events) with ordinality order by ordinality loop
    remote := null;
    reason := null;
    outcome := 'rejected';
    begin
      incoming.id := (item->>'id')::uuid;
      incoming.video_id := nullif(btrim(item->>'video_id'),'');
      incoming.listened_at := (item->>'listened_at')::timestamptz;
      incoming.played_ms := (item->>'played_ms')::integer;
      incoming.device_label := mimusic_internal.device(item->>'device_label');
      incoming.device_id := nullif(btrim(item->>'device_id', E' \t\r\n'),'');
      incoming.is_video := coalesce((item->>'is_video')::boolean,false);
      legacy := (item->>'is_legacy')::boolean;
      if incoming.id is null or incoming.video_id is null or incoming.listened_at is null
        or not isfinite(incoming.listened_at) or incoming.listened_at > now() + interval '5 minutes'
        or (item->>'listened_at') !~ '(Z|[+-][0-9]{2}:[0-9]{2})$'
        or incoming.played_ms is null or incoming.played_ms <= 0
        or incoming.device_label is null or jsonb_typeof(item->'is_legacy') is distinct from 'boolean'
        or (not legacy and incoming.device_id is null) then
        reason := 'invalid_event';
      else
        identity_key := jsonb_build_array(incoming.video_id,incoming.listened_at,incoming.played_ms,
          incoming.device_label,incoming.device_id);
        if seen ? incoming.id::text and seen->(incoming.id::text) <> identity_key then
          reason := 'uuid_mismatch';
        else
          seen := seen || jsonb_build_object(incoming.id::text,identity_key);
        end if;
        select * into existing from public.listen_events e where e.user_id=uid_now and e.id=incoming.id;
        if reason is not null then
          remote := null;
        elsif found then
          if existing.video_id=incoming.video_id and existing.listened_at=incoming.listened_at
             and existing.played_ms=incoming.played_ms and existing.device_label=incoming.device_label
             and (existing.device_id is null or incoming.device_id is null or existing.device_id=incoming.device_id) then
            remote := existing.id;
          else
            reason := 'uuid_mismatch';
          end if;
        else
          select array_agg(candidate.id) into matches
          from (
            select e.id, dense_rank() over (order by
              (e.listened_at=incoming.listened_at) desc,
              (e.device_id is not distinct from incoming.device_id) desc
            ) as priority
            from public.listen_events e
            where e.user_id=uid_now and e.video_id=incoming.video_id and e.device_label=incoming.device_label
              and e.played_ms=incoming.played_ms
              and (e.device_id=incoming.device_id or (legacy and (e.device_id is null or incoming.device_id is null)))
              and e.listened_at between incoming.listened_at - interval '5 seconds' and incoming.listened_at + interval '5 seconds'
              and (legacy or e.listened_at=incoming.listened_at)
          ) candidate
          where candidate.priority=1;
          if cardinality(matches)>1 then
            reason := 'ambiguous_match';
          elsif cardinality(matches)=1 then
            remote := matches[1];
          else
            insert into public.listen_events (
              id,user_id,video_id,title,artist,played_ms,listened_at,device_label,device_id,
              artist_id,album_id,album_title,thumbnail_url,context_type,context_id,context_name,is_video
            ) values (
              incoming.id,uid_now,incoming.video_id,coalesce(item->>'title',''),coalesce(item->>'artist',''),
              incoming.played_ms,incoming.listened_at,incoming.device_label,incoming.device_id,
              item->>'artist_id',item->>'album_id',item->>'album_title',item->>'thumbnail_url',
              item->>'context_type',item->>'context_id',item->>'context_name',incoming.is_video
            ) on conflict do nothing returning id into remote;
            if remote is null then
              reason := 'identity_conflict';
            else
              outcome := 'inserted';
            end if;
          end if;
        end if;
        if remote is not null and outcome <> 'inserted' then outcome := 'duplicate'; end if;
      end if;
    exception
      when data_exception then reason := 'invalid_value'; remote := null; outcome := 'rejected';
      when check_violation or not_null_violation then reason := 'constraint_violation'; remote := null; outcome := 'rejected';
    end;
    if outcome='inserted' then added := added+1;
    elsif outcome='duplicate' then same := same+1;
    end if;
    receipts := receipts || jsonb_build_array(jsonb_build_object(
      'position',pos,'id',item->>'id','status',outcome,'remote_id',remote,'reason',reason,'retryable',false));
    pos := pos+1;
  end loop;
  return jsonb_build_object('received',pos,'inserted',added,'duplicates',same,
    'rejected',pos-added-same,'results',receipts);
end
$$;

create or replace function public.ingest_listen_events(p_events jsonb)
returns integer language plpgsql security invoker set search_path = '' as $$
declare payload jsonb; receipt jsonb;
begin
  if jsonb_typeof(p_events) is distinct from 'array' or jsonb_array_length(p_events)>1000 then
    raise exception 'p_events must be an array of at most 1000 items' using errcode='22023';
  end if;
  select coalesce(jsonb_agg(value || jsonb_build_object(
    'id',gen_random_uuid(),'is_legacy',true,'device_label',coalesce(value->>'device_label','phone')
  ) order by ordinality),'[]'::jsonb) into payload
  from jsonb_array_elements(p_events) with ordinality
  where (value->>'played_ms')::integer is distinct from 0;
  receipt := public.ingest_listen_events_v2(payload);
  if (receipt->>'rejected')::integer > 0 then raise exception 'legacy batch contains rejected events'; end if;
  return (receipt->>'inserted')::integer;
end
$$;

create or replace function mimusic_internal.catalog()
returns table (
  video_id text, listened_at timestamptz, played_ms bigint, device_label text,
  artist_key text, album_key text, title text, artist text, album_title text,
  thumbnail_url text, context_type text, context_id text, context_name text, is_video boolean
) language sql stable security invoker set search_path = '' as $$
  with source as materialized (
    select e.*, mimusic_internal.clean_id(e.artist_id,'artist') as canonical,
      nullif(lower(btrim(regexp_replace(e.artist,'[[:space:]]+',' ','g'))),'') as name_key
    from public.listen_events e where e.user_id=(select auth.uid())
  ), names as (
    select name_key, min(canonical) as resolved from source
    where canonical is not null and name_key is not null
    group by name_key having min(canonical)=max(canonical)
  ), videos as (
    select video_id,name_key,min(canonical) as resolved from source
    where canonical is not null and name_key is not null
    group by video_id,name_key having min(canonical)=max(canonical)
  )
  select s.video_id,s.listened_at,s.played_ms::bigint,s.device_label,
    coalesce(s.canonical,v.resolved,n.resolved,'name:'||s.name_key),
    mimusic_internal.clean_id(s.album_id,'album'),s.title,s.artist,s.album_title,
    s.thumbnail_url,s.context_type,s.context_id,s.context_name,s.is_video
  from source s
  left join videos v on v.video_id=s.video_id and v.name_key=s.name_key
  left join names n on n.name_key=s.name_key
$$;

drop function if exists public.stats_bounds();
drop function if exists public.stats_summary(date,date,text,boolean);
drop function if exists public.stats_top(text,date,date,text,integer,integer,boolean);

create or replace function public.stats_bounds(
  p_device_label text default null, p_exclude_videos boolean default false)
returns jsonb language plpgsql stable security invoker set search_path = '' as $$
declare device text := mimusic_internal.device(p_device_label);
begin
  return (
    select jsonb_build_object('first_at',min(listened_at),'last_at',max(listened_at),'plays',count(*))
    from public.listen_events where user_id=(select auth.uid()) and played_ms>=30000
      and (device is null or device_label=device) and (not p_exclude_videos or not is_video)
  );
end
$$;

create or replace function public.stats_summary(
  p_from date, p_to date, p_tz text default 'America/Managua',
  p_exclude_videos boolean default false, p_device_label text default null)
returns jsonb language plpgsql stable security invoker set search_path = '' as $$
declare device_filter text := mimusic_internal.device(p_device_label);
begin
  return (
    with period_events as materialized (
      select e.*, e.listened_at at time zone p_tz as local_at
      from mimusic_internal.catalog() e
      where e.listened_at >= (p_from::timestamp at time zone p_tz)
        and e.listened_at < (p_to::timestamp at time zone p_tz)
        and e.played_ms>=30000 and (not p_exclude_videos or not e.is_video)
    ), w as (
      select * from period_events where device_filter is null or device_label=device_filter
    ), dev as (
      select device_label as d,sum(played_ms) as ms,count(*) as plays from period_events group by 1
    ), dy as (
      select local_at::date as d,sum(played_ms) as ms from w group by 1
    ), hr as (
      select extract(hour from local_at)::int as h,sum(played_ms) as ms from w group by 1
    )
    select jsonb_build_object(
      'total_ms',coalesce(sum(played_ms),0),'plays',count(*),'unique_songs',count(distinct video_id),
      'unique_artists',count(distinct artist_key),'unique_albums',count(distinct album_key),
      'by_device',coalesce((select jsonb_agg(jsonb_build_object('device',d,'ms',ms,'plays',plays) order by ms desc,d) from dev),'[]'),
      'daily',coalesce((select jsonb_agg(jsonb_build_object('day',d,'ms',ms) order by d) from dy),'[]'),
      'hourly',coalesce((select jsonb_agg(jsonb_build_object('hour',h,'ms',ms) order by h) from hr),'[]')
    ) from w
  );
end
$$;

create or replace function public.stats_top_by_device(
  p_kind text, p_from date, p_to date, p_tz text default 'America/Managua',
  p_limit integer default 5, p_offset integer default 0, p_exclude_videos boolean default false,
  p_device_label text default null)
returns jsonb language plpgsql stable security invoker set search_path = '' as $$
declare device_filter text := mimusic_internal.device(p_device_label);
begin
  if p_kind is null or p_kind not in ('song','artist','album','playlist') then
    raise exception 'Unknown ranking kind' using errcode='22023';
  end if;
  return (
    with b as (
      select case p_kind
        when 'song' then video_id
        when 'artist' then artist_key
        when 'album' then album_key
        when 'playlist' then case when context_type='playlist' then nullif(btrim(context_id),'') end
      end as k, e.*
      from mimusic_internal.catalog() e
      where e.listened_at >= (p_from::timestamp at time zone p_tz)
        and e.listened_at < (p_to::timestamp at time zone p_tz)
        and (device_filter is null or e.device_label=device_filter)
        and e.played_ms>=30000 and (not p_exclude_videos or not e.is_video)
    ), ranked as (
      select k,sum(played_ms) as ms,count(*) as plays,
        (array_agg(case p_kind when 'artist' then artist when 'album' then album_title
          when 'playlist' then context_name else title end order by listened_at desc,video_id,title))[1] as label,
        (array_agg(artist order by listened_at desc,artist))[1] as subtitle,
        (array_agg(thumbnail_url order by listened_at desc,thumbnail_url) filter(where thumbnail_url is not null))[1] as thumb
      from b where k is not null group by k
      order by ms desc,plays desc,k limit least(greatest(p_limit,0),100) offset greatest(p_offset,0)
    ), distribution as (
      select k,jsonb_object_agg(device_label,ms) as devices from (
        select b.k,b.device_label,sum(b.played_ms) as ms from b join ranked r using(k)
        where b.device_label is not null group by b.k,b.device_label
      ) d group by k
    )
    select coalesce(jsonb_agg(jsonb_build_object('key',r.k,'title',r.label,'subtitle',r.subtitle,
      'thumbnail_url',r.thumb,'play_ms',r.ms,'plays',r.plays,'devices',coalesce(d.devices,'{}'))
      order by r.ms desc,r.plays desc,r.k),'[]')
    from ranked r left join distribution d using(k)
  );
end
$$;

create or replace function public.stats_top(
  p_kind text, p_from date, p_to date, p_tz text default 'America/Managua',
  p_limit integer default 5, p_offset integer default 0, p_exclude_videos boolean default false,
  p_device_label text default null)
returns jsonb language sql stable security invoker set search_path = '' as $$
  select public.stats_top_by_device(p_kind,p_from,p_to,p_tz,p_limit,p_offset,p_exclude_videos,p_device_label)
$$;

revoke all on function public.listen_events_normalize() from public, anon;
grant execute on function public.listen_events_normalize() to authenticated, service_role;
revoke all on function mimusic_internal.catalog(), mimusic_internal.clean_id(text,text),
  mimusic_internal.device(text) from public, anon;
grant execute on function mimusic_internal.catalog(), mimusic_internal.clean_id(text,text),
  mimusic_internal.device(text) to authenticated, service_role;
revoke all on function public.ingest_listen_events(jsonb), public.ingest_listen_events_v2(jsonb),
  public.stats_bounds(text,boolean), public.stats_summary(date,date,text,boolean,text),
  public.stats_top(text,date,date,text,integer,integer,boolean,text),
  public.stats_top_by_device(text,date,date,text,integer,integer,boolean,text) from public, anon;
grant execute on function public.ingest_listen_events(jsonb), public.ingest_listen_events_v2(jsonb),
  public.stats_bounds(text,boolean), public.stats_summary(date,date,text,boolean,text),
  public.stats_top(text,date,date,text,integer,integer,boolean,text),
  public.stats_top_by_device(text,date,date,text,integer,integer,boolean,text) to authenticated, service_role;

do $$
begin
  if exists (
    select 1 from pg_proc p join pg_namespace n on n.oid=p.pronamespace
    where n.nspname='public' and p.proname in ('stats_bounds','stats_summary','stats_top','stats_top_by_device',
      'ingest_listen_events','ingest_listen_events_v2')
    group by p.proname having count(*)<>1
  ) then raise exception 'Unexpected RPC overload: review signatures before deployment'; end if;
  if exists (
    select 1 from pg_proc p
    cross join lateral aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) a
    where p.pronamespace='public'::regnamespace and p.proname in (
      'stats_bounds','stats_summary','stats_top','stats_top_by_device',
      'ingest_listen_events','ingest_listen_events_v2')
      and a.grantee not in (p.proowner,'authenticated'::regrole,'service_role'::regrole)
  ) then raise exception 'Unexpected RPC grants: review existing roles before deployment'; end if;
end
$$;
notify pgrst, 'reload schema';
commit;
