# Architecture

| Layer | Where | Job |
|---|---|---|
| Core | `app/java` | Sensors, resistance limits, recording, ride database, backup. Works without the screens. |
| Session engine | `web/src/kernel` | Plays the running session, draws it, hands each module its API |
| Modules | `web/src/modules` | One folder or file each, listed in `web/src/main.ts` |
| Shell | `web/src/shell` | Home, the rail and bar around every screen, and the ride screen with its road |
| Look | `app/assets/style.css`, `home.svg`, `road.svg` | Colours, type, layout and scenery |
| Older screens | `app/assets/app.js` | Ride list, summary, progress, pop-ups and races against one ride, from Red Rock. They move to `web/` when they need changing. |
| Companion | `companion/` | Second copy of rides and settings, on a computer at home |

## Rules that hold it together

1. **A session is a replay.** A session's state depends only on its config and the recorded seconds. Live riding, crash recovery, the summary of an old ride and the tests all run the same `step()`. Random choices and history go into the config, which is saved with the ride.
2. **The ride belongs to the core.** It is written to the database every 10 seconds of riding. If the screens crash they are redrawn. If the whole app stops, a ride less than 15 minutes old comes back paused.
3. **One road to the motor.** All resistance goes through `ResLimiter`, the buttons on screen too.
4. **Riding never waits for the network.**
5. **Formats have versions.** `Ride.VERSION` for ride documents, `Store.DB_VERSION` for the table, `Session.version` for each session. A ride whose session version no longer matches still opens, without its session result.

`web/src/kernel/physics.ts` and `Ride.speed` must stay identical, or races stop matching the recorded distance.

## Music

`Music.java` links to Metrolist through Android's own media interfaces: a media session for what is playing and the buttons, and the library it offers to car screens for browsing. Search uses the second channel of Android's old media library; `android/support/v4` holds the two small classes that needs, and their names must not change. Covers reach the page as `https://art.local/...`, answered inside the app. Any other player, such as a video in NewPipe, shows up in the small player too.

`web/src/shell/music.ts` draws the screen, the small player and the wave. Folder names such as `auto:home` belong to Metrolist, so look there first if a shelf goes empty after an update. `?music=off` and `?music=none` show the empty states in the simulator.

## Data

Rides: SQLite on the tablet (`Store`). Riders and settings: Android preferences named `p`. Both go to the companion. Rider photos are not backed up.
The companion signs everything with a shared key but does not encrypt it, so keep it on the home network.
