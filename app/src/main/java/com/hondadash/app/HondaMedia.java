package com.hondadash.app;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 本田 PXC 媒体配置（命令 16）的解析与回包计算，抽成纯函数便于单测。
 *
 * <p>线上格式（小端，长度可变，抓包来自 iOS 端 App/PxcConnection.swift 的 captureConfiguration）：
 * <pre>
 *   0  u16 仪表上报宽度
 *   2  u16 仪表上报高度
 *   4  u32 参考帧率（可能为 0 / 缺省）
 *   8  u32 编码字段（0 视为 2）
 *   29 u8  扩展位（仅在长度 ≥30 时存在）
 * </pre>
 * 回包（命令 17）是 9 字节：u32 编码字段 + u16 宽 + u16 高 + u8 扩展位。
 */
public final class HondaMedia {
    private HondaMedia() {}

    public record Negotiated(int width, int height, int fps, int encoder, byte extension) {}

    public static Negotiated parse(byte[] payload, int capWidth, int capHeight) {
        if (payload == null || payload.length < 4) throw new IllegalArgumentException("仪表媒体配置缺少完整尺寸");
        ByteBuffer body = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        int reportedWidth = body.getShort() & 0xffff;
        int reportedHeight = body.getShort() & 0xffff;
        if (reportedWidth < 240 || reportedWidth > 1920 || reportedHeight < 240 || reportedHeight > 1080)
            throw new IllegalArgumentException("仪表媒体尺寸超出安全范围：" + reportedWidth + "×" + reportedHeight);
        int reportedFps = payload.length >= 8 ? body.getInt(4) : 0;
        int fps = reportedFps >= 1 && reportedFps <= 60 ? reportedFps : 30;
        int encoder = payload.length >= 12 ? body.getInt(8) : 2;
        if (encoder == 0) encoder = 2;
        byte extension = payload.length >= 30 ? payload[29] : 0;

        // 偶数对齐后，再套用预设的尺寸上限（仪表显示缓冲比上报画布小的机型必须限死）。
        int width = reportedWidth & ~1;
        int height = reportedHeight % 2 == 0 ? reportedHeight : reportedHeight + 1;
        if (capWidth > 0) width = Math.min(width, capWidth & ~1);
        if (capHeight > 0) height = Math.min(height, capHeight & ~1);
        return new Negotiated(width, height, fps, encoder, extension);
    }

    public static byte[] response(Negotiated negotiated) {
        return ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(negotiated.encoder())
                .putShort((short) negotiated.width())
                .putShort((short) negotiated.height())
                .put(negotiated.extension())
                .array();
    }
}
