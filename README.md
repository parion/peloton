# Peloton OS

A home screen and module system for the Peloton Bike+ (PLTN-TTR01), based on [Red Rock](https://red-rock-bike.vercel.app). It is an Android app that replaces Peloton's home screen. Peloton's Android stays underneath.

## Develop

Open the folder in VS Code and choose **Reopen in Container**. Building the image accepts the [Android SDK terms](https://developer.android.com/studio/terms).

| In the container | |
|---|---|
| `python3 sim/serve.py` | the screens with a pretend bike, at http://localhost:8000 |
| `java Build.java test` | tests for the resistance limiter |
| `java Build.java` | builds `build/redrock.apk` |

| On the host | |
|---|---|
| `scripts/deploy.sh` | installs the build on the bike |
| `scripts/restore-peloton.sh` | switches Peloton's own software back on and restarts the bike |

The container has no USB access, so it cannot reach the bike.

**Back up `signing.ks`.** It is not in git. Without it you cannot update the app on the bike without deleting riders and rides.

New screens: [docs/MODULES.md](docs/MODULES.md).

## Changes from Red Rock

- `ResLimiter` is the only path to the resistance motor: at most 90, in steps of at most 3 up or 10 down every half second.
- The Wi-Fi trainer (ROUVY, Zwift) is off until switched on in the rider panel. While it is on, any device on the network can change the resistance, within those limits.
- Only adb and the app itself can send commands to the ride service.
- Modules, a browser simulator and a dev container.
