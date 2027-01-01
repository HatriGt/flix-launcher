# Changelog

All notable changes to Flix Launcher are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/).

## [1.0.32] - 2027-01-01

### Fixed
- On Fire TV Sticks, the Home button opens Flix instead of Amazon's home screen.

## [1.0.31] - 2027-01-01

### Added
- Profiles show their Nuvio picture. The picture you chose in Flix still wins, and the picker has the Nuvio picture as its first tile.

### Changed
- Catalogue rows wait up to 30 seconds for a slow add-on instead of 10.
- A row that didn't load says so in Addons & rows.

### Fixed
- Catalogues with a space in their ID now load.
- Rows for catalogues an add-on no longer lists are removed at the next Nuvio sync.

## [1.0.30] - 2026-12-28

### Added
- The TV tab reads M3U playlists from Nuvio+IPTV, not only Xtream logins.
- When the TV tab stays empty, it says why: no synced playlist, a Stalker portal (not readable yet), or a playlist that didn't load.

### Fixed
- Channels no longer wait for the public logo list to download; logos fill in when it arrives.

## [1.0.29] - 2026-12-28

### Fixed
- Forks that only take `stremio://` links, such as Nuviofy, now open the film or show you pick.
- With five or more Nuvio profiles, every face fits on screen and can be selected.
- If the Home switch in Accessibility won't stay on (some Android 13+ TVs), Flix now shows the one-time fix.

## [1.0.28] - 2026-12-28

### Fixed
- Scrolling in the Apps tab no longer jumps or overshoots: the grid was scrolling inside itself while the page also scrolled.
- Down from the apps row on the Apps tab goes into the grid, instead of losing the highlight on a hidden movie row.
- Up and Down in the grid move one line at a time and stop at the last line.
- Lines scrolled past are cut off below the menu instead of fading over it.

## [1.0.27] - 2026-12-13

### Fixed
- The home screen no longer freezes for about a second when moving from the movie rows back up to the apps with a video wallpaper.
- Up from the first movie row goes to your first app, not whichever app sits above the card.
- The wallpaper video's play, pause and stop no longer run on the main thread.

## [1.0.26] - 2026-12-13

### Changed
- Settings › Movies & shows › "Nuvio app" is now called "Nuvio variant or fork"
- No icons in boxes anywhere in Settings: the Nuvio account page (Switch profile, Sign out and the Nuvio logo) and the row numbers in Addons & rows are plain now
- Every film wallpaper has its own thumbnail in the wallpaper list, from a well-known film in that category

## [1.0.25] - 2026-12-13

### Added
- Nuvio forks: Flix finds Nuvio forks installed on the TV and lets you choose which one opens titles (during setup, in Settings › Nuvio app, and a notice on Home when one is installed or removed)
- After switching profile in Flix, a reminder to pick the same profile in Nuvio so your progress saves there

### Changed
- Every pop-up now has the same look as Settings (same background, rows and buttons), replacing Android's stock dialogs
- Settings icons no longer sit on boxes; the Nuvio app picker is smaller and shows each app's logo, version and package id
- The row Top 10 is ranked from no longer repeats those ten titles
- Restoring a backup asks with Cancel selected, so pressing OK by habit doesn't replace your settings

### Fixed
- Video wallpapers often showed nothing: Apple's aerial videos stopped loading after Apple moved them to https, and the Apple video list had been renamed
- Titles now open in Nuvio forks, not only in the official app
- Continue watching finds titles from the Nuvio profile's own addons too
- Move left/right in favourites skips apps that aren't installed (#4)

## [1.0.24] - 2026-11-25

### Fixed
- The All apps row no longer comes back after visiting the TV tab when it is switched off in Settings
- Lower memory use over time on small TVs: the TV tab no longer keeps old copies of itself (and their guide updates) running after Android rebuilds the home screen
- Signing out of Nuvio now clears the TV tab's channels and IPTV login, so the next account never sees the previous one's channels
- Live previews keep working when a channel list fails to download after the IPTV provider changes
- Restoring a backup no longer copies the Home button service state from the other TV
- Two update checks can no longer download at the same time and break the update file

