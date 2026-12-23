// Expressive haptic feedback palette with distinct physical impressions per gesture.

function vib(pattern: number | number[]) {
  try {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(pattern);
    }
  } catch {
    // Unsupported in this browser/device
  }
}

export const haptics = {
  /** Crisp double-latch feel: light click followed by a firmer lock-in beat. */
  bookmarkAdd: () => vib([10, 30, 18]),
  /** Single gentle release pulse: unmistakably softer and distinct from adding. */
  bookmarkRemove: () => vib([20]),
  /** Tiny crisp tick for segmented controls, speed/voice cycling, and A-/A+. */
  segmentTick: () => vib([6]),
  /** Light tap when opening stories, tabs, or sheets. */
  cardTap: () => vib([9]),
  /** Assertive confirm feel when triggering refresh or narration. */
  confirm: () => vib([12, 22, 10]),
  /** Calm double settle pulse when fresh headlines arrive. */
  refreshDone: () => vib([7, 16, 7]),
  /** Distinct toggle feel. */
  toggle: (on: boolean) => (on ? vib([8, 18, 14]) : vib([14])),
};
