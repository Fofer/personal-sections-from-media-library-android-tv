# Personal Sections from Media Library (Android TV)

<img src="docs/banner.png" width="320" alt="App banner">

> An unofficial, independent app that works with a Channels DVR Server. It was not made
> or endorsed by the Channels team, and it doesn't use their name or logo as its own.
> Channels and Channels DVR are the names of their owner's products.

A small, read-only Android TV app that works with your own Channels DVR Server. It shows one or more of your server's
Personal Sections, row by row, with big posters that are easy to use with a remote,
and plays titles from your server.

It reads from the server with GET requests. The one thing it ever writes is watch progress,
and only in the "Shared with Channels" Resume progress mode: where a title was stopped and
whether it was finished, so the Channels apps pick up from the same spot. "This TV only"
mode never writes anything. Hiding titles never changes the server.

Channels already shows Personal Sections in its Apple TV and iOS apps. This app brings them to
Android TV and Google TV, where the Channels app doesn't show them yet.

It may also suit a Meta Quest headset, which runs sideloaded Android apps, if you want a simple
way to watch your own media without the full Channels app. It hasn't been tested on a Quest yet:
sideloading there needs developer mode, the app is built for a TV remote rather than Quest
controllers, and sideloaded apps appear under Unknown Sources in the Quest library.

## Setting it up on another TV

You need: a Google TV or Android TV (Android 8 or newer), a Mac or PC with `adb`
(Android platform tools), and the `MediaLibrary-PersonalSection.apk` file.

1. **Tailscale on the TV.** Install Tailscale from the Play Store on the TV and sign in
   to the tailnet your Channels server is on. Skip this if the TV is on the same home
   network as the server.
2. **Turn on Developer options.** Settings > System > About, then press OK on
   "Android TV OS build" seven times.
3. **Turn on Wireless debugging.** Settings > System > Developer options > Wireless
   debugging > On. Choose "Pair device with pairing code". The screen shows an
   address:port and a six-digit code.
4. **Install from the computer** (the TV must be reachable from it):
   ```
   adb pair TV_IP:PAIR_PORT CODE
   adb connect TV_IP:CONNECT_PORT
   adb -s TV_IP:CONNECT_PORT install -r MediaLibrary-PersonalSection.apk
   ```
   The connect port is the one on the main Wireless debugging screen, not the pairing
   screen. It changes whenever Wireless debugging is turned off and on.
   Wireless debugging needs Android 11 or newer. On an older TV, turn on USB or network
   debugging instead and use `adb connect TV_IP:5555`.
5. **Open "Personal Sections from Media Library"** from the TV's apps row.
6. **Type the server address**, for example its Tailscale IP like `100.x.y.z` or a home
   IP like `192.168.1.10`. Port 8089 is added if you leave it off. Press **Find sections**.
7. **Tick the sections** to show (as many as you like), then press **Continue**. To change them later, go to the
   **Options** row at the bottom and choose **Settings**. Settings also has
   **Poster size** (Small, Medium, Large). Small is the default.

### Optional: set it up from the computer instead

This saves typing on the TV. It opens the app on the TV with the address and sections set:
```
adb -s TV_IP:CONNECT_PORT shell am start -n com.fofer.personalsections/.MainActivity \
  --es server http://SERVER_IP:8089 --es section SECTION_ID
```
The section ID is the number in the Personal Section's settings on the Channels server.
For more than one section, separate the IDs with commas, for example `--es section 27,28`.

## Settings

Open **Settings** from the **Options** row at the bottom of the home screen.
- **Poster size:** Small (default), Medium (35% larger) or Large (35% larger again). The home screen redraws
  at the new size when you go back.
- **Episode order:** Oldest first (default) or Newest first. Each show's episode screen
  also has an order button at the top left (press Up from the first row); flipping it
  there is remembered for that show only.
- **Text size:** Small, Medium (default) or Large. The screen redraws right away. Medium is
  smaller than earlier builds, so the detail page fits.
- **Resume progress:** where "Resume from", Continue Watching, Unwatched and In progress get
  their answers.
  - **Shared with Channels** (default): reads the server's playback position and watched
    state, so it matches the Channels apps. What's watched on this TV is kept on the TV and
    sent back to the server too (see below).
  - **This TV only:** the server's saved positions and watched marks are ignored. This TV keeps
    its own, so another viewer's progress never shows up here. Nothing is written to the server.
- **Captions always on:** every video starts with captions on, unless captions were turned off
  in the player for that title or show (see Captions below).
