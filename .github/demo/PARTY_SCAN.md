# Party rebuild - scan notes (internal, not for release)
## Current architecture (as of dev-367)
- Transport: Supabase RPC via Api.rpc (`call()` in Party.kt:79): party_state (full JSON), party_pulse (~0.3KB: version/pos/sv/status/ended), party_set_playback, party_next, party_locks, party_add_external_song, party_set_host_volume, party_time. Plus PartyRealtime (Realtime.kt): websocket "poke" broadcast per room; poke payload carries {v,q,playing,pos,st} so play/pause/seek applies immediately on receive (Party.kt ~240).
- Poll loop (Party.kt ~267): pulse every 0.9s + 180ms per extra member over 4 when realtime connected; 400ms when realtime DOWN (more load exactly when the net is weak); 2.5s in background. Full party_state only when pulse signature differs.
- Clock: PartyClock (Party.kt:1129): NTP-ish calibration, fastest-RTT median offset, re-run every 60s; oneWay = fastest RTT/2; latency() = autoLatency (BT ? 180 : 0) + manual per-output offset (party_lat_* pref, -300..600).
- Guest apply (Party.kt ~289): on version/queue_id/track change -> playTracks (full reload of queue!) then seek if >250ms off incl. seekLead + latency, then play/pause.
- Drift loop (Party.kt ~298 + PartySyncMath): median-of-3; >300ms & >2.5s since last seek -> HardSeek (aim = expected + seekLead(learned, 0-900ms cap) + latency); 40-300ms -> speed nudge max 4%; <=40ms steady.
- Volume: host polls STREAM_MUSIC every 2s -> party_set_host_volume; guests set STREAM_MUSIC from host_volume when sync on. Member slider (was broken, fixed in 321) -> service.playerVolume.
- Keep-awake flag party_keep_screen; PartyLog in-memory 200 lines.
## 5-Why: delay (phones out of sync)
1. WHY out of sync? Guests start each song late and sit at a fixed offset.
2. WHY start late? Guest reloads the whole queue via playTracks on track change and buffers from scratch; host plays immediately. No ready-handshake / scheduled start.
3. WHY fixed offset remains? Correction relies on oneWay (best RTT/2, underestimates on jitter) + latency() BT fixed 180ms (vivo BT can be 300ms+). Residual <300ms is never sought, only nudged at <=4% (max ~120ms/s convergence, so 250ms offset takes ~2s but nudge stops at <=40ms dead zone - wait, nudge only above 40ms, so up to 40ms permanent). 
4. WHY underestimate RTT? Calibration keeps fastest pings; real delivery delay of the poke/poll is the MEDIAN+, not min. st (server_time) stamping mitigates (roomPosition uses stamped position when present).
5. ROOT: no scheduled-playback anchor; per-device load time + output latency not measured per song; BT estimate fixed.
## 5-Why: break (song cuts/stutters)
1. WHY audible breaks? Seek jumps + speed resets + rebuffer.
2. WHY seek jumps? Drift loop hard-seeks whenever |drift|>300ms and 2.5s since last; after each track change the 250ms threshold seek in the apply effect also fires (audible jump once loaded).
3. WHY does drift oscillate >300ms? poll-position estimate vs local clock mismatch on jittery net (400ms polls when realtime down make RTT noisy); seekLead learning caps at 900ms and adapts slowly (0.5 gain).
4. WHY rebuffer? LoadControl bufferForPlayback 750ms / rebuffer 5s; on weak net the guest underruns; on resume it's behind -> hard seek -> another jump. Prefetch only the NEXT song (gapless), not 2.
5. ROOT: corrections are reactive, not scheduled; buffer policy not party-aware; speed set/reset every poll cycle can glitch on some OEM audio paths.
## Other findings
- Poll when realtime down = 400ms: hammers weak links (contributes to stalls). Should back off, not speed up.
- playTracks on every track change reloads whole queue on guests (heavy, and breaks gapless prefetch benefit).
- No host migration, no sequence numbers beyond playback.version, no state machine, no reconnect-with-backoff on realtime socket visible in Realtime.kt (check).
- Party volume slider fix (321) routes through service.playerVolume - matches MusicService ownership.
- Realtime.kt: reconnect on failure/close = fixed 3s, no exponential backoff/jitter (brief wants backoff+jitter). Heartbeat 25s. Broadcast-only, self=false.
- Note: PARTY_SCAN.md is a working note, never commit it to the repo (keep untracked; .github/demo pushes must not include it).
- Host actions: party_set_playback(play/pause+position), party_next(ended/skip), party_skip_vote (guests). Song end: controller-side loop every 1.5s watching STATE_ENDED (Party.kt:404); auto-advance watcher at :387.
- Play/pause click sends CURRENT position with is_playing flip; guests apply via fast-path poke then confirm by poll. Position is taken at click time, no server-time scheduling (this is the "play now" model the brief replaces with scheduled start).
- Party SQL RPCs live in Supabase directly (NOT in repo; repo has only backend/refresh + email-templates). Server stamps server_time and advances pos server-side (pulse pos moves between polls without client writes) - inferred from client behavior; mark Unverified in audit until checked in Supabase dashboard.
## Server-side (verified via Supabase management query, Dec 2)
- party_pulse: pos = position_ms + elapsed since position_updated_at when playing; st = now(). Server anchor model EXISTS.
- party_set_playback: bumps playback_version, sets position_updated_at=now(). No scheduled-start field.
- party_next: ended-report guard (ignores stale/glitch phones unless admin or position really near end). party_advance_log exists.
- party_leave: HOST MIGRATION ALREADY EXISTS (admin leaves -> longest-standing active member becomes admin; nobody left -> party ends).
- 33 party_* RPCs total. members table columns: see above.
- party_members columns: party_id, user_id, role, status, can_control, muted, joined_at, grants, display_name. NO last_seen heartbeat column (zombie detection missing server-side; can add last_seen updated by party_pulse - schema change via management API).