## [1.0.23] - 2026-11-07

### Changed
- More channel logos blend into their tiles: logos whose coloured box sits inside a see-through margin (like Polimer News) now also get a tile in their own colour with soft edges

## [1.0.22] - 2026-11-07

### Changed
- TV tab is more compact: the channel details take less room, so Recently watched and your first channel group (names included) both fit on the first screen without scrolling
- Channel logos blend into their tiles: a logo printed on a solid box (like a black or blue square) now gets a tile in the same colour with its edges faded softly, instead of looking cut out

## [1.0.21] - 2026-11-07

### Changed
- TV tab: the empty space where the apps dock used to be is gone. The channel playing, Recently watched and your channel groups now start right under the top bar, so more channels fit on the first screen

### Fixed
- A false "The Home button isn't going to Flix" warning could appear just after an update while Home was actually working. Flix now waits a minute after an update before warning, and the warning clears by itself once Home works

## [1.0.20] - 2026-11-07

### Fixed
- After Flix updated itself, the Home button could go to the Google TV home screen until the TV restarted. Flix now reconnects its Home button reliably after every update
- Updates asked "Install?" on screen instead of installing quietly. From this version on, Flix updates itself without asking
- The TV tab showed "turn on Setup Sync" and waited every time Flix started fresh. Channels now sync in the background whenever home opens (at most every 30 minutes), so the tab is ready, with what's on now, before you open it; it also keeps working when the sync service is slow or offline
- Holding an arrow during a slow moment could jump several cards at once. Late key repeats are now dropped, so one press moves one card

## [1.0.19] - 2026-11-06

### Added
- **TV tab** for Nuvio+IPTV users: your live channels, right in Flix
  - Recently watched first, then the channel groups you keep visible in Nuvio+IPTV
  - Each channel shows its logo and what's on now; logos are fetched once and kept
  - Rest on a channel and it plays full screen behind the page, muted, like a trailer; OK watches it in Nuvio+IPTV
  - Hold OK to hide a channel
  - Read through Nuvio+IPTV's Setup Sync with your Nuvio sign-in; the tab appears only when Nuvio+IPTV is installed
- A Live TV step in setup that finds your channels

### Changed
- The apps dock is hidden on the TV tab

## [1.0.18] - 2026-11-06

### Fixed
- Some films stayed as a narrow portrait poster on a dark card when focused: when a title's wide artwork is missing, the poster now fills the card

## [1.0.17] - 2026-11-06

### Fixed
- Rows below the first screen (for example Telugu Movies and everything after it) showed their title but never loaded, on home screens with a video wallpaper or the featured banner running

## [1.0.16] - 2026-11-06

### Added
- **New first-run setup**: connect Nuvio, pick your profile picture, choose your rows, **choose the apps in your top row**, and set up the Home button, each with its own illustration
- **A look round the home screen** after setup: the real screen dims and each part lights up in turn with a short line about it
- **Themed backup and restore**: the backup list and the restore confirmation now match Flix; backups include profile pictures
- New film wallpapers by genre (blockbusters, sci-fi, action, animation, fantasy, horror) and an Open movies video wall

### Changed
- **Half the download size** (1 MB, down from 2.2 MB)
- **Smoother scrolling**: poster cards are drawn once and moved, and rows far off-screen stop drawing; about a fifth fewer dropped frames
- **Faster start**: rows below the first screen fill in while the TV is idle
- **Storage stays small by itself**: images, trailer data and old files are trimmed automatically every few hours
- Game trailers now play straight away from a fixed list of well-known games
- Profiles without a chosen picture show the same default portrait