- **Caption size:** Small (default), Medium or Large.
- **Play next episode automatically** (on by default).
- **Hide watched titles:** watched movies, episodes and videos leave home, See all and Search.
  Inside a show, watched episodes stay listed so the show can be rewatched. The exception:
  titles marked **Always show** stay on screen even when watched (see Hiding titles). Settings
  says so under the option.
- **Card titles:** "Scroll long titles when highlighted" (off by default). A title too long
  for its card, like an episode with its guests' names, scrolls sideways while the card is
  highlighted.
- **Home rows:** Continue Watching, Just Added and Favorites, each can be turned off (all on by
  default) for a home screen with just your movies, shows and videos.
- **Just Added keeps:** how long a title stays on the Just Added row after it's added to the
  section: 3, 7, 14 (default) or 30 days.
- **Title page:** which lines show under the picture: **Date added to section**, **Date added
  to library** and **Last watched** (all on by default).
- **Hidden titles:** lists every hidden title, with an **Unhide** button on each (see below).
- **Server address:** type a new address and press **Find sections**.
- **Sections:** tick as many as you like (at least one). Each tick is saved right away, and home reloads from the
  server when you go back. With one section, home is titled with its name; with more than
  one, it's titled "Selected Personal Sections" and each row starts with its section's name.

## What it does

- Reads `GET /dvr/custom_sections` and lists each section by name and icon.
- Shows movies, TV shows and videos only. Button rows (that open other apps), live TV
  channel rows (`channel_collection`) and other rows that aren't video are left out.
  Settings hides a section with no video rows and notes how many rows a mixed section
  leaves out, for example "2 button rows, 1 live TV channel row not shown".
- Shows every ticked section on home, in the order the server lists them. All rows load
  at the same time, off the main thread, and each row fills in as soon as its own list
  arrives. Rows that use the same list share one request and one parse.
- A `video_group` row for an online playlist (`videos-online://...`) is left off the screen
  and makes no request: the server's API has no entries for those.
- Video group rows write what they tried to logcat, tag `PersonalSections`.
- Every time the app opens or comes back to the front, it shows the copy saved on the
  TV right away, then checks the server for new titles and updates the rows that changed.
  This happens every time the app is opened or comes back to the front, so new titles show
  without pressing Refresh. Refresh (under Options) checks again on demand, and its arrows
  spin while it does.
- Row types it shows:
  - `movies`, `shows`, `episodes` from `/api/v1/{type}`
  - `videos` from `/api/v1/videos`, filtered by the row's rules (labels may be a list or a
    comma-separated string; matching ignores case; any listed label counts). If the row
    filters by labels and no video in the list has any, each video's labels are read from
    `/dvr/files/{id}` instead (GET only, up to 300 per refresh). [Unverified] that
    endpoint's shape.
  - `video_groups` from `/api/v1/video_groups`, and a single `video_group` row
    (its `ParentID`, or `GroupID=` in its rules) from `/api/v1/video_groups/{id}/videos`
  - `show_collections` / `movie_collections`: one collection's titles when the row has a
    `ParentID`, otherwise the list of collections
- A row with nothing matching, and an online playlist row, is left off the screen, with a
  logcat line (tag `PersonalSections`, "hidden row") saying why. A row that fails shows the
  error. If every row is empty, home says "Nothing to watch yet".
- A row with no limit and no label/tag/genre/watched rule (like "Recently Added") shows 20.
- Video groups take their labels from `/dvr/groups` (matched by ID with or without the
  `videos-` prefix, or by name) and from the labels on the videos inside them in
  `/api/v1/videos`. A video groups row with no rules shows every group. If nothing has the
  row's labels, the row is left off the screen.
- Row rules applied on the TV (the server ignores these on `/api/v1` lists): `labels`,
  `tags`, `genres`, `categories`, `watched`, `favorited`, `import`. Others, such as
  `visibility`, are ignored, so the row shows with the rules it understands.
- Shows, video groups and collections open a grid of what they hold. A show with more than
  one season opens to season folders ("Season 1 · 22 episodes · 4 watched"), then Specials,
  then Other for episodes with no season number. A one-season show opens straight to its
  episodes.
- Episode cards show the original air date, for example "S6 E3 · Gossip" over
  "Sep 24, 2009 · 22m". No date shows when the server sends none.
- Imported `.strm` titles play the link inside them. Stream link titles (`.strmlnk`, or
  `.strmlink`, any case) point at a commercial streaming service: their cards say
  "Stream Link" in yellow with a red X badge, the detail page explains in yellow that they play only on a device signed in to that
  service, and Play shows that message instead of trying to play.
