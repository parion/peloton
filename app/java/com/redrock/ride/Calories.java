package com.redrock.ride;

/**
 * Calories burned riding, from measured work, body weight and time.
 *
 * Oxygen use comes from cycle-ergometer equations fitted against lab gas analysis, one per sex:
 *   men   (Latin 1993, MSSE 25:970):  VO2 ml/min = 1.9 x kgm/min + 3.5 x kg + 260
 *   women (Latin 1994, MSSE 26:642):  VO2 ml/min = 1.6 x kgm/min + 3.5 x kg + 205
 * Heart rate is deliberately not blended in: with real watts available it adds error, not accuracy.
 */
final class Calories {
    private static final double KGM_PER_WATT = 6.12;      // 1 W = 6.12 kgm/min
    private static final double KCAL_PER_ML = 0.00492;    // energy per ml of oxygen at a mixed fuel use (RER 0.90)

    /** Total calories, resting included. sex is "m", "f", or anything else for the midpoint of the two equations. */
    static double total(double joules, double seconds, double kg, String sex) {
        double men = 1.9 * KGM_PER_WATT * joules / 60 + 260 * seconds / 60, women = 1.6 * KGM_PER_WATT * joules / 60 + 205 * seconds / 60;
        double work = "m".equals(sex) ? men : "f".equals(sex) ? women : (men + women) / 2;
        return KCAL_PER_ML * work + resting(seconds, kg);
    }

    /** The part of the total you would have burned sitting still. */
    static double resting(double seconds, double kg) { return KCAL_PER_ML * 3.5 * kg * seconds / 60; }

    private Calories() { }
}
