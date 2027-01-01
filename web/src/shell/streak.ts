/** The streak: days ridden without ever taking more than REST days off in a row. Days are whole numbers, so summer time cannot shift them. */
export const REST = 2;
const GOALS = [3, 7, 14, 21, 30, 50, 75, 100, 150, 200, 300, 365];

export const dayOf = (t: number) => { const d = new Date(t); return Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 864e5; };
/** Local midday of a day, for showing it. */
export const dateOf = (day: number) => { const d = new Date(day * 864e5); return new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate(), 12); };

export interface Streak { n: number; best: number; today: boolean; /** the last day a ride keeps it going */ by: number; /** rest days still to spend before that */ rest: number; from: number; goal: number; before: number }

/** days: days with a ride, in any order, repeats allowed. */
export function streak(days: number[], today: number): Streak {
  const d = [...new Set(days)].filter(x => x <= today).sort((a, b) => a - b); let n = 0, best = 0, from = 0;
  d.forEach((x, i) => { if (i && x - d[i - 1]! <= REST + 1) n++; else { n = 1; from = x; } best = Math.max(best, n); });
  const last = d[d.length - 1] ?? -1e9, by = last + REST + 1; if (by < today) n = 0;
  const goal = GOALS.find(g => g > n) ?? (Math.floor(n / 100) + 1) * 100, before = Math.max(0, ...GOALS.filter(g => g <= n));
  return { n, best, today: last === today, by: n ? by : today, rest: n ? Math.min(REST, by - today) : 0, from: n ? from : 0, goal, before };
}

export type Mark = 'ride' | 'rest' | 'by' | '';
/** What the calendar shows on a day, and whether the streak runs on to the day before and after it. */
export function mark(day: number, rides: Set<number>, s: Streak, today: number): { mark: Mark; left: boolean; right: boolean } {
  const held = (x: number): boolean => {   // ridden, or a rest day with rides close enough on both sides, or so far since the last ride
    if (rides.has(x)) return true;
    let a = x, b = x; while (a >= x - REST && !rides.has(a)) a--; while (b <= x + REST && !rides.has(b)) b++;
    if (!rides.has(a)) return false;
    return rides.has(b) ? b - a <= REST + 1 : s.n > 0 && x < today && x < s.by && x > s.by - REST - 1;
  };
  const on = held(day);
  return { mark: rides.has(day) ? 'ride' : on ? 'rest' : s.n && day === s.by ? 'by' : '', left: on && held(day - 1), right: on && held(day + 1) };
}

const weekday = (day: number, today: number) => day === today ? 'today' : day === today + 1 ? 'tomorrow' : dateOf(day).toLocaleDateString('en-US', { weekday: 'long' });
/** One line that says what to do next. */
export function advice(s: Streak, today: number): string {
  if (!s.n) return s.best ? `Your best is ${s.best}. Ride today and start the next one.` : 'Ride today and it starts.';
  if (s.today) return `Done for today. Next ride by ${weekday(s.by, today)}.`;
  return s.by === today ? 'Ride today to keep it going.' : `Rest if you need it. Ride by ${weekday(s.by, today)} to keep it going.`;
}
