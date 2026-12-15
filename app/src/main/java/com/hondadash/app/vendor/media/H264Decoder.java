// Derived from CarNine (c) 2026 xiaolu5hao, Apache-2.0. Modified for CarWithin. See bundled notices.
package com.hondadash.app.vendor.media;

import android.graphics.Bitmap;
import com.hondadash.app.BitmapOutputSize;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaFormat;

import java.nio.ByteBuffer;

/**
 * CarLife 车机侧收到的是标准 Annex-B H.264 字节流（首帧前带 SPS/PPS）。
 *
 * <p>这里用 <b>同步 MediaCodec + ByteBuffer 输出</b>（不依赖 Surface），把每帧解成 YUV，
 * 自己转成 {@link Bitmap} 交给界面绘制。之所以不用 Surface：
 * 之前直接渲染到 SurfaceView 时，屏幕全黑（Surface 在布局变化后失效而 MediaCodec 静默丢帧），
 * 软件路径能保证画面一定画得出来，而且顺便能算出平均亮度，用来判断“手机到底有没有在发画面”。
 */
public final class H264Decoder {

    public interface Listener {
        void onDecoderReady(int width, int height);

        void onFrameRendered(long totalFrames, int luminance);

        /**
         * 解好的一帧（ARGB_8888）。返回上一帧用过的 Bitmap 即可复用（可以为 null）：
         * 解码器下一帧会直接写进这个归还的缓冲，绘制方只要保证不再引用它就行。
         */
        Bitmap onBitmap(Bitmap bitmap);

        void onDecoderError(String message);
    }

    private static final int COLOR_FormatYUV420Flexible = 0x7F420888;

    private final Listener listener;
    private volatile long outputBounds;

    private MediaCodec codec;
    private MediaCodec.BufferInfo bufferInfo;
    private boolean started;
    private boolean released;
    private int width;
    private int height;

    private byte[] sps;
    private byte[] pps;

    private int[] argb;
    private Bitmap bitmap;
    private byte[] yRowBuf;
    private byte[] uRowBuf;
    private byte[] vRowBuf;
    private int[] yXMap;
    private int[] uXMap;
    private int[] vXMap;
    private long frameIndex;
    private int lastLuma = -1;

    public H264Decoder(Listener listener) {
        this(listener, 0, 0);
    }

    public H264Decoder(Listener listener, int maxBitmapWidth, int maxBitmapHeight) {
        this.listener = listener;
        setOutputSize(maxBitmapWidth, maxBitmapHeight);
    }

    public void setOutputSize(int width, int height) {
        outputBounds = ((long) Math.max(0, width) << 32) | (Math.max(0, height) & 0xffffffffL);
    }

