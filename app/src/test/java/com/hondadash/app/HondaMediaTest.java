package com.hondadash.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;

/** 本田 PXC 媒体协商：对齐、上限与回包字节都要和 iOS 端实车实现一致。 */
public class HondaMediaTest {

    private static byte[] config(int width, int height, int fps, int encoder, byte extension) {
        // 30 字节：12 字节头 + 17 字节保留 + 第 29 字节的扩展位（与 iOS captureConfiguration 一致）
        ByteBuffer body = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        body.putShort((short) width).putShort((short) height).putInt(fps).putInt(encoder);
        body.put(new byte[17]);
        body.put(extension);
        return body.array();
    }

    @Test public void reportedSizeIsAlignedToEven() {
        HondaMedia.Negotiated size = HondaMedia.parse(config(480, 638, 0, 2, (byte) 0), 0, 0);
        assertEquals(480, size.width());
        assertEquals(638, size.height());
        assertEquals(30, size.fps()); // 仪表报 0 时按 30 处理
    }

    @Test public void oddReportedHeightRoundsUp() {
        HondaMedia.Negotiated size = HondaMedia.parse(config(800, 385, 25, 2, (byte) 0), 0, 0);
        assertEquals(800, size.width());
        assertEquals(386, size.height());
        assertEquals(25, size.fps());
    }

    @Test public void nwf125IsCappedToProfileBoy() {
        // NWF125 上报 480×638，五羊本田预设上限 480×624（仪表显示缓冲约 432×528）
        HondaMedia.Negotiated size = HondaMedia.parse(config(480, 638, 0, 2, (byte) 0), 480, 624);
        assertEquals(480, size.width());
        assertEquals(624, size.height());
    }

    @Test public void capNeverEnlargesASmallerPanel() {
        HondaMedia.Negotiated size = HondaMedia.parse(config(480, 320, 30, 2, (byte) 0), 480, 624);
        assertEquals(480, size.width());
        assertEquals(320, size.height());
    }

    @Test public void encoderZeroFallsBackToTwoAndExtensionIsEchoed() {
        HondaMedia.Negotiated size = HondaMedia.parse(config(1024, 600, 30, 0, (byte) 7), 480, 624);
        assertEquals(2, size.encoder());
        assertEquals(7, size.extension());
        assertEquals(480, size.width()); // 上限同样生效
        assertEquals(600, size.height());
    }

    @Test public void shortConfigWithoutFpsOrEncoderStillParses() {
        byte[] body = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 800).putShort((short) 480).array();
        HondaMedia.Negotiated size = HondaMedia.parse(body, 0, 0);
        assertEquals(800, size.width());
        assertEquals(480, size.height());
        assertEquals(30, size.fps());
        assertEquals(2, size.encoder());
        assertEquals(0, size.extension());
    }

    @Test public void responseIsNineLittleEndianBytes() {
        byte[] response = HondaMedia.response(new HondaMedia.Negotiated(480, 624, 30, 2, (byte) 5));
        assertArrayEquals(new byte[]{
                2, 0, 0, 0,                 // encoder = 2
                (byte) 0xE0, 0x01,          // 480
                (byte) 0x70, 0x02,          // 624
                5                           // 扩展位
        }, response);
    }

    @Test(expected = IllegalArgumentException.class)
    public void absurdDimensionsAreRejected() {
        HondaMedia.parse(config(4096, 638, 30, 2, (byte) 0), 0, 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void truncatedConfigIsRejected() {
        HondaMedia.parse(new byte[]{1, 2}, 0, 0);
    }
}
