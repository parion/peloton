# Architecture

| Layer | Where | Job |
|---|---|---|
| Core | `app/java` | Sensors, resistance limits, recording, ride database, backup. Works without the screens. |
| Session engine | `web/src/kernel` | Plays the running session, draws it, hands each module its API |
| Modules | `web/src/modules` | One folder or file each, listed in `web/src/main.ts` |
| Shell | `web/src/shell` | Home, the rail and bar around every screen, and the ride screen with its road |
| Look | `app/assets/style.css` and the `.svg` files beside it | Colours, type, layout, transitions and scenery |
| Older screens | `app/assets/app.js` | Ride list, summary, progress, pop-ups and races against one ride, from Red Rock. They move to `web/` when they need changing. |
| Companion | `companion/` | Second copy of rides and settings, on a computer at home, and the link to the phone |
| Phone app | `phone/` | Weight from Health Connect to the bike, rides from the bike to Health Connect |

## Rules that hold it together

1. **A session is a replay.** A session's state depends only on its config and the recorded seconds. Live riding, crash recovery, the summary of an old ride and the tests all run the same `step()`. Random choices and history go into the config, which is saved with the ride.
2. **The ride belongs to the core.** It is written to the database every 10 seconds of riding. If the screens crash they are redrawn. If the whole app stops, a ride less than 15 minutes old comes back paused.
3. **One road to the motor.** All resistance goes through `ResLimiter`, the buttons on screen too.
4. **Riding never waits for the network.**
5. **Formats have versions.** `Ride.VERSION` for ride documents, `Store.DB_VERSION` for the table, `Session.version` for each session. A ride whose session version no longer matches still opens, without its session result.

`web/src/kernel/physics.ts` and `Ride.speed` must stay identical, or races stop matching the recorded distance.

## Scenery and movement

The desert is a stack of strips, back to front: `clouds`, `range`, `mesas`, and on the home screen `ground` and `bike`. The first three repeat every 1280 pixels. `scene.ts` builds both scenes and turns the home screen's bike with the real cadence. `ride.ts` draws the road, which lies on a very large wheel: turning it carries the markings, trees and grass along the curve. `rider.ts` has the cyclists, and `legs.ts` works out their knees.

- **Only animate `transform` and `opacity` in anything that keeps running.** The tablet then moves finished pictures. Animating a stroke or a path redraws it every frame.
- **Each large strip that turns costs about 1 ms a frame**, so there are three. Your own rider has separate limbs; past rides are one filmstrip each.
- **Movement stands still when nobody pedals**, and stops on other screens. `drive()` in `motion.ts` does the speeding up and rolling out.
- A screen moves in once, when it opens: `.enter` in `style.css`, set by `show()` in `app.js`. Everything respects Android's setting to remove animations.

To check smoothness on the tablet, compare the times frames reach the display (`dumpsys SurfaceFlinger --latency`). The "janky" count of `dumpsys gfxinfo` also counts frames that waited in line but were on time.

## Music

`Music.java` links to Metrolist through Android's own media interfaces: a media session for what is playing and the buttons, and the library it offers to car screens for browsing. `Library.java` does the browsing and is shared with videos. Search uses the second channel of Android's old media library; `android/support/v4` holds the two small classes that needs, and their names must not change. Covers reach the page as `https://art.local/...`, answered inside the app. Any other player, such as a video in NewPipe, shows up in the small player too. For a video player its second button opens that app in place of skipping.

`web/src/shell/music.ts` draws the screen, the small player and the wave. Folder names such as `auto:home` belong to Metrolist, so look there first if a shelf goes empty after an update. `?music=off` and `?music=none` show the empty states in the simulator.

`mixes.ts` sorts Metrolist's home page: Liked Music and the mixes YouTube makes for the account first (list ids starting with `RDTMAK`), the rest below. Playlists load 100 songs at a time, and mixes stop there because they never end.

A ride keeps which song played when (`songs` in the ride document), with the strongest full minute of each in watts. `power.ts` turns that into power songs: one from every ride, plus songs with a minute 10% above that ride's average. Only songs Metrolist plays count. Small copies of their covers stay on the tablet in `files/covers` and are not backed up.

## Videos

The video screen has a menu for the app being browsed. Nuvio offers no library to other apps (no media browser, no provider), so `nuvio.ts` lists titles from Cinemeta, the public Stremio catalogue, and `Bridge.nuvio` opens one with Nuvio's `nuvio://meta` link. The user's Nuvio library and progress are not reachable this way. `Video.java` links to NewPipe. Its car library gives the history, playlists and search, but playing from there is sound only. So a video is opened by address in NewPipe's own player, with the extras its `MainActivity.handleIntent` reads (`org/schabi/newpipe/extractor/StreamingService.java` is a stand-in for the class of one of them; its name must not change). NewPipe starts a video by itself only when it has no other player open, so the old one is closed first. Entries in the history and in playlists have no address: `tube.ts` reads the video's id from its picture. In a playlist, `Video.java` starts the next one when one ends, unless our own screens are in front.

## Streak

`streak.ts` counts days with a ride, and allows up to two rest days in a row (`REST`). It is worked out from the saved rides every time, so nothing is stored. `calendar.ts` draws the screen and the button on the home screen.

## Data

Rides: SQLite on the tablet (`Store`). Riders and settings: Android preferences named `p`. Both go to the companion. Rider photos are not backed up.
The companion keeps its data in `~/.local/share/switchback` on the computer. If the bike cannot reach it at the last known address, it calls out to the home network and takes the new address from whoever proves to hold the key.
The phone app has a key of its own, which opens only `/v1/phone/`. `Companion.java` is the signed connection and `Calories.java` the formula; the build puts both in both apps.
Rides in Health Connect have no pauses, like the recording, so they end earlier than the clock did. Deleting a ride on the bike, or choosing another rider on the phone, takes it out of Health Connect again.
The companion signs everything with a shared key but does not encrypt it, so keep it on the home network.
