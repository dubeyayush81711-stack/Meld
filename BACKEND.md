# Wavy backend (Supabase)

Project ref: `jzamdwqmvvywxcjwodwy` (free plan). This file lists structure only. **No keys, tokens or passwords are stored here.**

## Where secrets live

- Supabase service_role key and management token: the owner's secure vault only (never in the repo, never in the app).
- The app ships only the public anon key and the project URL (build-time config). Row Level Security protects the data.
- GitHub tokens for CI/push/dispatch: GitHub repo secrets and the owner's vault.
- Groq / OpenRouter keys: stored server side (`app_secrets` holds only a name and a SHA-256 hash, not the key) and in repo secrets.

## Storage buckets

| bucket | public | used for |
|---|---|---|
| app | yes | `Wavy.apk` (stable, updater), `Wavy-preview.apk` (test build) |
| avatars | no | profile photos |
| party-bg | no | party room backgrounds |
| party-voice | no | party voice messages |
| user-wallpaper | no | user wallpapers |
| bug-media | no | bug report photos and videos |

## Realtime

Tables published to `supabase_realtime`: comments, listen_sessions, parties, party_members, party_queue, party_votes, party_skip_votes, party_messages, party_reactions.
Free plan limits (https://supabase.com/docs/guides/realtime/limits): 200 concurrent connections, 100 messages/s, 100 channel joins/s, 20 presence messages/s for the whole project.

## Scheduled jobs (pg_cron)

- `refresh-hot-chart` every 6 hours (`5 */6 * * *`).

Extensions: pg_cron, pg_net, pg_stat_statements, pg_trgm, pgcrypto, plpgsql, supabase_vault, uuid-ossp.

## Tables by feature

### Accounts, profile, onboarding

- `allowed_emails` (RLS on): email text
- `profiles` (RLS on): id uuid, name text, avatar_url text, created_at timestamp with time zone
  - policies: edit own profile (UPDATE); friends read profiles (SELECT)
- `user_artists` (RLS on): user_id uuid, artist_id text, created_at timestamp with time zone
  - policies: pick artists (INSERT); read own picks (SELECT); unpick artists (DELETE); update picks (UPDATE)
- `user_prefs` (RLS on): user_id uuid, dob date, gender text, languages ARRAY, onboarded boolean, updated_at timestamp with time zone, genres ARRAY
  - policies: own prefs insert (INSERT); own prefs read (SELECT); own prefs update (UPDATE)
- `user_settings` (RLS on): user_id uuid, data jsonb, updated_at timestamp with time zone
  - policies: us_delete (DELETE); us_insert (INSERT); us_select (SELECT); us_update (UPDATE)

### Home feed, charts, language tiles, artists

- `artist_details` (RLS on): artist_id text, monthly_audience text, subscribers text, bio text, bio_source text, similar_artists jsonb, fetched_at timestamp with time zone
  - policies: read artist_details (SELECT)
- `artist_related` (RLS on): artist_id text, related_id text, pos integer
  - policies: add related (INSERT); read related (SELECT)
- `artists` (RLS on): id text, name text, thumbnail_url text, name_key text
  - policies: add artists (INSERT); read artists (SELECT)
- `chart_tracks` (RLS on): source text, region text, rank integer, track_id text, fetched_at timestamp with time zone
  - policies: read charts (SELECT); write charts (INSERT)
- `follows` (RLS on): follower_id uuid, followee_id uuid
  - policies: follow as self (INSERT); read own follows (SELECT); unfollow self (DELETE)
- `lang_tracks` (RLS on): lang text, rank integer, track_id text, sublang text, fetched_at timestamp with time zone
  - policies: read lang_tracks (SELECT)
- `song_details` (RLS on): track_id text, lyrics_preview text, lyrics_source text, credits jsonb, fetched_at timestamp with time zone
  - policies: read song_details (SELECT)
- `track_artists` (RLS on): track_id text, artist_id text, pos integer
  - policies: read track_artists (SELECT)
- `tracks` (RLS on): yt_video_id text, title text, artist text, cover_url text, duration_s integer, artist_id text, thumbnail_url text, album text, title_key text, artist_key text, album_key text
  - policies: friends add tracks (INSERT); friends read tracks (SELECT)

### Library: likes, playlists, plays, wrapped

- `comments` (RLS on): id bigint, track_id text, user_id uuid, body text, created_at timestamp with time zone
  - policies: delete own comments (DELETE); read comments (SELECT); write own comments (INSERT)
- `likes` (RLS on): track_id text, user_id uuid, created_at timestamp with time zone
  - policies: like as self (INSERT); read likes (SELECT); unlike self (DELETE)
- `listen_sessions` (RLS on): id uuid, host_id uuid, track_id text, position_ms bigint, is_playing boolean, updated_at timestamp with time zone
  - policies: host creates session (INSERT); host ends session (DELETE); host updates session (UPDATE); read sessions (SELECT)
- `lyric_cards` (RLS on): id bigint, user_id uuid, track_id text, line text, style text, created_at timestamp with time zone
  - policies: read cards (SELECT); write own cards (INSERT)
- `now_playing` (RLS on): user_id uuid, track_id text, title text, artist text, cover_url text, updated_at timestamp with time zone
  - policies: np_followers_read (SELECT); np_owner_write (ALL)
- `play_events` (RLS on): id bigint, user_id uuid, ts timestamp with time zone, track_id text, title text, artist text, artist_id text, dur_s integer
  - policies: pe_del (DELETE); pe_ins (INSERT); pe_sel (SELECT)
- `playlist_tracks` (RLS on): playlist_id bigint, track_id text, position integer, added_by uuid
  - policies: add to own or shared playlist (INSERT); read playlist tracks (SELECT); remove from own playlist (DELETE)
- `playlists` (RLS on): id bigint, owner_id uuid, name text, is_shared boolean, created_at timestamp with time zone, is_favourite boolean
  - policies: create own playlists (INSERT); delete own playlists (DELETE); edit own playlists (UPDATE); read own or shared playlists (SELECT)
- `plays` (RLS on): id bigint, user_id uuid, track_id text, played_at timestamp with time zone
  - policies: log own plays (INSERT); read own plays (SELECT)

### Party (Listen Together)

- `parties` (RLS on): id uuid, code text, name text, admin_id uuid, invite_locked boolean, require_approval boolean, default_can_control boolean, current_queue_id bigint, is_playing boolean, position_ms bigint, position_updated_at timestamp with time zone, playback_version bigint, created_at timestamp with time zone, ended_at timestamp with time zone, bg_path text, bg_blur integer, locks jsonb, sync_host_volume boolean, host_volume integer, auto_approve_suggestions boolean, state_version bigint
  - policies: party read (SELECT)
- `party_advance_log` (RLS on): id bigint, party_id uuid, user_id uuid, via text, from_queue bigint, to_queue bigint, at timestamp with time zone
- `party_members` (RLS on): party_id uuid, user_id uuid, role text, status text, can_control boolean, muted boolean, joined_at timestamp with time zone, grants ARRAY, display_name text, last_seen timestamp with time zone, ready_v bigint
  - policies: party members read (SELECT)
- `party_messages` (RLS on): id bigint, party_id uuid, user_id uuid, body text, created_at timestamp with time zone
  - policies: party msgs read (SELECT)
- `party_queue` (RLS on): id bigint, party_id uuid, track_id text, added_by uuid, played boolean, created_at timestamp with time zone
  - policies: party queue read (SELECT)
- `party_reactions` (RLS on): id bigint, party_id uuid, user_id uuid, emoji text, created_at timestamp with time zone
  - policies: party react read (SELECT)
- `party_reads` (RLS on): party_id uuid, user_id uuid, last_delivered_id bigint, last_read_id bigint, updated_at timestamp with time zone
  - policies: party_reads_select (SELECT)
- `party_skip_votes` (RLS on): party_id uuid, queue_id bigint, user_id uuid
  - policies: party skip read (SELECT)
- `party_votes` (RLS on): queue_id bigint, party_id uuid, user_id uuid
  - policies: party votes read (SELECT)

### Bug reports and crash reports

- `app_errors` (RLS on): fp text, level text, msg text, stack text, screen text, build text, device text, count integer, first_seen timestamp with time zone, last_seen timestamp with time zone, issue_url text
- `bug_reports` (RLS on): id bigint, user_id uuid, created_at timestamp with time zone, source text, text text, device text, android text, build text, screen text, logs text, media ARRAY, handled boolean
  - policies: bug_reports_ins (INSERT)
- `user_bugs` (RLS on): id bigint, user_id uuid, text text, context text, build text, issue_url text, created_at timestamp with time zone

### AI (Ultron, mood, caches)

- `ai_cache` (RLS on): key text, value jsonb, created_at timestamp with time zone
- `ai_usage` (RLS on): user_id uuid, task text, day date, n integer
- `ultron_messages` (RLS on): id bigint, user_id uuid, task text, role text, content text, react text, created_at timestamp with time zone
  - policies: um_del (DELETE); um_ins (INSERT); um_sel (SELECT)

### Secrets index (names and hashes only)

- `app_secrets`: name, sha256_hex. RLS on.


### Other

- `app_errors_daily` (RLS OFF): level text, kinds bigint, total bigint

## Functions (RPC, schema public)

Called by the app through `/rest/v1/rpc/<name>`. Names starting with `_` are internal helpers.

- Party: _p_active, _p_admin, _p_advance, _p_bg_admin, _p_bg_member, _p_can_control, _p_live, _p_voice_ok, _party_bump, _party_bump_self, _party_push, party_add_external_song, party_add_playlist, party_add_song, party_create, party_delete_message, party_end, party_grant, party_join, party_leave, party_locks, party_mark, party_member_action, party_mine, party_next, party_play_now, party_pulse, party_react, party_ready, party_remove_song, party_reset_background, party_send_message, party_set_background, party_set_background_blur, party_set_flags, party_set_host_volume, party_set_lock, party_set_name, party_set_playback, party_settings, party_skip_vote, party_state, party_time, party_unblock, party_vote
- Onboarding and taste: complete_onboarding, handle_new_user, onboarding_done, save_artists, save_artists_ext, save_taste, set_profile
- Feeds and search: daily_mix, home_feed, language_tiles, language_top, player_feed, player_feed_ig, player_trending, profile_stats, search_all, search_artists, search_artists_lang, search_suggest
- Ingest and seeding: _chk_ingest, _eff_artists, _ingest_artist, _trk, artists_needing_details, artists_needing_seed, ingest_artist, ingest_artist_details, ingest_charts, ingest_lang_charts, ingest_song_details, seed_artist, song_details, songs_needing_details
- Other: add_play_to_favourites, is_friend, wavy_key

## Rules for new features

- Every new table gets RLS on and explicit policies in the same migration.
- Add the feature to the list above in the same commit as the migration.
- Do not change an existing RPC's arguments: add a new version instead, old app versions still call the old one.

## Restore

1. Create a new Supabase project (free plan).
2. Apply the schema: the tables, policies and functions listed above (export with `pg_dump --schema-only` from the old project, or run the migration SQL kept by the owner).
3. Create the six storage buckets with the visibility in the table above.
4. Enable the realtime publication for the tables listed above and the `refresh-hot-chart` cron job.
5. Put the new project URL and anon key into the app build config and the repo secrets, then rebuild.
6. Restore data from the daily backup/export if one exists (the free plan has no point-in-time restore: **export regularly**).

## Added in t-558 (no backend change)
- User-added lyrics are stored only on the phone (SharedPreferences `wavy_user_lyrics`), never uploaded.
- Party invite link `com.wavy.app://party?code=XXXX` only pre-fills the join code; the user still taps Join. No new RPC or table.
- Party load check (25 simulated guest accounts, one room): joins, member state reads, member actions (listen_only, allow_control, mute, unmute, remove), blocked rejoin after remove, unblock, leave + rejoin. Test guests are deleted afterwards.
