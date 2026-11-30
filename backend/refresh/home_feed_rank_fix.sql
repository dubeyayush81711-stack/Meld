CREATE OR REPLACE FUNCTION public.home_feed()
 RETURNS jsonb
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO 'public'
AS $function$
declare
  uid uuid := auth.uid();
  day text := current_date::text;
  secs jsonb := '[]'; sec jsonb; a record; trk jsonb; n int;
begin
  if not is_friend() then raise exception 'forbidden'; end if;

  -- 1. one mix per picked artist: that artist's own songs only (popular first, day-stable shuffle)
  for a in select ar.id, ar.name, ar.thumbnail_url from _eff_artists(uid) ua join artists ar on ar.id = ua.artist_id where ua.user_id = uid order by coalesce((select sum(case when w.k='p' then exp(-extract(epoch from now()-w.t)/86400.0/30.0) else 3.0 end) from (select 'p' k, p.played_at t, p.track_id from plays p where p.user_id = uid and p.played_at > now() - interval '90 days' union all select 'l', now(), l.track_id from likes l where l.user_id = uid) w join tracks tt on tt.yt_video_id = w.track_id where tt.artist_id = ar.id), 0) desc, ua.created_at, ar.id loop
    select jsonb_agg(_trk(t) order by x.k), count(*) into trk, n from (
      select ta.track_id, hashtext(day || ta.track_id) k from track_artists ta where ta.artist_id = a.id order by ta.pos limit 40
    ) x join tracks t on t.yt_video_id = x.track_id;
    if n >= 5 then
      trk := (select jsonb_agg(e) from (select e from jsonb_array_elements(trk) with ordinality q(e,o) order by o limit 25) z);
      secs := secs || jsonb_build_object('id','mix:'||a.id,'type','artist_mix','title',a.name||' Mix','subtitle','Songs by '||a.name,
        'cover_url', a.thumbnail_url, 'artist_id', a.id, 'tracks', trk);
    end if;
  end loop;

  -- 2. made for you: round-robin across all picked artists
  select jsonb_agg(_trk(t) order by r.rn, r.ord) into trk from (
    select track_id, row_number() over (partition by artist_id order by pos) rn, hashtext(day||track_id) ord
    from (select ta.track_id, ta.artist_id, ta.pos from track_artists ta join _eff_artists(uid) ua on ua.artist_id = ta.artist_id and ua.user_id = uid) s
  ) r join tracks t on t.yt_video_id = r.track_id where r.rn <= 8;
  select count(*) into n from jsonb_array_elements(coalesce(trk,'[]'));
  if n >= 5 then
    trk := (select jsonb_agg(e order by o) from (select distinct on (e->>'yt_video_id') e, o from jsonb_array_elements(trk) with ordinality q(e,o) order by e->>'yt_video_id', o) z);
    secs := secs || jsonb_build_object('id','made_for_you','type','made_for_you','title','Made for you','subtitle','Based on your artists','tracks', trk);
  end if;

  -- 3. "More like X": songs by artists related to X (never X itself or other picked artists), one section per pick
  for a in select ar.id, ar.name, ar.thumbnail_url from _eff_artists(uid) ua join artists ar on ar.id = ua.artist_id where ua.user_id = uid order by ua.created_at, ar.id loop
    select jsonb_agg(_trk(t) order by x.k), count(*) into trk, n from (
      select distinct on (ta.track_id) ta.track_id, hashtext(day || ta.track_id) k
      from artist_related rel join track_artists ta on ta.artist_id = rel.related_id
      where rel.artist_id = a.id and rel.related_id not in (select artist_id from _eff_artists(uid) where user_id = uid)
        and not exists (select 1 from track_artists tb where tb.track_id = ta.track_id and tb.artist_id in (select artist_id from _eff_artists(uid) where user_id = uid))
        and ta.pos < 15
      order by ta.track_id limit 200) x join tracks t on t.yt_video_id = x.track_id;
    if n >= 5 then
      trk := (select jsonb_agg(e) from (select e from jsonb_array_elements(trk) with ordinality q(e,o) order by o limit 25) z);
      secs := secs || jsonb_build_object('id','more_like:'||a.id,'type','more_like','title','More like '||a.name,'subtitle','Similar artists',
        'cover_url', a.thumbnail_url, 'artist_id', a.id, 'tracks', trk);
    end if;
  end loop;

  -- 4. albums by picked artists (3+ songs of the same album)
  select jsonb_agg(jsonb_build_object('album', g.album, 'artist', g.artist, 'artist_id', g.artist_id, 'cover_url', g.cover, 'track_count', g.c, 'tracks', g.tr) order by g.best) into trk from (
    select t.album, ta.artist_id, max(ar.name) artist, count(*) c, min(ta.pos) best,
           max(coalesce(t.thumbnail_url, t.cover_url)) cover, jsonb_agg(_trk(t) order by ta.pos) tr
    from tracks t join track_artists ta on ta.track_id = t.yt_video_id
      join _eff_artists(uid) ua on ua.artist_id = ta.artist_id and ua.user_id = uid join artists ar on ar.id = ta.artist_id
    where t.album is not null and t.album <> t.title
    group by t.album, ta.artist_id having count(*) >= 3 limit 20) g;
  if trk is not null then secs := secs || jsonb_build_object('id','albums','type','albums','title','Albums for you','albums', trk); end if;

  -- 5. favourite artists and recommended artists
  select jsonb_agg(jsonb_build_object('id', ar.id, 'name', ar.name, 'thumbnail_url', ar.thumbnail_url) order by ua.created_at) into trk
    from _eff_artists(uid) ua join artists ar on ar.id = ua.artist_id where ua.user_id = uid;
  if trk is not null then secs := secs || jsonb_build_object('id','favourite_artists','type','artists','title','Your favourite artists','artists', trk); end if;

  select jsonb_agg(jsonb_build_object('id', q.id, 'name', q.name, 'thumbnail_url', q.thumbnail_url) order by q.votes desc, q.minpos, q.id) into trk from (
    select ar.id, ar.name, ar.thumbnail_url, count(*) votes, min(rel.pos) minpos
    from _eff_artists(uid) ua join artist_related rel on rel.artist_id = ua.artist_id join artists ar on ar.id = rel.related_id
    where ua.user_id = uid and rel.related_id not in (select artist_id from _eff_artists(uid) where user_id = uid)
      and (select count(*) from track_artists tt where tt.artist_id = ar.id) >= 5
    group by ar.id, ar.name, ar.thumbnail_url order by count(*) desc, min(rel.pos), ar.id limit 20) q;
  if trk is not null then secs := secs || jsonb_build_object('id','recommended_artists','type','artists','title','Artists you might like','artists', trk); end if;

  -- 6. activity sections (empty ones are dropped)
  select jsonb_agg(_trk(t) order by x.m desc), count(*) into trk, n from (
    select track_id, max(played_at) m from plays where user_id = uid group by track_id order by max(played_at) desc limit 20) x
    join tracks t on t.yt_video_id = x.track_id;
  if n >= 1 then secs := secs || jsonb_build_object('id','recent','type','recently_played','title','Recently played','tracks', trk); end if;

  select jsonb_agg(_trk(t) order by f.rank), count(*) into trk, n from (
    select track_id, min(rank) rank from chart_tracks where region = 'IN' and fetched_at > now() - interval '30 days' group by track_id order by min(rank) limit 30) f
    join tracks t on t.yt_video_id = f.track_id;
  if n >= 5 then secs := secs || jsonb_build_object('id','trending','type','trending','title','Trending in India','tracks', trk); end if;

  return jsonb_build_object('sections', secs,
    'favourites_playlist_id', (select id from playlists where owner_id = uid and is_favourite));
end $function$
