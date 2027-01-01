# Modules

A module is a folder `app/assets/modules/<id>/` with a `module.js`. It gets a dock tile and a full screen. The build finds it by itself.

```js
PelotonOS.register({
  id: 'my-module',              // same as the folder: a-z, 0-9 and -
  name: 'My module',
  icon: '<path d="..."/>',      // optional, drawn in a 24 x 24 SVG with a stroke
  open(el, api) {},             // fill el with your screen
  data(state) {},               // about 5 times a second while open
  close() {},                   // stop your timers here
});
```

- `state`: `live`, `w` (watts), `c` (cadence), `r` (resistance), `mph`, `hr`, and `ride` while one is in progress.
- `api`: `state()`, `rider()`, `rides()`, `home()`, `startRide()`, `pref(key)`, `setPref(key, value)`. Preferences are kept per module.

Modules are trusted code in the same page as the app, not a sandbox. Only add ones you have read. Target Chrome 91, the bike's web engine. Example: `modules/gauges`.
