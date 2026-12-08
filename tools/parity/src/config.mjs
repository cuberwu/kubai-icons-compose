// Named tolerance configuration for pixel-by-pixel fidelity parity (R14, A8, A22).

export const PARITY_CONFIG = {
  /** Render square size in pixels (96px = 24dp @ 4x density / 32dp @ 3x density). */
  RENDER_SIZE_PX: 96,

  /** Default primary accent color for static parity checks. */
  DEFAULT_COLOR: '#5393FF',

  /**
   * Per-channel premultiplied RGBA tolerance (0..255).
   * Reference rasterizer resvg (tiny-skia) uses 4-level per-axis anti-aliasing
   * (step = 255 / 4 = 63.75), while Compose Desktop Skia uses analytical coverage AA.
   * Differences <= 64 on 1px silhouette boundaries correspond to a single tiny-skia AA quantum.
   */
  CHANNEL_TOLERANCE: 64,

  /**
   * Maximum fraction of pixels allowed to exceed CHANNEL_TOLERANCE (0.005 = 0.5% = 46/9216 px).
   */
  MAX_MISMATCH_RATIO: 0.005,

  /**
   * Hard per-channel difference threshold (0..255) that flags genuine geometry, mask,
   * join, clip, or color discrepancies (never exceeded by pure AA differences).
   */
  HARD_CHANNEL_TOLERANCE: 160,

  /**
   * Maximum pixels allowed to exceed HARD_CHANNEL_TOLERANCE.
   */
  MAX_HARD_MISMATCH_PIXELS: 4,

  /**
   * Maximum mean absolute error across all RGBA channels & pixels (0..255).
   * 1.6 / 255 = 0.63% overall image error ceiling.
   */
  MAX_MEAN_ABS_ERROR: 1.6,
};
