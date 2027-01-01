/** Where a cyclist's knee and ankle are at any point of the pedal stroke. Pixels in the rider's 120 x 120 picture, y down. */
export const HIP = [46, 57.4] as const, HUB = [60, 93.8] as const, CRANK = 7.7, BONE = 23.8;
export interface Leg { knee: [number, number]; ankle: [number, number]; thigh: number; shin: number }

/** turn: the crank's angle in radians. thigh and shin are angles in radians, for a bone drawn pointing right. */
export function leg(turn: number): Leg {
  const ankle: [number, number] = [HUB[0] - 3 + CRANK * Math.cos(turn), HUB[1] - 4.5 + CRANK * Math.sin(turn)];
  const dx = ankle[0] - HIP[0], dy = ankle[1] - HIP[1], d = Math.min(Math.hypot(dx, dy), 2 * BONE - 0.1), h = Math.sqrt(BONE * BONE - d * d / 4);
  const knee: [number, number] = [HIP[0] + dx / 2 + h * dy / d, HIP[1] + dy / 2 - h * dx / d];   // bends forward
  return { knee, ankle, thigh: Math.atan2(knee[1] - HIP[1], knee[0] - HIP[0]), shin: Math.atan2(ankle[1] - knee[1], ankle[0] - knee[0]) };
}
