<div align="center">

# MeeTube TV Changelog

Every MeeTube TV release, newest first. The phone app has its own changelog in [MeeTube](https://github.com/yashoncode/meetube/blob/main/CHANGELOG.md).

</div>


| Version | Released | Highlights |
| :-- | :-- | :-- |
| [**2.1.0**](#210) | 2026-12-19 | MeeTune, music in its own player, and MeeTune TV on its own |
| [**2.0.7**](#207) | 2026-12-18 | Two builds, a top bar that slides away, videos that load again |
| [**2.0.6**](#206) | 2026-12-17 | Sound right after a seek, the theme kept, new videos on coming back |
| [**2.0.5**](#205) | 2026-12-17 | Legacy mode: the 1.x app is back inside, one click away |
| [**2.0.3**](#203) | 2026-12-17 | Playlists without signing in, live streams fixed, casting from the phone back |
| [**2.0.2**](#202) | 2026-12-16 | A mini player, zoom, smoother scrolling, MeeTube look by default |
| [**2.0.0**](#200) | 2026-12-12 | A new app: themes, a floating sidebar, faster everywhere |
| [**1.1.7**](#117) | 2026-12-08 | An equalizer, quicker Shorts, smoother scrolling, a spinner picker |
| [**1.1.5**](#115) | 2026-11-29 | A sidebar icon rail, search filters with Shorts, live streams fixed |
| [**1.1.2**](#112) | 2026-11-21 | Videos start twice as fast, a foldable Subscriptions list, Arabic fixed |
| [**1.1.1**](#111) | 2026-11-14 | Its own home on GitHub, the player's clock lines up with the title |
| [**1.1.0**](#110) | 2026-11-13 | Videos open almost at once, glowing focus, AV1, lighter on memory |
| [**1.0.0**](#100) | 2026-11-05 | First stable: in-app updates, Shorts player, faster starts |
| [**0.0.1** Beta](#001-beta) | 2026-11-03 | First beta |


## 2.1.0

> **MeeTune, music on the big screen**<br>
> 📅 2026-12-19 · closes #42, #43, #45

<img src="https://raw.githubusercontent.com/yashoncode/meetube-tv/main/.github/assets/meetube/tune_showcase.webp" width="100%" alt="MeeTune, music in five cards: Now playing, Search, Discover, Party, Lyrics">

### New

- **MeeTune**, music in a player of its own: synced lyrics, Discover with a weekly mix and new releases from your artists, song radios, your playlists and liked songs, and a Party where friends scan a code and add songs from their phones. It is an optional download from the logo menu, right under Legacy mode, and from Legacy's account menu. It uses your MeeTube account and MeeTube's three themes, and the screen dims the same way.
- **MeeTune TV**, the same music app on its own, for TVs that only want music: Downloader code **2411970**. It signs in with a TV code.
- Legacy has Update MeeTune in the account menu.
- Trending is in the sidebar, with YouTube's charts for your country (#45).
- The quality list shows each quality's codec and bitrate, and a new setting puts the time the video ends under the player's clock (#42).
- Legacy: subscribe next to the channel in the player, the channel on its own line under thumbnails (the old look is in Settings), Settings in Polish, and SmartTube 32.99 underneath.
- The search glow can be turned off.

### Fixed

- The home screen logo changes when you leave the app with Back, not only with Home (#43).
- Only one keyboard shows when the TV's own keyboard is on.
- Glass icons fill the whole button.

## 2.0.7

> **Two builds, a top bar that slides away**<br>
> 📅 2026-12-18 · closes #37, #38, #40, #41

### New

- Two builds of each version: **Standard**, small, for every TV, and **with_legacy**, with Legacy mode inside. Either one installs over the other and keeps your sign-in and settings.
- Settings, About, Update asks which build you want, and on Standard the logo menu has Get Legacy mode.
- The search bar, the categories and the clock slide away as you scroll down the rows, and come back on the first row. Scrolling is smoother with them out of the way.
- The player's quality tag names the audio too: AAC, Opus, 5.1, Dolby Digital.

### Fixed

- Videos load again by themselves when YouTube keeps failing on a connection that works, no need to restart the app.
- History and Liked videos show what you just watched or liked.
- The screen can sleep again when no video is playing.


## 2.0.6

> **Sound right after a seek, the theme kept**<br>
> 📅 2026-12-17 · closes #34, #36

### Fixed

- Sound comes back right away after a seek, together with the picture.
- The theme you pick stays after the app restarts, instead of showing as none.
- New videos show when you come back to the app, no need to close it.

### Changed

- Polish for the skip notice on the player and the rest of Settings.


## 2.0.5

> **Legacy mode**<br>
> 📅 2026-12-17 · closes #19, #23, #30, #31, #32

### New

- Legacy mode: the 1.x app, brought up to date, is inside MeeTube TV. Press the logo or your profile picture and pick Legacy mode, right below Edit sidebar. In Legacy mode, Normal mode in the account list brings you back. Each mode keeps its own settings and accounts.
- Settings can be saved to a file and restored.
- Voice search inside a video, and it can be put on any button.

### Changed

- Background audio keeps playing when another app opens.
- Shorts use a size old TVs can play.


## 2.0.3

> **Playlists without signing in, live streams and casting fixed**<br>
> 📅 2026-12-17

### New

- Without signing in: Subscribe to channels, Save videos to Watch later or to playlists of your own, all kept on the TV. Subscriptions, Library, Watch later and Playlists show them, and hold OK on a video to save it.
- Jump length in Settings: how far Left and Right jump in a video, from 5 to 60 seconds.
- A new subtitle style: Sentence by sentence.
- New languages: Hebrew, Urdu, Persian, Hindi, Bengali and Thai.

### Changed

- Each row on Home has more videos.
- The News chip and the clock's date are in the app's language.

### Faster

- Videos start faster when signed in.

### Fixed

- Live streams that would not play, church and parish streams among them, play again.
- Casting from the phone works again: the TV shows its code to connect.
- Font, icons and the floating sidebar stay as you set them on Home.
- The preview of a focused video sits in the right place on 4K TVs.


## 2.0.2

> **A mini player, zoom and smoother scrolling**<br>
> 📅 2026-12-16 · closes #14, #15, #16, #17, #18, #23, #27, #28, #29, #30

### New

- A mini player: the button next to Settings in the player keeps the video playing in a corner while you browse. Play brings it back to the whole screen and Stop closes it. Settings, Previews, Mini player can open it with Back too, or hide the button.
- Zoom in the player's settings: fit, fill, stretch or zoom in.
- Background audio keeps a video's sound going after Home.
- Playback speed from 0.25x to 4x, kept per channel or per video.
- Live chat as flying comments (danmaku), and opacity for the chat's bubbles, panel or strip.
- Subtitle colour and background in Language & subtitles.
- 12 hour time, and the time left in the progress bar.
- MeeTube rows and cards on the Android TV home screen.
- Any remote button can be a shortcut, gamepad A and B work as OK and Back, and the voice assist key opens voice search.
- Add playlists and channels to the sidebar from the hold OK menu. Edit sidebar deletes them and scrolls when the list is long, and the pins from 1.x come back.
- Hold OK on a video to play its whole row from there, and OK on Home in the sidebar refreshes it.
- Typing with a USB keyboard on Search and Settings.
- Support MeeTube in Settings, About, with the donation codes.
- New languages: Arabic, read right to left, and Chinese in three scripts.

### Changed

- The MeeTube look is the default theme.
- The focused card's colour panel is the same height on every card, its ring runs straight into it, and the ring pops as the focus lands.
- Subscriptions puts channels with new videos first, and its channel search is back.
- The clock over a video shows only with the player's controls.

### Faster

- Smoother scrolling on Home and every row.
- The app starts faster.

### Fixed

- AV1 plays on older LG TVs, and playback is steadier.
- The picture fills the screen again after picture in picture is expanded.
- The theme stays after a restart.

### ✅ Issues resolved

| Issue | What changed |
| :-- | :-- |
| [#14](https://github.com/yashoncode/meetube-tv/issues/14) | Subscriptions puts channels with new videos first |
| [#15](https://github.com/yashoncode/meetube-tv/issues/15) | Zoom: fit, fill, stretch or zoom in |
| [#16](https://github.com/yashoncode/meetube-tv/issues/16) | Zoom in the player's settings |
| [#17](https://github.com/yashoncode/meetube-tv/issues/17) | Gamepad A and B work as OK and Back |
| [#18](https://github.com/yashoncode/meetube-tv/issues/18) | Subtitle colour and background |
| [#23](https://github.com/yashoncode/meetube-tv/issues/23) | The picture fills the screen after picture in picture is expanded |
| [#27](https://github.com/yashoncode/meetube-tv/issues/27) | Background audio after Home |
| [#30](https://github.com/yashoncode/meetube-tv/issues/30) | The theme stays after a restart |
| [#28](https://github.com/yashoncode/meetube-tv/issues/28) | Simplified Chinese |
| [#29](https://github.com/yashoncode/meetube-tv/issues/29) | Live chat as flying comments |

## 2.0.0

> **A new app**<br>
> 📅 2026-12-12

MeeTube TV is rebuilt from the ground up. Your account comes over from the old version by itself, no new code to enter, and updates come from inside the app (Settings, About, Update).

### New

- A new look with themes, fonts, backgrounds and a clock in your own style.
- The MeeTube theme follows the video in focus: the page and the card take its colours.
- A floating glass sidebar on every screen, with History, Watch later and Playlists of their own after Library.
- Gaming, Music and Sports moved from the sidebar to the pills on top of Home.
- Search opens with a coloured glow round the screen, and its keyboard has a microphone key for voice search.
- SponsorBlock asks before skipping again: a notice shows while a part plays and OK skips it. Settings, SponsorBlock, When a part comes switches it to skip at once.
- The logo gets a ring in Google's colours when it has focus.
- Shorts fill the screen top to bottom, with an Auto scroll option in the Shorts menu.
- An equalizer and spatial sound, picture in picture, and YouTube links from other apps open here.
- H.264 by default on 1080p or smaller screens, and the screen stays on and dims when idle.

### Changed

- Library shows its rows without the coloured category cards on top.
- One APK for every TV and box.

## 1.1.7

> **Sound and speed**<br>
> 📅 2026-12-08 · closes #11, #12

### New

- An equalizer and spatial sound in the player, with an equalizer button next to dislike.
- Pick the loading spinner in Settings, Main UI: eight styles, with Frosted cookie as the new default.
- A Settings switch turns off the glow effects.
- New language: Belarusian.

### Faster

- Shorts: the next short is set up while the one before it plays, so pressing down starts it in well under a second.
- The Shorts page fills in at once instead of waiting several seconds for more of your shorts.
- Smoother scrolling on Home and every grid: the row fades are drawn by the GPU, new rows no longer stall, and thumbnails scrolled back into view show at once.
- Videos start faster: the signature solver stays loaded between videos and the TV sign-in token is kept between launches.

### Fixed

- Search suggests words while you type again, and a Settings switch hides them.
- Live streams stall and drop out less.
- A short hiccup no longer reloads the video: the automatic fix waits until a video has played for a minute and never runs while it is paused.
- The screensaver dims the screen while a muted card preview plays.
- The sidebar's glass fits its labels again, and focused cards in grids no longer cover the row below.

### ✅ Issues resolved

| Issue | What changed |
| :-- | :-- |
| [#11](https://github.com/yashoncode/meetube-tv/issues/11) | A Settings switch turns off the glow effects |
| [#12](https://github.com/yashoncode/meetube-tv/issues/12) | Search suggestions show again while you type, with a switch to hide them |

## 1.1.5

> **A new sidebar**<br>
> 📅 2026-11-29 · closes #8, #10

### New

- The closed sidebar stays on screen as a rounded rail of icons, and opening or closing it slides the rows across as one piece. Settings has a switch to hide the rail so the rows get the whole width.
- The top buttons, the Home chips and the clock share one bar, with the clock in a glass pill. Settings can show the app icon next to it.
- Search: filter pills above the results for All, Videos, Shorts, Live, Channels, Playlists and Movies.
- Search: a frosted glass search field, mic and settings buttons, with the results right under the search bar.
- A row's More item is a glass button instead of an empty card.
- Cloudflare DNS in Settings, General.

### Changed

- Search no longer shows a row of suggested words while you type.
- Settings opens without the sidebar.
- A new UPI QR picture on the donation page.

### Faster

- Videos start a little faster.

### Fixed

- Live streams play again instead of showing only a still picture.
- Home chips no longer run under the clock in longer languages like Spanish.
- The latest playback fixes from SmartTube, up to its 32.85 (2026-11-28).

### ✅ Issues resolved

| Issue | What changed |
| :-- | :-- |
| [#8](https://github.com/yashoncode/meetube-tv/issues/8) | Cloudflare DNS in Settings, General |
| [#10](https://github.com/yashoncode/meetube-tv/issues/10) | Live streams play again instead of showing only a picture |

## 1.1.2

> **Quicker to play**<br>
> 📅 2026-11-21 · closes #1, #4, #5

### New

- Subscriptions: the channel list folds down to round avatars when you move into the videos, so the videos get the whole width, and opens again when you come back to it. Settings has a switch to keep it open.

### Faster

- Videos start about twice as fast from a card, and about three times as fast right after you open the app.

### Fixed

- The sign-in QR code opens Google's own sign-in page, so signing in works where youtube.com is blocked.
- Signing in with a code shows the code again.
- Arabic no longer breaks the sidebar, the top bar or the player's controls.
- Subscriptions: the focused channel is no longer cut off on its right, the list keeps clear of the open sidebar, and the top bar no longer covers the channel filter.
- The latest playback fixes from SmartTube, up to its 32.80 (2026-11-21).

### ✅ Issues resolved

| Issue | What changed |
| :-- | :-- |
| [#1](https://github.com/yashoncode/meetube-tv/issues/1) | Arabic no longer breaks the sidebar, the top bar or the player |
| [#4](https://github.com/yashoncode/meetube-tv/issues/4) | The Subscriptions channel list folds to avatars, with a switch to keep it open |
| [#5](https://github.com/yashoncode/meetube-tv/issues/5) | The sign-in QR code works where youtube.com is blocked |

## 1.1.1

> **Its own home**<br>
> 📅 2026-11-14

### Changed

- MeeTube TV has its own home now, [yashoncode/meetube-tv](https://github.com/yashoncode/meetube-tv): updates come from there, and Feedback, Releases and Source code open it.
- Home: bigger video cards set closer together, a bigger clock and category chips, chips in the order Home, Music, Sports, Gaming, News, Kids, LIVE.
- Card previews on Home are off by default (turn them back on in Settings).
- The player's controls are a little smaller (the seek bar keeps its size), with arrows showing when more buttons are hidden left or right.

### Fixed

- The player's clock lines up with the first line of the video title.
- The sidebar glass reaches the bottom of the screen.
- The category chips on Home no longer flicker.
- A focused Shorts card no longer runs into the row below it.

## 1.1.0

> **Faster and lighter**<br>
> 📅 2026-11-13

### New

- Videos open almost at once: half a second after you rest on a video card (Home, Search, Channel), MeeTube TV loads that video in the background, so OK only has to start the player. On a 1 GB TV a video now starts in about a second instead of three and a half.
- The focused card glows: a white ring around it and a lit title area, so you always see where you are.
- AV1 video on TVs that decode it in hardware: about 30% smaller than VP9 for the same picture, so videos start sooner and stall less. TVs on the old VP9 default move to AV1 once; a quality you pick later stays.
- SponsorBlock asks before skipping a segment instead of skipping on its own. Saved skips switch to asking once; a skip you pick after that stays.
- Home chips are one segmented track (pills in Settings), the heart sits beside the clock in the top bar, and videos start right after the sidebar.
- A simpler player: no panel behind the controls, and the quality is a pill under the clock.
- The mouse wheel scrolls like the D-pad.
- A new UPI QR code on the donation page.

### Faster and lighter

- About 50 MB less memory while a card preview or a video plays: the hidden browser that makes YouTube's security token closes as soon as the token is made.
- Card previews keep a small buffer of their own instead of the player's.
- Opens faster after an install or update: startup code is compiled ahead of time.

### Fixed

- No more stops with "PoToken attestation failed": while YouTube is still checking the token, the video keeps playing.
- Opening a link while the player closes no longer crashes the app.
- The clock pill on the signed-out Playlists and My videos pages no longer gets a second heart and an empty grey dot.
- The latest playback fixes from SmartTube, up to its 32.74 (2026-11-12): fewer retries on stream errors, live streams resume at the right position, empty rows are hidden, a crash fix on some Android 8 TVs (XGIMI), and new translations including Malay.

## 1.0.0

> **First stable**<br>
> 📅 2026-11-05

### New

- In-app updates: MeeTube TV finds its own new versions and installs them (About > Check for updates, or automatically). It reads only MeeTube TV releases, never the phone app's.
- Shorts: a Shorts player. The short plays in a rounded 9:16 card with its colours as ambient light on both sides, a progress line, and the title, channel and stats beside it. Up and down page through shorts, OK pauses.
- Shorts feed picked for your account: the Shorts tab and the next short after a row come from the Shorts on your Home, 16 at a time, loaded ahead while you watch. Signed out, it is the regular Shorts feed.
- Videos start sooner: playback begins once half a second is buffered and recovers from a stall at a second and a half. The video buffer is High by default (installs still on the old Medium move to High once).
- Cards: the focused video card is bigger, with wider gaps so it never covers the cards beside it. Settings cards keep their size and spacing, two rows as before.
- Home rows fade at both ends, starting at the card line, and the focused first card is never cut.
- Home: Kids, Sports, Live, Gaming, News and Music are glass pills at the top of Home. Home opens with focus on the first video.
- Subscriptions: channels are round avatars on glass pills, with an All item first for every channel's latest videos.
- Sidebar: a roomier floating glass panel; the focused item is a raised glass key that tilts in with a glint.
- Top bar: the clock, logo and buttons share one height, and an optional "Hey, name" greeting (User interface settings, off by default).
- Player: buttons in the order play, previous, channel, next, comments, like, dislike, repeat, quality, then the rest. Like and dislike counts sit on their buttons, and a switch turns off the glass outline on the controls.
- The glow ring spinner everywhere a spinner shows.
- About: Donation shows the international and India (UPI) QR codes side by side.

### Changed

- Settings: User interface drops colour schemes, the old channels look and a duplicate titles switch. Search and Subtitles are one page.


## 0.0.1 Beta

> **First beta**<br>
> 📅 2026-11-03

MeeTube TV brings MeeTube's glass design and its own tuning to Android TV and Google TV, and installs as its own app.

### New

- Home: a frosted glass sidebar that hugs its items, with a focus pill that glides between them and MeeTube icons for every section.
- Explore opens with a staggered slide.
- Cards: frosted rounded time pills, and Shorts show their length.
- Search: the screen's edges light up in Siri's colours when Search or voice search opens, and your words glow as you type.
- Player: a minimal glass look, with the title and channel at the top and quality and clock top right.
- One frosted panel at the bottom of the player: position and length, a white seek bar with a glowing knob, the time left, then one row of buttons.
- The buttons run play / pause, previous, next, comments, like, dislike and then the rest.
- Outlined like and dislike icons in the video description.
- Quicker control fades.

### Fixed

- Settings no longer spins forever.
- The suggestions row no longer peeks out under the player panel.

### Good to know

- This beta has no in-app updates: get new versions from Releases.
- Built on [SmartTube](https://github.com/yuliskov/SmartTube) by @yuliskov, as of 2026-11-03.