### Fixed
- A crash in the image cache cleanup
- Google TV wasn't recognised during setup, so it showed the wrong Home-button steps
- A false "Home button isn't going to Flix" warning right after setup
- "1 addons" in Settings

## [1.0.15] - 2026-11-06

### Added
- **New wallpapers**: wildlife, beaches, winter, deserts, flowers, night and castles photos; sci-fi and gaming art; film backdrops by genre (blockbusters, sci-fi, action, animation, fantasy, horror)
- **New video walls**: underwater, beaches, wildlife, snow, deserts, night sky, fireplace, calm, art, deep space (Hubble and Webb), game trailers and open movies (Sintel, Tears of Steel, Elephants Dream)
- **Profile pictures**: pick a cartoon face for each profile in Settings → Movies & shows; "Who's watching" shows them big and round

### Changed
- Smoother movement from tile to tile, and a soft click when moving between rows
- Titles without a poster get a film-style cover instead of a plain box
- A new, more premium update badge in the apps bar

### Fixed
- Down from the apps row now lands on the first tile of the next row
- The selected theme's highlight is no longer cut off in Settings

## [1.0.14] - 2026-11-03

### Changed
- **Continue watching shows at once**: after a reboot, or when Android had closed Flix, the row appears straight away from last time and refreshes from Nuvio in the background. It also stays on screen when the TV is offline

## [1.0.13] - 2026-11-03

### Added
- **Home button setup fits your TV**: on plain Android TV (Mi Box, Shield) Flix offers to become the default home app; on Google TV it opens Accessibility as before
- When Android blocks Flix's Home switch (seen on some Android 13+ boxes), Flix explains why and shows the one-time fix instead of a switch that keeps turning off
- **Settings → Home screen → Home button** shows whether Home reaches Flix, and fixes it
- **Settings → About → Report a problem**: scan a code with your phone to open a bug report already filled in with your TV, Flix version and recent errors

## [1.0.12] - 2026-11-03

### Fixed
- **Weather works again**: when wttr.in is down, Flix now uses Open-Meteo, for both your typed city and automatic location
- Trailers play in better quality and are less cropped, without YouTube's "More videos" text on high-density TVs
- No more "Home button isn't going to Flix" warning when Flix is already your default home app
- Continue watching follows Nuvio more closely: finished at 90%, Up next from your watched history, and no 30-day cut-off

### Added
- Option to hide the Movies and Shows tabs (Settings → Movies & shows → Look)
- Option to hide the rating on posters, for addons whose posters already show one

## [1.0.11] - 2026-11-01

### Fixed
- App icons showed as plain squares on some TVs (reported on NVIDIA Shield Pro): tiles now cut their own circle or rounded shape
- Flix could crash with the Wide banner icon shape when an app had no banner
- The All apps tile no longer stretches in Wide banner mode

### Added
- Any Nuvio fork is recognised automatically, whatever its app name

## [1.0.10] - 2026-10-30

### Changed
- Home opens on your apps again by default. To land on Resume instead, choose "What you were watching" in Settings → Home screen → Home opens on

## [1.0.9] - 2026-10-30

### Changed
- Home opens on what you were watching: pressing Home selects Resume on your latest Continue watching title, so one OK starts it. With nothing to resume, Home goes to your apps as before
- New setting, Home screen → Home opens on: "What you were watching" or "Your apps"
- Setup and settings are reworded around watching

## [1.0.8] - 2026-10-30

### Added
- Update ready: when a new version has downloaded, a glowing pill appears next to the quick buttons on the home screen; OK installs it
- Settings shows an Install card at the top while an update is ready

## [1.0.7] - 2026-10-30

### Fixed
- After an update the Home button could go to the stock launcher, because Android left Flix's Home service marked as crashed. Flix now checks it again shortly after every update and turns it back on

## [1.0.6] - 2026-10-30

### Added
- Works with the NuvioPlusIPTV fork (com.nuvio.livetv): resume, Continue watching, search and posters open in it

