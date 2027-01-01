import { os, register } from './kernel/host.ts';
import { legacy } from './kernel/legacy.ts';
import { gauges } from './modules/gauges.ts';
import { thePack } from './modules/pack/index.ts';

// Every module, in the order it appears on the home screen.
[thePack, gauges].forEach(register);

window.PelotonOS = os;
os.start();
if (legacy.screen() === 'home') os.home(); else os.chrome();
