package com.hondadash.app;

/**
 * 本田 PXC 投屏参数。本分支只保留本田一种传输：
 * 仪表开热点 → 手机加入 → 手机监听 TCP 10920/10921/10922 → 探测 10930 → 仪表回连后逐帧拉画面。
 *
 * <p>{@code width}/{@code height} 是协商前的预设画布（也是排版兜底）；
 * {@code capWidth}/{@code capHeight} 是回给仪表的尺寸上限，0 表示「自动跟随仪表上报」。
 * 仪表显示缓冲比上报画布小的机型必须限死，否则黑屏（NWF125 就是这种）。
 */
public record StreamProfile(int width, int height, int fps, int bitrate, int capWidth, int capHeight, Scale scale) {

    /** FIT=留黑边；CROP=铺满居中裁；CROP_LEFT/CROP_RIGHT=铺满但保留左/右内容（裁掉另一侧）。 */
    public enum Scale { FIT, CROP, CROP_LEFT, CROP_RIGHT, STRETCH }

    /**
     * 本田仪表：**尺寸完全自适应**——回包尺寸始终等于仪表上报的尺寸（偶数对齐），
     * 不做任何机型专属硬上限。这里的 768×432 只是 CarLife 默认占位，不是「本田统一尺寸」；
     * 出画后把实际尺寸记下来（{@link LearnedSizes}），下次启动直接用真实尺寸/比例。
     */
    public static StreamProfile honda() {
        return new StreamProfile(768, 432, 30, 3_000_000, 0, 0, Scale.FIT);
    }

    public StreamProfile {
        if (width < 64 || height < 64 || width > 1920 || height > 1920
                || (long) width * height > 2073600 || width % 2 != 0 || height % 2 != 0)
            throw new IllegalArgumentException("画布须为 64–1920 之间的偶数，总像素不超过 1920×1080");
        if (fps < 5 || fps > 30) throw new IllegalArgumentException("帧率须为 5–30");
        if (bitrate < 250_000 || bitrate > 8_000_000) throw new IllegalArgumentException("码率须为 250–8000 kbps");
        if (capWidth < 0 || capHeight < 0 || capWidth % 2 != 0 || capHeight % 2 != 0
                || (capWidth == 0) != (capHeight == 0))
            throw new IllegalArgumentException("尺寸上限须同时为 0（自动）或偶数");
        if (capWidth > width || capHeight > height)
            throw new IllegalArgumentException("尺寸上限不能大于预设画布");
        if (scale == null) throw new IllegalArgumentException("缩放方式不能为空");
    }

    public String label() {
        return width + "×" + height + " / " + fps + "fps / " + bitrate / 1000 + "kbps"
                + (capWidth == 0 ? " / 自动尺寸" : "");
    }

    /** H.264 级别按宏块数与每秒宏块数计算（编码器配置用）。 */
    public static int avcLevel(int width, int height, int fps) {
        int w = (width + 15) / 16, h = (height + 15) / 16, mb = w * h;
        if (mb <= 1620 && mb * fps <= 40500 && w * w <= 1620 * 8 && h * h <= 1620 * 8) return 30;
        if (mb <= 3600 && mb * fps <= 108000 && w * w <= 3600 * 8 && h * h <= 3600 * 8) return 31;
        return 40;
    }

    /** 输出画面在画布中的位置，与 Android 无关以便单测。 */
    public float[] rect(int sourceWidth, int sourceHeight) {
        return rect(sourceWidth, sourceHeight, width, height);
    }

    /** 在指定可用画布（扣除仪表显示区域留白后）中的位置。 */
    public float[] rect(int sourceWidth, int sourceHeight, int canvasWidth, int canvasHeight) {
        return rectFor(scale, sourceWidth, sourceHeight, canvasWidth, canvasHeight);
    }

    /** 纯函数版本：绘制和触摸共用，避免两套 FIT/CROP 算法。 */
    public static float[] rectFor(Scale scale, int sourceWidth, int sourceHeight, int canvasWidth, int canvasHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0) throw new IllegalArgumentException("源尺寸无效");
        if (canvasWidth <= 0 || canvasHeight <= 0) throw new IllegalArgumentException("画布尺寸无效");
        if (scale == Scale.STRETCH) return new float[]{0, 0, canvasWidth, canvasHeight};
        boolean fit = scale == Scale.FIT;
        float ratio = fit
                ? Math.min((float) canvasWidth / sourceWidth, (float) canvasHeight / sourceHeight)
                : Math.max((float) canvasWidth / sourceWidth, (float) canvasHeight / sourceHeight);
        float rw = sourceWidth * ratio, rh = sourceHeight * ratio;
        float x = (canvasWidth - rw) / 2, y = (canvasHeight - rh) / 2;
        // 保留左侧 = 画面左边缘贴住画布左边；保留右侧 = 画面右边缘贴住画布右边
        if (scale == Scale.CROP_LEFT) x = 0f;
        if (scale == Scale.CROP_RIGHT) x = canvasWidth - rw;
        return new float[]{x, y, x + rw, y + rh};
    }
}
