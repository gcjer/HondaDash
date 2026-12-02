package com.hondadash.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 两款本田预设、尺寸上限校验、排版与 AVC 级别。 */
public class StreamProfileTest {

    @Test public void twoHondaPresetsAreDistinct() {
        StreamProfile wuyang = StreamProfile.wuyang();
        StreamProfile sundiro = StreamProfile.sundiro();
        assertEquals(480, wuyang.width());
        assertEquals(624, wuyang.height());
        assertEquals(480, wuyang.capWidth());
        assertEquals(624, wuyang.capHeight());
        // 新大洲不限制回包尺寸，跟随仪表上报
        assertEquals(0, sundiro.capWidth());
        assertEquals(0, sundiro.capHeight());
        assertTrue(wuyang.label().contains("480×624"));
        assertTrue(sundiro.label().contains("自动尺寸"));
    }

    @Test public void bothPresetsShareRateAndBitrateTargets() {
        assertEquals(30, StreamProfile.wuyang().fps());
        assertEquals(30, StreamProfile.sundiro().fps());
        assertEquals(3_000_000, StreamProfile.wuyang().bitrate());
    }

    @Test public void fitLetterboxesAndKeepsAspect() {
        float[] rect = StreamProfile.wuyang().rect(848, 480);
        // 848×480 横屏放进 480×624 竖屏画布：宽度铺满、上下各留一条黑边
        assertEquals(0f, rect[0], 0.01f);
        assertEquals(480f, rect[2], 0.01f);
        assertEquals(271.7f, rect[3] - rect[1], 1f);
        assertEquals((624f - (rect[3] - rect[1])) / 2, rect[1], 1f);
    }

    @Test public void cropFillsAndExtendsPastBounds() {
        StreamProfile crop = new StreamProfile(480, 624, 30, 3_000_000, 0, 0, StreamProfile.Scale.CROP);
        float[] rect = crop.rect(848, 480);
        assertTrue(rect[0] < 0f);           // 左右被裁掉
        assertEquals(624f, rect[3] - rect[1], 0.5f); // 高度铺满
    }

    @Test public void stretchUsesWholeCanvas() {
        StreamProfile stretch = new StreamProfile(480, 624, 30, 3_000_000, 0, 0, StreamProfile.Scale.STRETCH);
        assertArrayEquals(new float[]{0, 0, 480, 624}, stretch.rect(848, 480), 0.01f);
    }

    @Test public void avcLevelAccountsForFrameRateAndMacroblockPadding() {
        assertEquals(30, StreamProfile.avcLevel(480, 624, 30));
        assertEquals(31, StreamProfile.avcLevel(1024, 480, 25)); // 1920 宏块，超出 Level 3
        assertEquals(31, StreamProfile.avcLevel(1280, 720, 30));
        assertEquals(40, StreamProfile.avcLevel(1920, 1080, 30));
    }

    @Test(expected = IllegalArgumentException.class)
    public void oddCanvasRejected() {
        new StreamProfile(481, 624, 30, 3_000_000, 0, 0, StreamProfile.Scale.FIT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void capWithoutItsPairRejected() {
        new StreamProfile(480, 624, 30, 3_000_000, 480, 0, StreamProfile.Scale.FIT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void capLargerThanCanvasRejected() {
        new StreamProfile(480, 480, 30, 3_000_000, 480, 624, StreamProfile.Scale.FIT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void excessivePixelsRejected() {
        new StreamProfile(1920, 1920, 30, 3_000_000, 0, 0, StreamProfile.Scale.FIT);
    }

    @Test(expected = IllegalArgumentException.class)
    public void absurdFpsRejected() {
        new StreamProfile(480, 624, 60, 3_000_000, 0, 0, StreamProfile.Scale.FIT);
    }
}