- Plays `/dvr/files/{id}/hls/master.m3u8` with Media3 ExoPlayer. Left/right skip
  back 10 s and ahead 30 s. Back hides the controls, a second Back exits.
- Resume starts from the server's `playback_time` the first time, then from the
  position saved on the TV.
- Image addresses that point at the server's own LAN address or `localhost` are
  rewritten to the address you typed, so pictures load over Tailscale.

## Long rows, See all and Search

Each row on home shows its first 15 titles. When a row has more, it ends with a **See all (N)** card. That page shows every title in the row as a grid, using the same card sizes as a season's episodes.

- **Sort** (top right): the row's own order, Title A to Z, Recently added, Release or air date (newest or oldest), Year (newest or oldest), Length (shortest or longest) and, for shows, Recently updated. Options only appear when the titles have that information. Titles with no date or length go last.
- **Filter**: All, Unwatched, In progress, Favorites, and by rating, decade or genre when the titles carry them.
- The sort and filter are remembered for each row. Back returns to home where you were.
- See all shows every title that matches the row's rules, even when the row itself is set to show fewer.

**Search** is at the top left of home (press Up from the first row), and on each See all page. It reads the titles once when it opens, from the copy saved on the TV or from the server if nothing is saved, then filters as you type, with no request per letter. It matches titles, show names, episode titles and cast names, ignoring case and accents, and groups results as Movies, Shows, Episodes, Videos and Collections.

Limits: search only covers what the rows load. Episodes inside a show are found only if a row lists those episodes. Cast names are matched only if the server sends them in the `cast` field (not yet confirmed on a real server).

## Stream links on the title page

Stream links can't play here, so More options leaves out Repeat and the Continue Watching
buttons. Always show appears only when "Hide watched titles" is on (a link could be marked
watched elsewhere); otherwise a stream link has no options, and More options isn't shown.

## Recently added

The app keeps two "added" dates for each title:

- **Added to Channels:** when the file reached Channels DVR (the server's `created_at`).
- **Added to this section:** when the title came into the section on this TV (a tag or rule
  added on the server). The first time a row loads, what's already in it gets its Channels
  date, so nothing jumps around; anything that turns up after that gets the time the app
  noticed it. Kept on the TV only.

Home rows sorted by date added, and rows with no sort of their own, use the section date, so
a title you just added comes first. A row sorted another way on the server keeps that order.
See all opens sorted by **Recently added to this section** until you pick another sort for
that row (remembered per row), and also offers **Recently added to Channels** and **Row order**.

Continue Watching and Just Added are both optional: Settings > Home rows.

**Just Added** sits under Continue Watching: movies, shows and videos added to the section
in the last 14 days (3, 7, 14 or 30 in Settings, "Just Added keeps"), newest first, all in
one row. It shows only when there's something new.

## Favorites

Mark anything as a favorite: press and hold its card and pick **Add to Favorites**, or open its
page, choose **More options** and pick **Add to Favorites**. A favorite gets a gold star in its
card's top right corner, and shows on the **Favorites** row under Just Added, most recently added
first. The same steps say **Remove from Favorites** to take it off. Favorites are kept on this TV
only; nothing changes on the Channels DVR server. The row can be turned off in Settings > Home rows.

## Clock and "Ends at"

- **Clock:** Settings > Clock puts the time in small letters in the top right corner of every screen except the player. Pick 12-hour or 24-hour, and whether 12-hour shows AM/PM. Off by default.
- **Ends at:** while a video plays, the controls show when it will end at the current speed, next to the settings gear. It follows the clock's format. Settings > While playing turns it off.


## Home's card sizes

Continue Watching keeps the size set in Settings. Just Added and the rows under it are drawn 15% smaller,
with up to two lines for a long title, so Continue Watching stands out.

## A title's page

- **Under the picture:** when the title was added to this section ("Added to Harvey Dec 16,
  2026 (today)"), when it reached Channels DVR ("Added to Channels ...", shown when that's an
  earlier day), and when it was last watched. Each can be turned off in Settings, under Title
  page: **Date added to section**, **Date added to library**, **Last watched**.
- **Under the details:** up to 3 genres and up to 4 cast names, when the server sends them.
- **Buttons:** Play (or Resume from) and Start over are big. Hide this title and **More
  options** are smaller. More options opens Always show, Remove from Continue Watching, Keep
  out of Continue Watching and Repeat in a column to their right. That space is held even
  while they're closed, so opening them moves nothing else on the page.

Inside a season's screen, episode cards read "E3 · Title" rather than "S2 E3 · Title",
since the screen's title already names the season.

## Continue Watching, next episode and captions

- **Continue Watching** is the first row on home, right under Search. It lists titles that are
  part watched, most recent first (up to 15). In This TV only mode it's what was played on this
  TV. In Shared mode it also picks up titles on home that the server says are part watched.
- **Played bar:** every card for a part-watched movie, episode or video, on any row or page,
  has a thin green bar along the bottom of its picture, as wide as the share played (half
  watched, half the width), like the Channels apps. The big picture on the title's own page has
  the same bar. It goes with the "x min left" line and uses
  the same position. Watched titles and titles not started have no bar.
- **Remove from Continue Watching:** press and hold Select on a card in that row. It takes the
  title off the row on this TV only. The same button is under **More options** on the title's
  page while it's on the row. Its resume spot stays (Resume from still shows on its
  page), and nothing changes on the server. Playing it again later puts it back on the row.
