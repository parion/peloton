# AGENTS.md

Switchback: an Android home screen and ride-session system for the Peloton Bike+ (`PLTN-TTR01`), forked from Red Rock. The package is still `com.redrock.ride` and the log tag `RedRock`. Read `docs/ARCHITECTURE.md` before changing anything structural and `docs/MODULES.md` before adding a module.

## Commands

| Task | Command | Where |
|---|---|---|
| Everything: types, tests, bundle, APK | `scripts/build.sh` | container |
| Bundle and APK only, after CI has passed | `scripts/build.sh --no-tests` | container |
| Types / web tests / bundle | `npm --prefix web run check` / `test` / `bundle` | container |
| Resistance limiter and USB protocol tests | `java Build.java test` (wipes `build/`) | container |
| Database, crash recovery, service and USB link tests on pretend Android | `java Build.java android [StoreTest]`, after `.devcontainer/test-libs.sh` | container |
| The same, stopped for breakpoints | `java Build.java debug [BikeLinkTest]`, then `jdb -attach 127.0.0.1:5005 -sourcepath app/java:test/android:test` in another terminal: `stop in com.redrock.ride.BikeUsb.read`, `run` | container |
| Screen tests in Chromium, needs the bundle | `npm --prefix web run screens` | container |
| A recording from the bike as a table | `java Build.java replay test/captures/NAME.txt` | container |
| Companion tests | `python3 companion/test_server.py` | container |
| Simulator, needs the bundle | `python3 sim/serve.py`, then http://localhost:8000/?seed=1&rpm=85&speed=20 | container |
| Install on the bike | `scripts/deploy.sh` | host |
| Record the bike's USB traffic | `scripts/record-bike.sh [seconds] [name]` | host |

There is no Gradle: `Build.java` calls aapt2, javac, d8 and apksigner itself. `scripts/build.sh` takes about two minutes (x86-64 container). It is heavy, so while working run only the test for what you change. `.github/workflows/test.yml` runs everything on GitHub for every push. Its APKs are signed with a throwaway key and are not kept: APKs for the bike are only built here.

## Map

- `app/java/com/redrock/ride`: the core. `RideService` owns the ride, sensors and floating bar, and takes adb commands. `MainActivity` hosts the WebView and the `window.Bike` bridge. `BikeUsb` opens the Bike+ controller, `BikeWire` is the protocol on it (plain Java, tested), `BikeTape` records it, `BikeSerial` to the original Bike. `ResLimiter` guards the motor. `Store` is SQLite.
- `web/src`: TypeScript, bundled to `web/dist/os.js`. `kernel` runs sessions, `modules` are features, `shell` is the screens.
- `app/assets`: HTML, CSS and the older `app.js`. Move code out of it rather than adding to it; `kernel/legacy.ts` is the boundary.
- `test`: Java tests without Android. `Replay` plays recordings from the bike back as if it were the controller; every `.txt` in `test/captures` is tested. `scripts/mask_tape.py` takes the serial numbers out, so never commit a tape that skipped it. `web/screens`: the real screens in Chromium. `test/android`: the database and `RideService` on Robolectric, an Android 10 that runs in Java. `BikeLinkTest` runs the real `BikeUsb` and `RideService` on a recording, in step with `PretendUsb`; the recording does not react to the motor. Its libraries are listed with checksums in `.devcontainer/test-libs.txt`, are for tests only and never go into the apps.
- `sim`: pretend bike for the browser. `companion`: ride backup server, Python standard library only.

## Rules

1. All resistance goes through `ResLimiter` (max 90, +3 / -10 per 500 ms). Never bypass or loosen it: a rider is on the other end.
2. `Session.step()` is pure: no clock, randomness, storage or mutation. Put random choices and history in the config. Raise `Session.version` when old rides would replay differently.
3. Keep these in step: `Ride.speed` (Java), `web/src/kernel/physics.ts` and the copy in `sim/bike.js`; and every `Bridge` method in `MainActivity` with its twin in `sim/bike.js` and its type in `legacy.ts`.
4. Change stored formats only with their version: `Ride.VERSION`, `Store.DB_VERSION` (add an `onUpgrade` step, never edit an old one; `StoreTest` opens a version 1 database and compares the tables). Module ids never change.
5. Do not rename the stand-in classes under `android/support/v4` and `org/schabi/newpipe`; other apps look them up by name.
6. `playwright-core` in `web/package.json` and `PLAYWRIGHT` in the Dockerfile must be the same version.
7. The bundle targets Chrome 91, the Java targets release 11 and min SDK 26.

## Signing key

`signing.ks` is not in git. **If it is missing, the build silently makes a new one**, and that APK cannot update the app on the bike. Do not uninstall the app to get around this: that deletes riders and rides. Before deploying, make sure the original key is in place. `.worktreeinclude` copies it into new worktrees only if the main checkout has it. The right key's certificate has SHA-256 `0a7e7468…2c6f3ea9`, which matches the app installed on the bike (checked 2027-01-01). Check a build with `java -jar $ANDROID_HOME/build-tools/34.0.0/lib/apksigner.jar verify --print-certs build/redrock.apk`.

## Reaching the bike

The bike is plugged into the host by USB. The container has no USB and deliberately no `adb`, so build here and deploy on the host.

The docs say the container cannot reach the bike. That is not quite true: when an adb server runs on the host, this container can reach it at `host.docker.internal:5037` and so has full adb access to the bike. Use it only when asked to work with the bike. With an adb client:

    ADB_SERVER_SOCKET=tcp:host.docker.internal:5037 adb devices -l

Ready means exactly one line with `device` and `model:PLTN_TTR01`.

- Connection refused: start the server on the host with `adb start-server`.
- `unauthorized`: accept "Allow USB debugging" on the bike's screen (tick "Always allow").

Verified on 2027-01-01 from this container, read-only, by speaking the adb protocol from Python: PLTN-TTR01, Android 10 (SDK 29), arm64-v8a, 1920x1080 at 240 dpi, Switchback 2.0 (versionCode 4) installed and set as the home app.

Avoid `adb reconnect offline`: the host's adb server stopped answering right after it was used. Replug the cable instead.

Installing ends a ride in progress, and `RideService` extras such as `set_res` move the motor. Check that nobody is riding, and ask before installing, rebooting or changing settings.

Peloton's app (`com.peloton.activity`) and sensor service (`com.onepeloton.affernetservice`) are turned off on the bike (owner's choice, 2027-01-01). Leave them off. `scripts/restore-peloton.sh` turns them back on, but also resets the home app and reboots.

## Host scripts on a Mac

`install-companion.sh` needs systemd and `pair-companion.sh` needs `ip`, so as written they are Linux only (`pair-companion.sh` can do without `ip` if you give it the computer's address). `deploy.sh` and `restore-peloton.sh` should work on a Mac since `fe219cd`, but have not been tested on one.
