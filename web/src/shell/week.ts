/** The sentence on the home screen about your last seven days. */
const WORDS = ['No', 'One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven', 'Eight', 'Nine', 'Ten'];
const word = (n: number) => WORDS[n] ?? String(n);

/** rides: in the last seven days. idle: whole days since the last ride, or -1 when there is none. */
export function headline(rides: number, goal: number, idle: number): [string, string] {
  if (idle < 0) return ['Your first ride', 'starts here'];
  const left = goal - rides;
  if (!rides) return [`${word(idle)} days off,`, 'fresh legs'];
  if (left > 0) return [`${word(rides)} down,`, `${word(left).toLowerCase()} to go`];
  return left === 0 ? [`${word(rides)} of ${word(goal).toLowerCase()},`, 'goal done'] : [`${word(rides)} rides,`, `${word(-left).toLowerCase()} over goal`];
}
