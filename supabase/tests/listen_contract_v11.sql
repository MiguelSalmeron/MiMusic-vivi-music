begin;
set local plpgsql.check_asserts = on;
select set_config('mimusic.test_a',gen_random_uuid()::text,true);
select set_config('mimusic.test_b',gen_random_uuid()::text,true);
insert into auth.users(id) values (current_setting('mimusic.test_a')::uuid),(current_setting('mimusic.test_b')::uuid);
set local role authenticated;
select set_config('request.jwt.claim.sub',current_setting('mimusic.test_a'),true);

do $$
declare
  first_id uuid := gen_random_uuid();
  legacy jsonb := jsonb_build_object('id',first_id,'video_id','abcdefghijk','title','Synthetic',
    'played_ms',30000,'artist','AJR','artist_id','LAabcdefgh','album_id','  ',
    'device_label','Cel','listened_at','2026-06-10T01:00:00Z','is_legacy',true);
  live jsonb := legacy || jsonb_build_object('id',gen_random_uuid(),'device_id','laptop-1',
    'device_label','Laptop','is_legacy',false,'artist_id','UCabcdefghijklmnopqrstuv',
    'album_id','MPREb_example','listened_at','2026-07-01T06:00:00Z');
  receipt jsonb;
  stats jsonb;
  items jsonb;
begin
  assert not has_table_privilege('authenticated','public.listen_events','DELETE');
  assert has_schema_privilege('service_role','mimusic_internal','usage');
  assert (select count(*) from pg_proc p where p.pronamespace='public'::regnamespace
    and p.proname in ('stats_bounds','stats_summary','stats_top','stats_top_by_device',
      'ingest_listen_events','ingest_listen_events_v2')
    and has_function_privilege('authenticated',p.oid,'execute')
    and has_function_privilege('service_role',p.oid,'execute')
    and not has_function_privilege('anon',p.oid,'execute'))=6;
  receipt := public.ingest_listen_events_v2(jsonb_build_array(
    legacy,legacy,
    legacy || jsonb_build_object('id',gen_random_uuid(),'listened_at','2026-06-10T01:00:05Z'),
    legacy || '{"played_ms":30001}', legacy || '{"id":"invalid"}',legacy || '{"played_ms":0}'
  ));
  assert receipt @> '{"received":6,"inserted":1,"duplicates":2,"rejected":3}', receipt::text;
  assert receipt#>>'{results,2,remote_id}'=first_id::text;
  assert receipt#>>'{results,2,position}'='2';
  assert receipt#>>'{results,3,reason}'='uuid_mismatch';
  assert exists(select from public.listen_events where id=first_id and device_label='phone'
    and device_id is null and artist_id is null and album_id is null);
  assert public.ingest_listen_events(jsonb_build_array(legacy-'device_label'))=0;
  assert public.ingest_listen_events(jsonb_build_array(legacy || '{"played_ms":12000,"video_id":"shortshort1"}'))=1;
  receipt := public.ingest_listen_events_v2(jsonb_build_array(
    live,live || jsonb_build_object('id',gen_random_uuid()),
    live || jsonb_build_object('id',gen_random_uuid(),'listened_at','2026-07-01T06:00:01Z'),
    live || jsonb_build_object('id',gen_random_uuid(),'device_id','laptop-2','is_video',true)
  ));
  assert receipt @> '{"inserted":3,"duplicates":1,"rejected":0}', receipt::text;
  receipt := public.ingest_listen_events_v2(jsonb_build_array(
    live || jsonb_build_object('id',gen_random_uuid(),'is_legacy',true),
    live || jsonb_build_object('id',gen_random_uuid(),'is_legacy',true,'listened_at','2026-07-01T06:00:02Z')
  ));
  assert receipt @> '{"inserted":0,"duplicates":1,"rejected":1}', receipt::text;
  assert receipt#>>'{results,0,remote_id}'=live->>'id';
  assert receipt#>>'{results,1,reason}'='ambiguous_match';
  assert public.stats_bounds()->>'plays'='4';
  assert public.stats_bounds('pc',true)->>'plays'='2';
  stats := public.stats_summary('2026-06-01','2026-08-01',p_device_label=>'celular');
  assert stats @> '{"total_ms":30000,"plays":1,"unique_artists":1,"unique_albums":0}', stats::text;
  assert jsonb_array_length(stats->'by_device')=2;
  assert stats->'daily'='[{"day":"2026-06-09","ms":30000}]'::jsonb;
  assert stats->'hourly'='[{"hour":19,"ms":30000}]'::jsonb;
  assert public.stats_summary('2026-06-01','2026-08-01')->>'unique_artists'='1';
  items := public.stats_top('artist','2026-06-01','2026-07-01');
  assert items#>>'{0,key}'='UCabcdefghijklmnopqrstuv', items::text;
  assert public.stats_top_by_device('artist','2026-06-01','2026-08-01',p_device_label=>'mobile')=items;
  assert public.stats_top('album','2026-06-01','2026-07-01')='[]'::jsonb;
  begin
    perform public.stats_summary('2026-06-01','2026-08-01',p_device_label=>'invalid');
    raise exception 'unknown device accepted';
  exception when invalid_parameter_value then null;
  end;
  receipt := public.ingest_listen_events_v2(jsonb_build_array(
    live || jsonb_build_object('id',gen_random_uuid(),'video_id','otherartist',
      'artist_id','UC1234567890123456789012','artist','AJR'),
    legacy || jsonb_build_object('id',gen_random_uuid(),'video_id','undecidable','artist_id',''),
    legacy || jsonb_build_object('id',gen_random_uuid(),'video_id','privateitem','artist_id','FEmusic_library_privately_owned_artist',
      'album_id','local_album','artist','   ')
  ));
  assert receipt->>'inserted'='3';
  assert public.stats_summary('2026-06-01','2026-08-01')->>'unique_artists'='3';
  assert exists(select from mimusic_internal.catalog() where video_id='undecidable' and artist_key='name:ajr');
  assert exists(select from mimusic_internal.catalog() where video_id='privateitem' and artist_key is null and album_key is null);
  select jsonb_agg(legacy || jsonb_build_object('id',gen_random_uuid(),'video_id','batch'||n))
    into items from generate_series(1,500) n;
  assert public.ingest_listen_events_v2(items)->>'inserted'='500';
  assert public.ingest_listen_events_v2(items)->>'duplicates'='500';
  perform set_config('request.jwt.claim.sub',current_setting('mimusic.test_b'),true);
  assert public.stats_bounds()->>'plays'='0';
  assert public.ingest_listen_events_v2(jsonb_build_array(legacy))->>'rejected'='1';
end
$$;
rollback;