- **Keep out of Continue Watching:** a button under **More options** on a movie, episode or
  video's own page, reading On or Off. It's Off by default. Setting a title to **Repeat** (any
  replay or loop) turns it On right away, so a fireplace or aquarium video doesn't sit on the
  row, and a note says so with a **Keep it in Continue Watching** button. Setting Repeat back
  to Off turns it Off again. Select the button any time to switch. While On, the title never
  shows on the row on this TV, even after it's played again. Resume from, the played bar and
  the server's progress don't change. The code is `NoContinue` in `Prefs.kt`.
- **Next episode:** when an episode ends, an "Up next" box shows the next one in story order
  with a 10 second countdown. **Play now** starts it, **Cancel** or Back goes back to the
  episode list. Turn it off in Settings.
- **Captions:** a big **CC** button shows at the top right whenever the player controls are up
  (press Up from the controls to reach it). It shows "Captions on", "Captions off" or "No
  captions in this video". A remote's own captions key also works. The player looks for
  broadcast captions in every video, so a video without any may say "Captions on" and show
  nothing.
- **Captions for one title or show:** turning captions on or off with the CC button is
  remembered for that title, and for an episode it covers the whole show (for a video, its
  video group). It wins over **Captions always on** in Settings, so a show can stay without
  captions while everything else has them, or the other way round. A short note on screen says
  what it now covers. Choosing the same as the Settings option clears the exception.
- **Caption size:** Small, Medium or Large in Settings. Small is a little smaller than the
  player's standard size.

How Shared mode writes back: when a title is stopped, the app sends
`PUT /dvr/files/{id}/playback_time/{seconds}`; when it's finished, `PUT /dvr/files/{id}/watch`.
Neither is in a published API document. The first was reported for a third-party client on the
Channels forum, and the second was given by a Channels developer on the forum in 2020. They run
in the background. If the server doesn't take one, nothing is shown, and the TV keeps its own
mark. The code is `ServerProgress` in `Prefs.kt`.

## Repeat (loop a video)

For a fireplace or aquarium video left on in the background, or a video playing on its own at a
party or an event, a title can repeat:

- **Off** plays it once (the normal way).
- **Replay once**, **Replay twice** or **Replay 3 times** plays it again that many times after
  the first, so 2, 3 or 4 times in all.
- **Loop until stopped** plays it over and over until someone presses Back or Home.

Set it in either place:

- **While it plays:** bring up the controls and select the **gear**. It lists Captions, then
  Speed, then Audio (only when a video has more than one audio track), and Repeat last, with how
  many replays are left. A remote with a Menu key opens the same list.
- **On the title's page:** select **More options**, then **Repeat**. It says what it's set to. Select it to
  change it or turn it off.

The choice is remembered for that title on this TV, so a video set to loop keeps looping the
next time it's played, until it's set back to Off. A title set to Repeat stays off
Continue Watching unless that is turned off on its page. While it repeats, the next episode's
countdown doesn't show, the title isn't marked watched until the last play ends, and the app
keeps the screen on. It stops if the TV itself goes to sleep or is turned off. Nothing is
changed on the server. The code is `Repeat` in `Prefs.kt` and the settings menu in
`PlayerActivity.kt`.

## Reset watch progress

**Press and hold Select** on a card and choose **Reset watch progress**. The title goes back to
the start and shows as not watched on this TV, and it leaves Continue Watching. On a show the
menu reads **Reset watch progress for all episodes**, on a season **...for this season's
episodes**, and on a video group **...for all videos**; it resets each one inside. It asks first.

