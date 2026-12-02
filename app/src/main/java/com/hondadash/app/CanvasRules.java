package com.hondadash.app;

/**
 * 回包画布的计算规则（纯函数，便于单测）。
 *
 * <p>仪表上报的是它整屏尺寸，而 CarLife 给的是另一套比例（实测 768×432 = 16:9）。
 * 「匹配 CarLife 比例」就是把视频比例塞进仪表上报尺寸里，得到一个不留黑边的画布。
 */
public final class CanvasRules {
    private CanvasRules() {}

    /** 在 reported 尺寸内放一个给定比例的最大偶数矩形。 */
    public static int[] match(int reportedWidth, int reportedHeight, double aspect) {
        if (reportedWidth < 64 || reportedHeight < 64) throw new IllegalArgumentException("仪表尺寸无效");
        if (aspect <= 0.1 || aspect >= 10) throw new IllegalArgumentException("比例无效");
        int width = Math.min(reportedWidth, (int) Math.round(reportedHeight * aspect));
        int height = (int) Math.round(width / aspect);
        if (height > reportedHeight) {
            height = reportedHeight;
            width = (int) Math.round(height * aspect);
        }
        width &= ~1;
        height &= ~1;
        return new int[]{Math.max(64, width), Math.max(64, height)};
    }
}
