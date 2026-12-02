package com.hondadash.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** 「匹配 CarLife 比例」：把 16:9 的视频塞进仪表上报尺寸，得到不留黑边的画布。 */
public class CanvasRulesTest {

    private static final double SIXTEEN_NINE = 16.0 / 9.0;

    @Test public void portraitDashGetsAWideCanvasWithoutBars() {
        // 仪表 480×638（竖屏），CarLife 16:9 → 回 480×270
        assertArrayEquals(new int[]{480, 270}, CanvasRules.match(480, 638, SIXTEEN_NINE));
    }

    @Test public void wideDashIsWidthLimited() {
        assertArrayEquals(new int[]{1080, 608}, CanvasRules.match(1080, 680, SIXTEEN_NINE));
    }

    @Test public void tallDashIsHeightLimited() {
        // 上报 480×200 时高度优先，宽度按比例缩回来
        int[] size = CanvasRules.match(480, 200, SIXTEEN_NINE);
        assertEquals(200, size[1]);
        assertEquals(356, size[0]);
    }

    @Test public void resultIsAlwaysEven() {
        int[] size = CanvasRules.match(481, 639, SIXTEEN_NINE);
        assertEquals(0, size[0] % 2);
        assertEquals(0, size[1] % 2);
    }

    @Test public void fourThreeSourceStaysFourThree() {
        assertArrayEquals(new int[]{480, 360}, CanvasRules.match(480, 638, 4.0 / 3.0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void absurdAspectRejected() {
        CanvasRules.match(480, 638, 0.0001);
    }

    @Test(expected = IllegalArgumentException.class)
    public void tinyDashRejected() {
        CanvasRules.match(32, 32, SIXTEEN_NINE);
    }
}
