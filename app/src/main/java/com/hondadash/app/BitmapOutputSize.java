package com.hondadash.app;

/** Preserve source aspect ratio and avoid converting pixels that cannot fit the instrument. */
public final class BitmapOutputSize {
    private BitmapOutputSize() {}

    public static int[] fit(int width, int height, int targetWidth, int targetHeight) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("源尺寸无效");
        if (targetWidth <= 0 || targetHeight <= 0) return new int[]{width, height};
        // Cover the target so CROP retains enough detail too. Never upscale.
        double scale = Math.min(1d, Math.max((double) targetWidth / width, (double) targetHeight / height));
        return new int[]{Math.max(1, (int) Math.ceil(width * scale)),
                Math.max(1, (int) Math.ceil(height * scale))};
    }
}
