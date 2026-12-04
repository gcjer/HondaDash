package com.hondadash.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class BitmapOutputSizeTest {
    @Test public void largeCarWithSourceIsConvertedNearInstrumentSize() {
        int[] out = BitmapOutputSize.fit(1920, 1140, 816, 480);
        assertArrayEquals(new int[]{816, 485}, out);
        assertTrue((long) out[0] * out[1] < 1920L * 1140 / 5);
    }
    @Test public void smallerSourceIsNeverUpscaled() {
        assertArrayEquals(new int[]{768, 432}, BitmapOutputSize.fit(768, 432, 816, 480));
    }
    @Test public void portraitSourceRetainsAspectForCrop() {
        assertArrayEquals(new int[]{480, 960}, BitmapOutputSize.fit(1080, 2160, 480, 624));
    }
    @Test public void defaultDecoderKeepsFullResolution() {
        assertArrayEquals(new int[]{1920, 1140}, BitmapOutputSize.fit(1920, 1140, 0, 0));
    }
}