In Shared mode the server is also told each title's spot is 0
(`PUT /dvr/files/{id}/playback_time/0`). No call is known that clears the server's own
"watched" mark, so the Channels apps may still show a reset title as watched; this TV goes by
its own reset. The code is `Progress.reset` in `Prefs.kt`.

## Hiding titles

Hiding happens on this TV only. Nothing changes on the server, and other TVs and the Channels
apps still show everything.

- **Press and hold Select** on any card on home, See all or Search for a small menu with
  **Hide**. On a show it hides the show and all its episodes; on a season folder, that season
  and its episodes (the show's other seasons stay); on a video group, the group and all its
  videos; on a collection, just the collection's card.
- **Hide this title** is also under the Play button on a movie, episode or video. A show, season,
  video group or collection has a **Hide** card at the very end of its page, after the episodes,
  seasons or videos, so the page's title has room at the top.
- Every Hide asks first, and names the title (for a video, the video's own name).
- **Hide watched titles** in Settings hides what's watched, as the Resume progress setting sees it.
- **Always show, even when watched** (in the press-and-hold menu, on a title's page under More options, and as a
  card at the end of a show's, season's or video group's page) keeps a title on screen after
  it's watched, for something he likes to rewatch, like a concert. On a show, season or video
  group it covers everything inside. The same spot reads **Stop always showing** (or **Always
  show is on**) to turn it off. The Hiding part of Settings says this under Hide watched titles.
- A title set to Always show has a small **pushpin** in the top right corner of its card, and
  beside the Always show button on its page. Episodes inside a pinned show don't get their own
  pin, so the episode cards stay uncluttered.
- **Settings > Hidden titles** lists titles hidden by hand, then titles hidden because they're
  watched (up to the 200 most recent). Each has its own **Unhide** button. There's no "unhide
  all". A watched title that's unhidden stays on screen even with Hide watched titles on, until
  it's hidden again.

## Build

Needs JDK 17 (or 21) and the Android SDK with platform 35 and build-tools 34. On a Mac
with Homebrew:
```
brew install openjdk@17 && brew install --cask android-commandlinetools
export JAVA_HOME="$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools"
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew assembleDebug
```
The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. A debug build is fine
to share for sideloading; it isn't meant for the Play Store. `sdkmanager` asks you to accept
the Android SDK license terms the first time.

## When the server can't be reached

Before loading, the app opens a connection to the server's port (nothing is sent) and waits up to
3 seconds. If that fails, the home screen shows "Can't reach your server" with Try again and
Settings. For a Tailscale address (100.64.0.0/10, *.ts.net or a short name) it adds "Tailscale may
be off on this device" and an Open Tailscale button.

### Turn Tailscale on while using this app

Settings has this checkbox when the Tailscale app is installed (off by default). When it's ticked
and the server is a Tailscale address:

- When the app comes to the front and no VPN is on, it asks Tailscale to connect, then checks the
  server again for about 10 seconds before showing "Can't reach your server".
- About 20 seconds after every screen of the app is gone (Home, another app, the screensaver), it
  asks Tailscale to disconnect. Moving between the app's own screens, playback included, doesn't
  count as leaving. The wait is a WorkManager job that Android runs, not a timer inside the app,
  because Android freezes or closes an app soon after it leaves the screen and a timer inside it
  would never fire. Android may run the job a little later than 20 seconds.
- It only turns off a Tailscale that it turned on itself. If a VPN was already on when the app
  opened, it's left alone.

To see what it did, the app writes lines tagged `PersonalSections` to the TV's log
(`adb logcat -d -s PersonalSections`), such as "left the app; Tailscale will be asked to
disconnect in about 20 s" and "sent com.tailscale.ipn.DISCONNECT_VPN to Tailscale".

It uses the broadcasts Tailscale's Android app accepts from automation apps like Tasker:
`com.tailscale.ipn.CONNECT_VPN` and `com.tailscale.ipn.DISCONNECT_VPN`, sent to
`com.tailscale.ipn/.IPNReceiver`. These names come from Tailscale's app code and community posts,
not an official API page. Tailscale has to be signed in on the TV, and Android's VPN permission
has to have been allowed once by opening Tailscale and connecting by hand.

## Privacy

The app talks only to the server address you type. It sends nothing anywhere else and
keeps its settings, watch progress and a cached copy of the section on the TV.

## License

MIT. See [LICENSE](LICENSE).
