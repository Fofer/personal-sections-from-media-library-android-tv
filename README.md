# Personal Sections from Media Library (Android TV)

<img src="docs/banner.png" width="320" alt="App banner">

> An unofficial, independent app that works with a Channels DVR Server. It was not made
> or endorsed by the Channels team, and it doesn't use their name or logo as its own.
> Channels and Channels DVR are the names of their owner's products.

A small, read-only Android TV app that works with your own Channels DVR Server. It shows one of your server's
Personal Sections, row by row, with big posters that are easy to use with a remote,
and plays titles from your server.

It reads from the server with GET requests. The one thing it ever writes is watch progress,
and only in the "Shared with Channels" Resume progress mode: where a title was stopped and
whether it was finished, so the Channels apps pick up from the same spot. "This TV only"
mode never writes anything. Hiding titles never changes the server.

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
- **Captions always on:** every video starts with captions on.
- **Play next episode automatically** (on by default).
- **Hide watched titles:** watched movies, episodes and videos leave home, See all and Search.
  Inside a show, watched episodes stay listed so the show can be rewatched. The exception:
  titles marked **Always show** stay on screen even when watched (see Hiding titles). Settings
  says so under the option.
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

## Continue Watching, next episode and captions

- **Continue Watching** is the first row on home, right under Search. It lists titles that are
  part watched, most recent first (up to 15). In This TV only mode it's what was played on this
  TV. In Shared mode it also picks up titles on home that the server says are part watched.
- **Remove from Continue Watching:** press and hold Select on a card in that row. It takes the
  title off the row on this TV only. Its resume spot stays (Resume from still shows on its
  page), and nothing changes on the server. Playing it again later puts it back on the row.
- **Next episode:** when an episode ends, an "Up next" box shows the next one in story order
  with a 10 second countdown. **Play now** starts it, **Cancel** or Back goes back to the
  episode list. Turn it off in Settings.
- **Captions:** a big **CC** button shows at the top right whenever the player controls are up
  (press Up from the controls to reach it). It shows "Captions on", "Captions off" or "No
  captions in this video". A remote's own captions key also works. The player looks for
  broadcast captions in every video, so a video without any may say "Captions on" and show
  nothing.

How Shared mode writes back: when a title is stopped, the app sends
`PUT /dvr/files/{id}/playback_time/{seconds}`; when it's finished, `PUT /dvr/files/{id}/watch`.
Neither is in a published API document. The first was reported for a third-party client on the
Channels forum, and the second was given by a Channels developer on the forum in 2020. They run
in the background. If the server doesn't take one, nothing is shown, and the TV keeps its own
mark. The code is `ServerProgress` in `Prefs.kt`.

## Hiding titles

Hiding happens on this TV only. Nothing changes on the server, and other TVs and the Channels
apps still show everything.

- **Press and hold Select** on any card on home, See all or Search for a small menu with
  **Hide**. On a show it hides the show and all its episodes; on a season folder, that season
  and its episodes (the show's other seasons stay); on a video group, the group and all its
  videos; on a collection, just the collection's card.
- **Hide this title** is also under the Play button on a movie, episode or video. A show, season,
  video group or collection has the same Hide button at the top of its page (press Up).
- Every Hide asks first, and names the title (for a video, the video's own name).
- **Hide watched titles** in Settings hides what's watched, as the Resume progress setting sees it.
- **Always show, even when watched** (in the press-and-hold menu, on a title's page, and at the
  top of a show's, season's or video group's page) keeps a title on screen after it's watched,
  for something he likes to rewatch, like a concert. On a show, season or video group it covers
  everything inside. The same spot reads **Stop always showing** to turn it off.
- **Settings > Hidden titles** lists titles hidden by hand, then titles hidden because they're
  watched (up to the 200 most recent). Each has its own **Unhide** button. There's no "unhide
  all". A watched title that's unhidden stays on screen even with Hide watched titles on, until
  it's hidden again.

## Not tested yet

- Writing progress back in Shared mode. The playback_time call answered 200 when tried by
  hand; the app's own sends haven't been watched yet. If the server doesn't take one, the
  TV's own mark still works.
- Press and hold Select on a card (long press). Some remotes may not send a long press.
- Hiding a whole season, and Always show on shows, seasons, video groups and titles.
- Each new build's data code is compiled and checked against a fake server first; the
  screens first compile on your machine.
- Video groups, single video group rows, collections and the `GroupID=` rule.
- Playing a video from a video group (uses the same `/dvr/files/{id}` path as movies).
- The `import` rule (treated as "the file is under an Imports folder").
- Sort direction: "forward" is read as newest first, or A to Z.
- Imported `.strm` titles (links to videos elsewhere). The server's HLS endpoint returns an
  error for these, but `/dvr/files/{id}/stream.mpg` returns the link inside the `.strm` as
  plain text. The player reads that link (http or https only) and plays it directly, then
  falls back to HLS. The order lives in `Playback.kt`.
- The air date field on `/api/v1/shows/{id}/episodes`. The names tried are listed in
  `ChannelsApi.AIR_DATE_FIELDS`; add the right one there if dates don't show.
- Label rules on video group rows use the labels in `/dvr/groups`, since `/api/v1/video_groups`
  doesn't include them.
- An `https://` server address (no port is added for https).
- Captions in recordings. Broadcast captions (CEA-608) ride inside the video, and the player
  only looks for them where the stream says they're there, so earlier builds said "No captions"
  on every recording. The player now always looks for caption channel 1 (`Captions.kt`) and
  reads the first segment to list a video's tracks, instead of trusting the playlist's list. The
  catch: a video with no captions shows "Captions off" or "Captions on" with nothing on screen,
  because the button can't tell ahead of time.
- Moving Up from the player controls to the Captions button.
- Next episode needs the server to send `show_id` on each episode (not yet confirmed).
- The Text size setting on every screen.
- Continue Watching in Shared mode only sees titles that are on home or were played on this TV.
- Markers saved by earlier builds stay with Shared mode; This TV only starts empty.
- Hiding and unhiding, the confirm box, and the Hide button in a show's title bar (press Up).
- The Hidden titles page with a long list of watched titles.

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

## Icon

An original design: six book spines on a shelf (yellow, green, teal, mauve, coral and
periwinkle, the last one leaning) on dark navy. The TV banner is `res/drawable-xhdpi/banner.png` (320x180 dp, graphic and name). The
launcher icon is adaptive (`mipmap-anydpi-v26`, vector foreground and gradient background),
with PNG copies in the `mipmap-*` folders for older launchers.
`tools/make_icon.py` (Python with Pillow) redraws all of them.

## Privacy

The app talks only to the server address you type. It sends nothing anywhere else and
keeps its settings, watch progress and a cached copy of the section on the TV.

## License

MIT. See [LICENSE](LICENSE).