## [1.0.5] - 2026-10-30

### Added
- Weather city (Settings → Clock & weather): type your city when the automatic location is wrong; leave it empty to go back to automatic

### Fixed
- The TV no longer shows Android's update confirmation over the idle screen: idle updates install only when they need no confirmation

## [1.0.4] - 2026-10-30

### Changed
- New Netflix-style search (the home screen's 🔍): an on-screen keyboard driven by the remote on the left, results on the right that fill in as each addon answers. It searches your own addons first, then Cinemeta, and opens on titles recommended from your rows
- Library search (All apps) also searches your addons

### Fixed
- Posters whose image link is broken show a cover with the title's name instead of a blank card

## [1.0.3] - 2026-10-30

### Added
- Resume from the carousel: your latest Continue watching title leads it, with "Resume S2 E5 · 23 min left"
- Up next: a finished episode is replaced in Continue watching by the next one that has aired
- Voice search: the mic button in search, or hold OK on the Search button, finds films, shows and apps by voice
- Switch Nuvio profile from the avatar at the start of the top menu
- Updates itself from GitHub releases: downloaded in the background, installed when the TV is idle, or from Settings → About
- First-run setup: connect Nuvio, choose rows, make Home open Flix
- Themes: Cinema, Glass, Midnight and Minimal (Settings → Home screen)

### Fixed
- After a crash the Home button comes back to Flix within seconds instead of 30 minutes, and a banner offers the fix if it doesn't

## [1.0.2] - 2026-10-30

### Important
- Releases are now signed with a proper release key. 1.0.0 was signed with a debug key, so **uninstall 1.0.0 once** before installing 1.0.2. Later updates install over it normally.

### Added
- OK on a film (or a Continue watching episode) opens Nuvio's stream list directly

### Fixed
- Works with the Play Store version of Nuvio (com.nuvio.app), which showed "Install Nuvio"
- Crash when opening a title in Nuvio
- Left/Right at the end of the apps row, top menu or carousel buttons no longer jumps to another row
- Tiles no longer keep the poster shape for a few seconds while moving along a row
- Release builds can no longer be signed with the debug key by accident

## [1.0.1] - 2026-10-27

### Added
- Back up and restore all settings, favourites and addon rows (Settings → About)

### Fixed
- Phone remote now needs the code from the TV's QR link, accepts changes only as form posts, and limits connections
- Home key service no longer touches other apps' accessibility services, and stays off when you turn it off
- Trailers no longer stop or swap when moving quickly between titles; trailer ids from addons are validated
- Poster cards no longer pick up another row's details or size; clicked posters spring back
- Background video and photos stop fully when you leave the home screen
- Cached files are saved safely and downloads have size limits
- Nuvio: a rejected sign-in now shows as signed out; tokens are stored encrypted
- Plain-HTTP traffic is limited to Apple's aerial video server; addons must use https

## [1.0.0] - 2026-10-27

First public release.

### Added
- Favourites row and an apps grid on the home screen itself
- Film and show rows from Stremio-compatible addons, with Top 10, genre filter and a featured carousel (can be switched off)
- Continue watching from a Nuvio account, with progress on each card and on the selected card
- Trailers behind the selected title, with start delay and sound options
- About 270 aerial video backgrounds in five categories, and photo backgrounds from the Bing archive
- Clock, greeting, date, sunrise/sunset arc, weather and 3-day forecast
- Searchable settings
- Home key handling for Google TV

### Performance
- Icons redrawn once into GPU bitmaps: about 54 MB of memory on a 2 GB TV
- Favourite apps appear before the rest of the app list is drawn

[1.0.32]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.32
[1.0.31]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.31
[1.0.30]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.30
[1.0.29]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.29
[1.0.28]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.28
[1.0.1]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.1
[1.0.0]: https://github.com/HatriGt/flix-launcher/releases/tag/v1.0.0