    public boolean isStarted() {
        return started;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getLastLuma() {
        return lastLuma;
    }

    /** 送一帧（access unit）进来解码。 */
    public synchronized void feed(byte[] data, int offset, int length, long ptsUs, int fallbackWidth, int fallbackHeight) {
        if (released || data == null || length <= 0) {
            return;
        }
        try {
            if (!started) {
                if (!scanConfig(data, offset, length)) {
                    return; // 还没拿到 SPS/PPS：先丢帧
                }
                if (!startDecoder(fallbackWidth, fallbackHeight)) {
                    return;
                }
            }
            queue(data, offset, length, ptsUs);
            drain();
        } catch (Throwable t) {
            listener.onDecoderError("解码异常：" + t);
            release();
        }
    }

    // ------------------------------------------------------------ 初始化

    private boolean scanConfig(byte[] b, int off, int len) {
        int end = off + len - 4;
        for (int i = off; i < end; i++) {
            int nalStart;
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) {
                nalStart = i + 3;
            } else if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 0 && b[i + 3] == 1) {
                nalStart = i + 4;
            } else {
                continue;
            }
            if (nalStart >= off + len) {
                break;
            }
            int type = b[nalStart] & 0x1F;
            if (type == 7 && sps == null) {
                sps = sliceWithStartCode(b, i, nalStart, off + len);
            } else if (type == 8 && pps == null) {
                pps = sliceWithStartCode(b, i, nalStart, off + len);
            }
            if (sps != null && pps != null) {
                return true;
            }
        }
        return sps != null && pps != null;
    }

    /** 从起始码到下一个起始码之前的这段 NAL（含起始码）。 */
    private static byte[] sliceWithStartCode(byte[] b, int startCodeAt, int nalAt, int end) {
        int next = end;
        for (int i = nalAt + 1; i < end - 3; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && (b[i + 2] == 1 || (b[i + 2] == 0 && b[i + 3] == 1))) {
                next = i;
                break;
            }
        }
        byte[] out = new byte[next - startCodeAt];
        System.arraycopy(b, startCodeAt, out, 0, out.length);
        return out;
    }

    private boolean startDecoder(int fallbackWidth, int fallbackHeight) {
        try {
            codec = MediaCodec.createDecoderByType("video/avc");
            MediaFormat format = MediaFormat.createVideoFormat("video/avc",
                    Math.max(16, fallbackWidth), Math.max(16, fallbackHeight));
            format.setByteBuffer("csd-0", ByteBuffer.wrap(sps));
            format.setByteBuffer("csd-1", ByteBuffer.wrap(pps));
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 * 1024 * 1024);
            codec.configure(format, null, null, 0);
            codec.start();
            bufferInfo = new MediaCodec.BufferInfo();
            started = true;
            width = fallbackWidth;
            height = fallbackHeight;
            listener.onDecoderReady(fallbackWidth, fallbackHeight);
            return true;
        } catch (Throwable t) {
            listener.onDecoderError("解码器启动失败：" + t);
            release();
            return false;
        }
    }

    // ------------------------------------------------------------ 解码

    private void queue(byte[] data, int off, int len, long ptsUs) {
        int index = codec.dequeueInputBuffer(8000);
        if (index < 0) {
            drain();
            index = codec.dequeueInputBuffer(40000);
        }
        if (index < 0) {
            throw new IllegalStateException("解码器输入缓冲区超时");
        }
        ByteBuffer in = codec.getInputBuffer(index);
        if (in == null || in.capacity() < len) {
            throw new IllegalStateException("CarLife 视频帧大于解码器输入缓冲区");
        }
        in.clear();
        in.put(data, off, len);
        codec.queueInputBuffer(index, 0, len, ptsUs, 0);
    }

    private void drain() {
        // Decode every frame, but only convert the newest ready output. Intermediate buffers are
        // returned to MediaCodec without the expensive YUV -> Bitmap pass.
        int latestOut = -1;
        while (true) {
            int out = codec.dequeueOutputBuffer(bufferInfo, 0);
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat f = codec.getOutputFormat();
                width = f.getInteger(MediaFormat.KEY_WIDTH);
                height = f.getInteger(MediaFormat.KEY_HEIGHT);
                if (f.containsKey("crop-right") && f.containsKey("crop-bottom")) {
                    width = f.getInteger("crop-right") - (f.containsKey("crop-left") ? f.getInteger("crop-left") : 0) + 1;
                    height = f.getInteger("crop-bottom") - (f.containsKey("crop-top") ? f.getInteger("crop-top") : 0) + 1;
                }
                android.util.Log.d("CarNine/H264", "输出画布 " + width + "x" + height
                        + " color-format=" + f.getInteger(MediaFormat.KEY_COLOR_FORMAT));
                continue;
            }
            if (out < 0) {
                break;
            }
            if (bufferInfo.size > 0) {
                if (latestOut >= 0) {
                    codec.releaseOutputBuffer(latestOut, false);
                }
                latestOut = out;
            } else {
                codec.releaseOutputBuffer(out, false);
            }
        }
        if (latestOut >= 0) {
            try {
                if (render(latestOut)) {
                    frameIndex++;
                    listener.onFrameRendered(frameIndex, lastLuma);
                }
            } finally {
                codec.releaseOutputBuffer(latestOut, false);
            }
        }
    }

    /**
     * 把 YUV 输出直接按目标分辨率缩放并批量行拷贝转为 Bitmap（复用缓冲区）。
     * 目标尺寸仍按 {@link BitmapOutputSize} 计算，确保 CROP 模式保留足够像素。
     */
    private boolean render(int index) {
        Image image = null;
        try {
            image = codec.getOutputImage(index);
        } catch (Throwable ignored) {
        }
        if (image == null) {
            return false;
        }
        try {
            android.graphics.Rect crop = image.getCropRect();
            int w = crop.width();
            int h = crop.height();
            if (w <= 0 || h <= 0) {
                return false;
            }
            // Decode the bitstream normally, but only convert the pixels needed by the instrument.
            long bounds = outputBounds;
            int[] size = BitmapOutputSize.fit(w, h, (int) (bounds >>> 32), (int) bounds);
            int outWidth = size[0];
            int outHeight = size[1];
            ensureBitmap(outWidth, outHeight);
            if (bitmap == null) {
                return false;
            }

            Image.Plane[] planes = image.getPlanes();
            Image.Plane yp = planes[0];
            Image.Plane up = planes[1];
            Image.Plane vp = planes[2];
            int yPixStride = yp.getPixelStride();
            int uPixStride = up.getPixelStride();
            int vPixStride = vp.getPixelStride();
            ensureBuffers(w, yPixStride, uPixStride, vPixStride, outWidth, outHeight);
            lastLuma = convertYuv420ToArgb(
                    yp.getBuffer(), yp.getRowStride(), yPixStride,
                    up.getBuffer(), up.getRowStride(), uPixStride,
                    vp.getBuffer(), vp.getRowStride(), vPixStride,
                    crop.left, crop.top, w, h, outWidth, outHeight,
                    argb, yRowBuf, uRowBuf, vRowBuf, yXMap, uXMap, vXMap);
            bitmap.setPixels(argb, 0, outWidth, 0, 0, outWidth, outHeight);
            handOff(outWidth, outHeight);
            return true;
        } finally {
            image.close();
        }
    }

    /** 把这一帧交给绘制方，并取回可以复用的旧缓冲（零拷贝的关键）。 */
    private void handOff(int outWidth, int outHeight) {
        Bitmap out = bitmap;
        if (out == null) {
            return;
        }
        bitmap = null;
        Bitmap spare = listener.onBitmap(out);
        if (spare != null && !spare.isRecycled()
                && spare.getWidth() == outWidth && spare.getHeight() == outHeight) {
            bitmap = spare;
        }
    }

    public static int convertYuv420ToArgb(
            ByteBuffer yb, int yRowStride, int yPixStride,
            ByteBuffer ub, int uRowStride, int uPixStride,
            ByteBuffer vb, int vRowStride, int vPixStride,
            int cropLeft, int cropTop, int srcW, int srcH,
            int outW, int outH,
            int[] argb, byte[] yRowBuf, byte[] uRowBuf, byte[] vRowBuf,
            int[] yXMap, int[] uXMap, int[] vXMap) {
        if (srcW <= 0 || srcH <= 0 || outW <= 0 || outH <= 0) {
            return 0;
        }
        ByteBuffer yBuf = yb.duplicate();
        ByteBuffer uBuf = ub.duplicate();
        ByteBuffer vBuf = vb.duplicate();
        for (int ox = 0; ox < outW; ox++) {
            int sx = (int) (((long) ox * srcW) / outW);
            yXMap[ox] = sx * yPixStride;
            int uvx = ((cropLeft & 1) + sx) >> 1;
            uXMap[ox] = uvx * uPixStride;
            vXMap[ox] = uvx * vPixStride;
        }
        int yRowBytes = Math.max(1, (srcW - 1) * yPixStride + 1);
        int uvSrcW = ((cropLeft & 1) + srcW + 1) >> 1;
        int uRowBytes = Math.max(1, (uvSrcW - 1) * uPixStride + 1);
        int vRowBytes = Math.max(1, (uvSrcW - 1) * vPixStride + 1);
        int cropUvLeft = cropLeft >> 1;
        // Read exactly through the last visible sample. A short plane must never
        // leave bytes from the preceding row in the reusable buffers.
        long sumY = 0;
        int idx = 0;
        int lastUvRow = -1;
        for (int oy = 0; oy < outH; oy++) {
            int sy = (int) (((long) oy * srcH) / outH);
            int yStart = (cropTop + sy) * yRowStride + cropLeft * yPixStride;
            yBuf.position(yStart);
            yBuf.get(yRowBuf, 0, yRowBytes);
            int uvRow = (cropTop + sy) >> 1;
            if (uvRow != lastUvRow) {
                lastUvRow = uvRow;
                int uStart = uvRow * uRowStride + cropUvLeft * uPixStride;
                uBuf.position(uStart);
                uBuf.get(uRowBuf, 0, uRowBytes);
                int vStart = uvRow * vRowStride + cropUvLeft * vPixStride;
                vBuf.position(vStart);
                vBuf.get(vRowBuf, 0, vRowBytes);
            }
            for (int ox = 0; ox < outW; ox++) {
                int Y = yRowBuf[yXMap[ox]] & 0xFF;
                int U = uRowBuf[uXMap[ox]] & 0xFF;
                int V = vRowBuf[vXMap[ox]] & 0xFF;
                sumY += Y;
                argb[idx++] = yuv2rgb(Y, U, V);
            }
        }
        return (int) (sumY / ((long) outW * outH));
    }

    private void ensureBuffers(int srcW, int yPixStride, int uPixStride, int vPixStride, int outW, int outH) {
        if (bitmap == null || bitmap.isRecycled() || bitmap.getWidth() != outW || bitmap.getHeight() != outH) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        }
        if (argb == null || argb.length != outW * outH) {
            argb = new int[outW * outH];
        }
        if (yXMap == null || yXMap.length < outW) {
            yXMap = new int[outW];
            uXMap = new int[outW];
            vXMap = new int[outW];
        }
        int yRowBytes = Math.max(1, (srcW - 1) * yPixStride + 1);
        int uvSrcW = (srcW >> 1) + 1;
        int uRowBytes = Math.max(1, (uvSrcW - 1) * uPixStride + 1);
        int vRowBytes = Math.max(1, (uvSrcW - 1) * vPixStride + 1);
        if (yRowBuf == null || yRowBuf.length < yRowBytes) yRowBuf = new byte[yRowBytes];
        if (uRowBuf == null || uRowBuf.length < uRowBytes) uRowBuf = new byte[uRowBytes];
        if (vRowBuf == null || vRowBuf.length < vRowBytes) vRowBuf = new byte[vRowBytes];
    }

    /** 输出尺寸变化时复用/重建 bitmap 与 argb 数组。 */
    private void ensureBitmap(int w, int h) {
        if (bitmap == null || bitmap.isRecycled() || bitmap.getWidth() != w || bitmap.getHeight() != h) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
        if (argb == null || argb.length != w * h) {
            argb = new int[w * h];
        }
    }

    /** BT.601 limited range YUV → ARGB。 */
    private static int yuv2rgb(int y, int u, int v) {
        int c = y - 16;
        if (c < 0) {
            c = 0;
        }
        int d = u - 128;
        int e = v - 128;
        int r = (298 * c + 409 * e + 128) >> 8;
        int g = (298 * c - 100 * d - 208 * e + 128) >> 8;
        int b = (298 * c + 516 * d + 128) >> 8;
        r = clamp(r);
        g = clamp(g);
        b = clamp(b);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    public synchronized void release() {
        released = true;
        if (bitmap != null) {
            if (!bitmap.isRecycled()) bitmap.recycle();
            bitmap = null;
        }
        argb = null;
        yRowBuf = null;
        uRowBuf = null;
        vRowBuf = null;
        yXMap = null;
        uXMap = null;
        vXMap = null;
        started = false;
        if (codec != null) {
            try {
                codec.stop();
            } catch (Throwable ignored) {
            }
            try {
                codec.release();
            } catch (Throwable ignored) {
            }
            codec = null;
        }
    }
}
