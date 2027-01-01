# Switchback

A home screen and module system for the Peloton Bike+ (PLTN-TTR01), based on [Red Rock](https://red-rock-bike.vercel.app). It is an Android app that replaces Peloton's home screen. Peloton's Android stays underneath.

## Develop

Open the folder in VS Code and choose **Reopen in Container**. Building the image accepts the [Android SDK terms](https://developer.android.com/studio/terms).

| In the container | |
|---|---|
| `scripts/build.sh` | all checks and tests, then `build/redrock.apk` and `build/phone.apk` |
| `python3 sim/serve.py` | the screens with a pretend bike, at http://localhost:8000 |

Without VS Code: `scripts/dev.sh scripts/build.sh` runs the same in the container.

| On the host | |
|---|---|
| `scripts/deploy.sh` | installs the build on the bike |
| `scripts/install-companion.sh` | receives backups from the bike, now and after every login. Data: `~/.local/share/switchback` |
| `scripts/pair-companion.sh` | connects the bike to the companion, once |
| `scripts/pair-phone.sh` | installs the phone app and connects it to the companion |
| `scripts/record-bike.sh` | records the bike's USB traffic into `test/captures`, so the tests can play it back without the bike |
| `scripts/restore-peloton.sh` | switches Peloton's own software back on and restarts the bike |

The container has no USB access and no `adb`, but it can still reach the bike: while an adb server is running on the host, anything in the container can talk to it at `host.docker.internal:5037` (seen on a Mac with OrbStack). That includes installing apps and changing the resistance. `adb kill-server` on the host cuts this off until adb starts again.

**Back up `signing.ks`.** It is not in git. Without it you cannot update the app on the bike without deleting riders and rides.

How it fits together: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). New modules: [docs/MODULES.md](docs/MODULES.md).

## Music

Songs come from [Metrolist](https://github.com/MetrolistGroup/Metrolist), an unofficial YouTube Music player. It plays in the background and Switchback draws the screens. To set it up on a fresh tablet:

1. Download `Metrolist-foss.apk` from its releases, compare it with `SHA256SUMS`, and run `adb install Metrolist-foss.apk`. Open it once and finish its setup. Tested with 14.2.1.
2. Let Switchback see the player: `adb shell cmd notification allow_listener com.redrock.ride/com.redrock.ride.MusicAccess`. It reads no notifications; Android ties control of other players to this permission.

Metrolist does not update itself in this edition: install a newer one the same way when songs stop playing.

## Videos

YouTube videos come from [NewPipe](https://newpipe.net). Switchback draws the screens (history, playlists, search, ideas for a ride), and NewPipe plays the video full screen with the ride's numbers floating on top. It needs the same notification access as music. In NewPipe, set Settings > Appearance > Tablet mode to Off, so that videos open full screen by themselves, and run `adb shell settings put system user_rotation 1`, or its Back button turns the picture sideways. Tested with 0.29.4.

## Books

With the Kindle app installed, it has a tile on the Watch tab and, during a ride, under All apps. Reading happens inside Kindle, with the ride's numbers floating on top; drag the bar away if it covers the text. The screen stays on during a ride. Install the APK with `adb install` (`adb install-multiple` if it comes in parts), then open it and sign in. The Bike+ has Android 10, and the newest Kindle needs 11, so pick an arm64 version marked Android 10+, such as 8.153. Signing in and reading work with 8.153 on the Bike+, without Google's services.

## Health Connect

A small app on an Android phone (14 or newer) sends your newest weight from Health Connect to the bike, and puts your rides into Health Connect with power, cadence, heart rate, distance and calories. Everything passes through the companion, so that has to be running. To set it up:

1. Run `scripts/build.sh`, then on the host `scripts/install-companion.sh` and `scripts/deploy.sh`.
2. Connect the phone with USB debugging on and run `scripts/pair-phone.sh` on that computer. If the companion runs on another one: `scripts/pair-phone.sh user@server`.
3. On the phone, allow all access, background access included, and choose your name.

It syncs about every half hour on Wi-Fi, and whenever you open it. The bike looks for a new weight every 15 minutes, but not during a ride. A weight set on the bike stays until the next weigh-in.

## Changes from Red Rock

- New look and name. The typeface is [Hanken Grotesk](https://github.com/marcologous/hanken-grotesk), under the SIL Open Font License in `app/assets/HankenGrotesk-OFL.txt`.
- Resistance buttons on screen.
- `ResLimiter` is the only path to the resistance motor: at most 90, in steps of at most 3 up or 10 down every half second.
- The Wi-Fi trainer (ROUVY, Zwift) is off until switched on in the rider panel. While it is on, any device on the network can change the resistance, within those limits.
- Only adb and the app itself can send commands to the ride service.
- Rides are in a database, survive a crash mid-ride and are backed up to a companion on the home network.
- Each rider links their own heart-rate device, and the bike connects to no other.
- The crown between riders is off until switched on.
- Session modules, a browser simulator and a dev container.
