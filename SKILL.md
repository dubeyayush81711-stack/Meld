# Wavy: how to work on this app

Wavy is Ayush's music app, built from the Metrolist fork in this repository. These are his standing
rules. They hold for every change, even when a request does not repeat them. When a request conflicts
with one of them, ask; do not quietly pick a side.

## One state drives everything

- The languages, artists and vibe the person selected are the only inputs that decide what plays.
  Never auto-add a language or an artist, anywhere: not in the queue, not in the pill, not in the guest
  list, not in the set.
- If the selection is narrow, a shorter list is correct. Padding with something he did not pick is a
  bug, not a kindness.
- Every screen reads the same answers object. Do not keep a second copy of the selection in a screen.

## Queue and recommendations

- No repeats in a session, and variety across artists (a few songs per artist at most).
- A real share of genuinely famous songs: use real chart or view data, never invented popularity.
- Seed picks from his own listening history, related to the song playing right now.
- Only songs that are actually good and actually playable. If there is nothing honest to add, say so
  instead of filling the queue.

## Playback

- Self-healing: resolve the next song ahead of time, pre-buffer it, and on failure retry another
  client, then another upload of the same song, then a secondary free source. Remember which route
  won for that song and use it first next time.
- Never silent, never stopped on its own: a watchdog resumes at the same position, and the log says
  why it stopped (focus, decoder, system, network).
- Every failure line shows the real cause and the HTTP status, not "source error".

## Blend and sound

- Advanced beat-matched DJ blend, on by default, with crossfade. The controls live in playback
  settings.
- Tap sound with a subtle click and haptic, with a toggle and volume.
- New toggles default to off unless he asked for them on.

## Player and screens

- The player backdrop follows the current song on every path, with a clean fallback when artwork is
  missing.
- Physics-based motion, 60 fps, no jank on list scroll or transitions. Tablet landscape is a
  first-class layout, not an afterthought.
- Pink and black, Anton headings with Inter body, no counts on tiles, no "coming soon", every screen
  has a back path.

## Footprint and security

- The song cache is re-downloadable, so it lives in the cache directory, hard-capped (about 80 MB,
  LRU, current song plus the next one or two). Pictures are capped separately and small.
- User data stays minimal: compact history, no per-session blobs, no duplicated artwork, bounded logs.
- The APK stays small, and no secret ever ships in it. Keys live server-side.

## Verification before delivery

- We run the build ourselves first. A feature-by-feature checklist with pass or fail and evidence for
  every line, plus a brutal stress pass: weak network, packet loss, airplane mode, low-end device, low
  storage, battery saver, screen off, background for ten minutes, rapid skipping, switching mid-blend,
  force-stop and reopen, and a 30-plus track unattended run.
- A line that cannot be proven stays "not proven". Never a fake pass.
- One final build at a time: link, md5, the checklist and the measured numbers. No interim builds.
- Report honestly what is fixed, what is unmeasured, and what is still missing.

## Repository conventions

- Commit names follow `type(scope): short description`.
- New user-facing text goes into `app/src/main/res/values/metrolist_strings.xml`.
- Do not change the database schema unless it is genuinely necessary.
- The `WAVY_BUILD` counter drives the version name; leave that machinery alone.
- Do not add anything from an outside URL into the build.
