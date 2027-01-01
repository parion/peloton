# Modules

Write a `Module` (see `web/src/kernel/types.ts`) and add it to the list in `web/src/main.ts`. Two kinds:

- **Screen**: a dock tile that opens a screen. Example: `modules/gauges.ts`.
- **Session**: a card that starts a ride it controls. Example: `modules/pack/`.

## What a module gets

It lists what it needs, and its `api` has only that:

| Need | Gives |
|---|---|
| always | `state()`, `rider()`, `home()` |
| `history` | `history.list()` and `history.load(id)`, without pretend rides |
| `storage` | `storage.get` and `storage.set`, separate for each module |
| `start` | `start(name, config)`, which starts a ride run by the module's session |

This keeps modules tidy. It is not a security wall: modules run in the same page, so only add code you have read.

## Sessions

`init(config)` gives the first state, `step(state, sample, config)` the next one each second, `frame` what to show and `result` the summary lines. `step` must be pure: no clock, no random numbers, no storage, and no changes to the state it was given. Raise `version` when saved rides would play out differently.

Write the logic in a file without screen code, and test it like `web/test/pack.test.ts` does.

## Trying it

`scripts/build.sh` in the container, then `python3 sim/serve.py`. Useful addresses:

- `http://localhost:8000/?seed=1` starts with twelve made-up rides
- `http://localhost:8000/?seed=1&rpm=85&speed=20` pedals, twenty times faster

On a tablet that is not on a bike, this gives ten minutes of pretend pedalling. Those rides never count as history:

`adb shell am startservice -n com.redrock.ride/.RideService --ei fake_bike 600`