## REBUILD PLAN (client-first, server changes minimal)
A. Core sync rework (fixes delay):
  1. Scheduled start: on playback_version change, compute start anchor = server_time + START_DELAY_MS (1200ms); preload track immediately, pause-at-anchor, start playback exactly at anchor using PartyClock-synced time. Host too (host applies own action with the same delay so all phones start together). Needs a small server addition? No - client can derive anchor from pulse's st + version; host schedules its own start the same way after party_set_playback returns.
  2. Position anchor everywhere: position = anchor_pos + (syncedNow - anchor_st) when playing (replace ad-hoc additions of oneWay/seekLead/latency in the apply effect; keep seek only in the drift loop).
  3. Drift loop keep: dead zone 40ms, nudge <=4% to 300ms, hard seek >300ms (max 1 per 2.5s). Add: after buffer stall recovery (STATE_BUFFERING->READY), immediate resync check (skip the 2.5s wait once).
B. Breaks:
  1. Prefetch next 2 songs on guests (extend the existing gapless-1 approach).
  2. Poll backoff when realtime down: 400ms -> 1.5s (the fast poll hammered weak links; poke reconnect covers immediacy).
  3. Realtime reconnect: exponential backoff 1/2/4/8/16/30s + jitter (now fixed 3s).
  4. Network change (WiFi<->data): force clock recalibration + immediate pulse (ConnectivityManager callback).
  5. BT/headphone change: re-estimate output latency (Fx.kt hook -> PartyClock), brief recalibration.
  6. Heartbeat/zombies: add party_members.last_seen (server: party_pulse updates it; members list marks stale >15s). Small SQL migration.
C. Stability: PartySyncState enum (Idle/Connecting/Syncing/Playing/Buffering/Reconnecting/Ended) driving the In-sync pill + gating drift corrections; dispose audit on leave; sequence guard: ignore pokes/versions older than applied.
D. Settings > Party Mode (new section, glass, new toggles OFF): sync profile (Tight/Balanced/Data saver), latency manual slider + auto-calibrate entry (exists as CalibrationCard - link), auto-reconnect (default ON - it's a fix), prefetch count 1/2/3 (default 2), keep screen awake (exists), sync indicator (default ON - exists), diagnostics/PartyLog viewer (exists - link).
E. NOT doing (with reason): ready handshake majority-vote (adds server round trips; scheduled start covers it), WebRTC/local-server rewrite (Supabase realtime + scheduled anchors reaches the <50ms goal on same WiFi at far less risk).

## IMPLEMENTATION LOG (dev-369, Part A+B+C-lean)
SERVER (applied + verified via management API, additive/backward compatible):
- party_members.last_seen column added; party_pulse touches it every pulse (heartbeat)
- party_pulse + party_state now return pos_at (position_updated_at) - the server instant playback last changed
- party_state members include last_seen
- party_set_playback/party_next DROP+CREATE returning jsonb {v,q,playing,pos,pos_at,st}; grants re-added (authenticated)
- party_pulse: stale-admin migration - admin silent 30s -> longest-standing active member with live heartbeat claims (atomic update parties set admin_id where admin_id <> uid)
CLIENT:
- Scheduled start (PartySyncMath.START_DELAY_MS=1200, rawPosition/startAnchor/anchorTarget pure fns + tests): apply effect preloads paused, seeks to anchor target (raw + 1200 + latency), plays at the server anchor; drift corrections pause during the wait (schedUntil); pause-loop while queue loads beats playQueue's async playWhenReady=true; late detection falls back to live-position correction
- Fast poke is real now: call() broadcasts the server-returned numbers in the realtime poke; fast path applies version/pos/st/pos_at immediately (play/pause/seek ~100-200ms)
- Poll backoff when realtime down: 400 -> 1500ms (anchors make sync immune to detection latency)
- Realtime reconnect: exponential backoff 1/2/4/8/16/30s + 30% jitter, reset on successful join (was fixed 3s)
- Stall recovery: Player.Listener measures BUFFERING->READY; >400ms stall unlocks one immediate drift correction (bypasses 2.5s seek throttle)
- Network change (registerDefaultNetworkCallback): PartyClock recalibration; output change (AudioDeviceCallback on main handler): drops stale drift median
- Prefetch next 2 on every phone (want = queue[0..1]), profile-aware count
- PartyLink state machine (Connecting/Syncing/InStep/CatchingUp/Reconnecting, pure + tests) drives the room sync pill
- Member list shows Reconnecting... when a heartbeat is >15s stale
- Settings > Party Mode: keep-screen moved there, new Sync profile (Tight/Balanced/Saver; balanced = old behavior default)
NOT DONE YET: ready handshake (server member-ready field) - optional, anchors cover it; full PartySyncState rewrite of loops (kept light: linkState only, no risky re-architecture); BT latency still fixed 180ms estimate (no reliable Android API).

## dev-370 (Part 3+4, committed locally, push after 369 demo)
- Ready handshake: party_members.ready_v + party_ready RPC (server, verified); client reports when current song is loaded+READY; member rows show "Loading..." when behind the room's playback version
- PartySyncEngine: single owner for seek/stall/scheduled-start flags (replaces 4 ad-hoc arrays); unit-tested transitions
- Settings > Party Mode complete: sync profile, Preload ahead 1/2/3, Party sound delay (manual +/- per output, reuses PartyClock), keep screen
- PartyLog: "you are the host now" on handover
REMAINING: none for rebuild core. Proof on 2 phones (final build): measure actual drift in PartyLog.
