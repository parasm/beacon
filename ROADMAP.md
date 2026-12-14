# Beacon roadmap

Beacon is a personal IPTV player for Android TV / Google TV boxes (built for the onn. stick),
in the spirit of TiviMate with an Apple TV-style interface. Xtream Codes logins only, for now.

## Where it stands (v0.2.0)

Working, and checked in the Android TV emulator against a real provider (834 categories,
55,797 channels):

- **Look**: tvOS-style dark backdrop, pill tab bar (Live TV / Movies / Series / Settings),
  glass sidebar, logo cards, white lift-on-focus.
- **Live TV**: regions (provider categories folded by prefix: "US| ...", "UK| ..."), categories,
  channel cards with the provider's divider rows as section titles, now / next with a progress
  bar for the focused channel, Favorites (hold OK), Recent, search across every channel.
- **Player**: Up / Down zaps, OK shows the channel banner (now, next, clock), Left opens a
  channel list over the picture. MPEG-TS first with automatic fallback to HLS on an error or
  when no picture arrives within 8 seconds, then reconnects.
- **Plumbing**: streaming JSON parsing (a 19 MB channel list never sits in memory as text),
  12-hour on-disk cache of the provider's lists, only formats the account allows are requested,
  the app reopens in the category you left.
- Movies and Series browse and play (carried over from v0.1, restyled, not the focus yet).

Not done yet: nothing has been run on the real onn. stick. Emulator only.

## Next up: make live TV solid on the real device

1. **Install on the onn. stick and soak-test** (`.\install.ps1 <tv-ip>`): decoder behaviour,
   remote key codes, memory on a 1-2 GB device, channel-change speed, overscan.
2. **Player tuning from that test**: buffer sizes for live (ExoPlayer `LoadControl`), a
   "last channel" key, audio-track and subtitle pickers, aspect-ratio toggle. In the emulator
   some channels only produced a picture over HLS (after the 8-second fallback); if the stick
   does the same, remember the working format per channel so the wait happens once.
3. **Sleep / stream hygiene**: the account allows one connection, so release the stream
   promptly on Home / standby and never hold two at once.
4. **Sorting and hiding inside a region**: hide single categories, pin favourites to the top,
   reorder favourites.

## Guide (EPG)

5. **Full guide download**: fetch `xmltv.php` in the background, parse it as a stream, and keep
   it in a local database. Today each channel's now / next is one small request on demand,
   which is fine for a banner but cannot power a grid.
6. **Now-playing on every card and list row**, once the guide is local.
7. **Grid guide** (channels down, time across) with jump-to-now and day paging.
8. **Programme details and reminders.**

## Catalogue infrastructure (ideas taken from IPTVnator)

IPTVnator keeps everything in SQLite: `playlists`, `categories` (with a `hidden` flag),
`content`, plus user-owned `favorites`, `recently_viewed` and `playback_positions` keyed by
playlist + type + provider id, so a refresh never loses them.

9. **Move from JSON files + SharedPreferences to Room (SQLite)** with that shape. This unlocks
   instant global search, the guide tables above, and safe refreshes.
10. **Background refresh** of lists and guide (WorkManager), with a "last updated" line and a
    refresh progress indicator instead of a blocking load.
11. **More than one provider**, and **M3U playlist** sources alongside Xtream.
12. **Backup / restore** of favourites, hidden regions and settings to a file.

## TiviMate-class features

13. **Catch-up / timeshift** for channels the provider archives (1,101 of this provider's
    channels advertise it via `tv_archive`).
14. **Recording** to USB or network storage.
15. **Multi-view / picture-in-picture** (needs a provider that allows more than one connection).
16. **Parental lock** on regions and categories.
17. **Android TV home-screen integration**: "Continue watching" row and channel shortcuts.
18. **Movies and Series polish**: detail pages with plot / cast / rating, continue-watching,
    next-episode, artwork from TMDB.

## Polish

19. Bundled typeface and proper icons in place of text labels and glyphs.
20. App icon and launcher banner redrawn to match the new look (still the v0.1 amber ones).
21. Custom on-screen keyboard for search, so the system keyboard does not cover the results.
22. Blurred programme artwork behind the Live TV screen.
23. Upgrade Compose (the app works around a `focusRestorer` crash in Compose UI 1.7 with its
    own focus memory in `ui/Common.kt`).

## Working on it

- Build: `.\build.ps1 -Test` (toolchain lives in `C:\Users\paras\android-toolchain`).
- Install: `.\install.ps1 <tv-ip>` after enabling USB debugging on the box.
- Login for personal builds: `iptv.properties` (git-ignored, baked into the APK).
- Player troubleshooting: `adb logcat -s EventLogger` prints playback states and errors.
- Offline testing: `java tools/MockXtream.java` serves a fake provider on port 8765.
