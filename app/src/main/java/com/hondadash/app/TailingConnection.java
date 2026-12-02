package com.hondadash.app;

import android.os.Build;
import android.os.SystemClock;
import android.util.Base64;
import android.view.MotionEvent;

import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Cipher;

/**
 * PXC Android TCP 会话：台铃 4.3 寸、极核 6.2 寸、五羊本田 / 新大洲本田。
 *
 * <p>三家共用同一套拓扑（仪表开热点，手机监听 10920 视频 / 10921 媒体 / 10922 控制，
 * 再向 仪表:10930 发一次 0x70000010 探测，仪表回 {"status":true} 后主动回连三个端口），
 * 差异只在身份字段、媒体配置回包的尺寸与编码字段，以及本田特有的 SN 校验、
 * 日夜模式上报、首帧 8 字节 0x00 前缀。本田分支逐条对齐 iOS 端
 * CarWithin-wuyang 的 App/PxcConnection.swift（实车抓包确认的实现）。
 */
final class TailingConnection implements AutoCloseable {
    /** 仪表触摸回传（本田 NWZ 等带触摸的车机在媒体通道上报）。坐标已归一化。 */
    interface TouchSink { void touch(int action, float x, float y); }

    private static final int PORT_VIDEO = 10920, PORT_MEDIA = 10921, PORT_CONTROL = 10922, PORT_PROBE = 10930;

    private final P2pController.Route route;
    private final MirrorSession.Listener listener;
    private final StreamProfile profile;
    private final List<Closeable> resources = new CopyOnWriteArrayList<>();
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "pxc-touch");
        thread.setDaemon(true);
        return thread;
    });
    private final CountDownLatch identified = new CountDownLatch(1), videoArrived = new CountDownLatch(1), mediaStarted = new CountDownLatch(1);
    private final Semaphore frameRequests = new Semaphore(0);
    private String phoneId;
    private boolean videoPrefixSent;
    private volatile Socket reverseControl;
    private volatile TouchSink touchSink;

    private boolean zeeho() { return profile.transport() == StreamProfile.Transport.ZEEHO_TCP; }
    private boolean honda() { return profile.transport() == StreamProfile.Transport.HONDA_TCP; }
    private String brand() { return honda() ? "本田" : zeeho() ? "极核" : "台铃"; }

    private volatile boolean closed;
    private volatile Socket video;
    private volatile IOException failure;
    private final android.content.Context context;
    private KeyPair keys;
    private volatile String instrumentIdentity;
    private volatile byte[] signedIdentity;

    // 本田媒体协商结果（回包尺寸，镜像 iOS 的 negotiated）
    private volatile int mediaWidth = 480, mediaHeight = 624, mediaFps = 30;
    private volatile boolean configured;
    private int framesSent;

    // 本田触摸去抖（车机不发独立抬起码，静默 50ms 视为抬手）
    private float touchX, touchY;
    private long lastTouchDownAt, lastTouchEventAt;
    private ScheduledFuture<?> touchRelease;

    TailingConnection(android.content.Context context, P2pController.Route route, StreamProfile profile, MirrorSession.Listener listener) {
        this.context = context; this.route = route; this.profile = profile; this.listener = listener;
    }

    void touchSink(TouchSink sink) { touchSink = sink; }

    int mediaWidth() { return mediaWidth; }
    int mediaHeight() { return mediaHeight; }
    int mediaFps() { return mediaFps; }

    private <T extends Closeable> T track(T c) throws IOException {
        resources.add(c); if (closed) { c.close(); throw new IOException("PXC 会话已停止"); } return c;
    }

    void start() throws Exception {
        loadIdentity();
        // All listeners must exist before announcing the phone to the instrument.
        for (int port : new int[]{PORT_CONTROL, PORT_MEDIA, PORT_VIDEO}) {
            ServerSocket server = track(new ServerSocket());
            server.setReuseAddress(true);
            try { server.bind(new InetSocketAddress(route.local(), port)); }
            catch (BindException e) { throw new IOException(brand() + " TCP " + port + " 被占用，请退出官方 App 投屏后重试", e); }
            threads.execute(() -> accept(server, port));
        }
        listener.stats(brand() + " Wi-Fi 已连接 · 正在协商投屏会话");
        try (Socket s = outbound(PORT_PROBE)) {
            s.getOutputStream().write(TailingProtocol.message(0x70000010,
                    new JSONObject().put("phoneType", "Android").put("packageName", context.getPackageName()).toString()));
            TailingProtocol.Message reply = TailingProtocol.read(s.getInputStream(), zeeho() || honda());
            if (reply.command() != 0x70000011 || !json(reply).optBoolean("status")) throw new IOException("仪表未接受投屏连接请求");
        }
        listener.log(brand() + " 仪表同意投屏，等待它回连 10920/10921/10922");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!closed && failure == null && (identified.getCount() != 0 || videoArrived.getCount() != 0 || mediaStarted.getCount() != 0)) {
            if (System.nanoTime() >= deadline) throw new SocketTimeoutException(brand() + "会话未就绪，请确认仪表停在「手机互联」页面并退出官方投屏；必要时重新连接仪表");
            Thread.sleep(50);
        }
        check();
        listener.log(brand() + " 投屏会话已就绪" + (honda() ? "：" + mediaWidth + "×" + mediaHeight + "@" + mediaFps : "：TCP10920，等待逐帧反馈"));
    }

    private void loadIdentity() throws Exception {
        synchronized (TailingConnection.class) {
            android.content.SharedPreferences prefs = context.getSharedPreferences("tailing_identity", android.content.Context.MODE_PRIVATE);
            String pub = prefs.getString("public", null), priv = prefs.getString("private", null);
            if (pub != null && priv != null) {
                KeyFactory f = KeyFactory.getInstance("RSA");
                keys = new KeyPair(f.generatePublic(new X509EncodedKeySpec(Base64.decode(pub, Base64.NO_WRAP))),
                        f.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(priv, Base64.NO_WRAP))));
            } else {
                KeyPairGenerator g = KeyPairGenerator.getInstance("RSA"); g.initialize(1024); keys = g.generateKeyPair();
            }
            phoneId = prefs.getString("phone_id", null); if (phoneId == null) phoneId = UUID.randomUUID().toString();
            if (!prefs.edit().putString("public", Base64.encodeToString(keys.getPublic().getEncoded(), Base64.NO_WRAP))
                    .putString("private", Base64.encodeToString(keys.getPrivate().getEncoded(), Base64.NO_WRAP)).putString("phone_id", phoneId).commit())
                throw new IOException("无法保存本机投屏身份");
        }
    }

    private Socket outbound(int port) throws IOException {
        Socket s = track(new Socket()); if (route.network() != null) route.network().bindSocket(s);
        s.bind(new InetSocketAddress(route.local(), 0)); s.connect(new InetSocketAddress(route.remote(), port), 3000); s.setSoTimeout(3000); return s;
    }

    private void accept(ServerSocket server, int port) {
        try {
            while (!closed) {
                Socket s = track(server.accept());
                if (!route.remote().equals(s.getInetAddress())) { s.close(); continue; }
                s.setTcpNoDelay(true); s.setSoTimeout(10000);
                if (port == PORT_VIDEO) {
                    if (video != null) { s.close(); continue; }
                    video = s; videoArrived.countDown();
                } else threads.execute(() -> handle(s, port));
            }
        } catch (Exception e) { fail(e); }
    }

    private void handle(Socket s, int port) {
        try {
            if (port == PORT_MEDIA) { auxiliary(s); return; }
            InputStream in = s.getInputStream(); OutputStream out = s.getOutputStream();
            while (!closed) {
                TailingProtocol.Message m = TailingProtocol.read(in, zeeho() || honda());
                if (honda()) { handleHondaControl(s, m); continue; }
                int cmd = m.command(); String response = null; boolean reply = true;
                switch (cmd) {
                    case 0x10000: case 0x20000: case 0x10740: case 0x10040: case 0x70000000: break;
                    case 0x10690: case 0x10780: case 0x103e0:
                        if (!zeeho()) throw new IOException("意外的 PXC 能力消息");
                        break;
                    case 0x0: case 0x20591: case 0x70000001: reply = false; break;
                    case 0x10010:
                        JSONObject info = json(m);
                        String name = info.optString("HUName");
                        if (zeeho() ? !route.target().name().equals(name)
                                || !DeviceCatalog.zeehoCandidate(name) || !info.optBoolean("supportScreenMirroring")
                                : !"TL-DASH-V2".equals(name))
                            throw new IOException("仪表身份或投屏能力与所选配置不一致");
                        String huid = info.optString("HUID"); if (huid.isEmpty()) throw new IOException("仪表未提供会话身份");
                        instrumentIdentity = huid; response = phoneInfo(huid); identified.countDown(); listener.log(brand() + "能力已核对：" + name); break;
                    case 0x10450: response = timePayload(); break;
                    case 0x80000010: reply = false; break;
                    case 0x20021: case 0x20031: reply = false; break; // Responses, never requests.
                    default: throw new IOException("未支持的 " + brand() + " 协商命令 0x" + Integer.toHexString(cmd));
                }
                if (reply) sendControl(s, cmd + 1, response);
                if (cmd == 0x20000 && zeeho()) {
                    reverseControl = s;
                    sendControl(s, 0x20590, "{\"control\":1}");
                    threads.execute(() -> zeehoKeepalive(s));
                } else if (cmd == 0x20000) {
                    sendControl(s, 0x20490, "{\"status\":0}");
                    sendControl(s, 0x20020, display(2));
                    // Full-frame mirroring uses SAME mode while the host's native navigation UI is backgrounded.
                    sendControl(s, 0x20030, display());
                    sendControl(s, 0x20050, null);
                    sendControl(s, 0x205a0, "{\"isMaskVisible\":false}");
                    // Reverse control receives replies, not the instrument's primary-channel heartbeats.
                    // Keep it active as in the successful capture, even for a static image source.
                    threads.execute(() -> {
                        try { while (!closed && !s.isClosed()) { Thread.sleep(2000); sendControl(s, 0x20030, display()); } }
                        catch (Exception e) { fail(e); }
                    });
                }
            }
        } catch (Exception e) { fail(e); }
    }

    // ------------------------------------------------------------ 本田控制面

    private void handleHondaControl(Socket s, TailingProtocol.Message m) throws Exception {
        int cmd = m.command();
        switch (cmd) {
            case 0x10010: hondaClientInfo(s, m); return;
            case 0x10450: sendControl(s, cmd + 1, timePayload()); return;
            case 0x103e0: hondaSerial(s, m); return;
            case 0x10200: hondaNightMode(s, m); return;
            // 只收不回：回复会形成往返循环（与 iOS 实现一致）。
            case 0x0: case 0x20021: case 0x20031: case 0x204c1: case 0x20491:
            case 0x20051: case 0x20591: case 0x205a1: case 0x70000001: case 0x80000010:
                return;
            default:
                // NWF125 会额外下发 0x104a0 / 0x10430 等，缺应答后约 10 秒停止拉帧。
                listener.log(brand() + " 控制命令 0x" + Integer.toHexString(cmd) + "（" + m.payload().length + " 字节），已回 +1");
                sendControl(s, cmd + 1, null);
        }
    }

    private void hondaClientInfo(Socket s, TailingProtocol.Message m) throws Exception {
        JSONObject info = json(m);
        String name = info.optString("HUName", info.optString("huName", "-"));
        String huid = info.optString("HUID", info.optString("huid", ""));
        if (huid.isEmpty()) throw new IOException("仪表自报身份缺少 HUID");
        instrumentIdentity = huid;
        sendControl(s, m.command() + 1, phoneInfo(huid));
        identified.countDown();
        listener.log(brand() + " 仪表型号=" + name + " HUID=" + huid
                + " channel=" + info.optString("channel", "-") + " flavor=" + info.optString("flavor", "-") + "，已回应本机 RSA 身份");
    }

    /** SN 校验：先回 +1 空应答，再主动下发 0x201c0 结果。 */
    private void hondaSerial(Socket s, TailingProtocol.Message m) throws Exception {
        JSONObject object = json(m);
        String sn = object.optString("sn");
        listener.log(brand() + " SN 校验：" + new String(m.payload(), StandardCharsets.UTF_8));
        sendControl(s, m.command() + 1, null);
        sendControl(s, 0x201c0, new JSONObject().put("isOk", true).put("errCode", 0)
                .put("errMsg", "").put("id", sn).put("client_set", "easy_conn").toString());
        listener.log(brand() + " → SN 校验通过");
    }

    /** NWZ 等带触摸的本田车机上报日夜模式。Android 侧只记录，界面不跟随。 */
    private void hondaNightMode(Socket s, TailingProtocol.Message m) throws Exception {
        JSONObject object = json(m);
        if (object.has("night")) listener.log(brand() + " 仪表切换为" + (object.optBoolean("night") ? "夜间" : "白天") + "外观");
        sendControl(s, m.command() + 1, null);
    }

    private String timePayload() throws Exception {
        long time = System.currentTimeMillis();
        return new JSONObject().put("time", time).put("currentTime", time + TimeZone.getDefault().getOffset(time))
                .put("currentTimeZone", TimeZone.getDefault().getID()).toString();
    }

    private void zeehoKeepalive(Socket s) {
        try {
            while (!closed && !s.isClosed()) {
                Thread.sleep(1000);
                if (!closed) sendControl(s, 0x70000000, null);
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (IOException e) { fail(e); }
    }

    private void sendControl(Socket s, int command, String json) throws IOException {
        synchronized (s) { s.getOutputStream().write(TailingProtocol.message(command, json)); s.getOutputStream().flush(); }
    }

    private String display() throws Exception { return display(1); }

    private String display(int mode) throws Exception {
        android.view.WindowManager windows = context.getSystemService(android.view.WindowManager.class);
        android.view.Display display = windows.getDefaultDisplay();
        android.graphics.Point size = new android.graphics.Point();
        display.getRealSize(size);
        int[] phone = {size.x, size.y, display.getRotation()};
        int width = mode == 2 ? Math.min(phone[0], phone[1]) : phone[0], height = mode == 2 ? Math.max(phone[0], phone[1]) : phone[1];
        return new JSONObject().put("displayRotation", mode == 2 ? 0 : phone[2]).put("width", width).put("height", height)
                .put("enableAccessibility", false).put("enableAOAHid", false).put("mode", mode).toString();
    }

    private static JSONObject json(TailingProtocol.Message m) throws Exception {
        return new JSONObject(new String(m.payload(), StandardCharsets.UTF_8));
    }

    private String phoneInfo(String huid) throws Exception {
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding"); rsa.init(Cipher.ENCRYPT_MODE, keys.getPrivate());
        byte[] identity = huid.getBytes(StandardCharsets.UTF_8); if (identity.length > 117) throw new IOException("仪表身份长度异常");
        signedIdentity = rsa.doFinal(identity);
        JSONObject j = new JSONObject().put("pxcVersion", "1.0.2").put("phoneUUID", phoneId).put("phoneBrand", Build.BRAND).put("phoneModel", Build.MODEL)
                .put("phoneOsVersion", Integer.toString(Build.VERSION.SDK_INT)).put("phoneOs", "Android").put("package", context.getPackageName())
                .put("versionCode", BuildConfig.VERSION_CODE).put("token", 0).put("pubkey", Base64.encodeToString(keys.getPublic().getEncoded(), Base64.NO_WRAP))
                .put("encryptedHUID", Base64.encodeToString(signedIdentity, Base64.NO_WRAP)).put("bluetoothName", "");
        if (honda()) {
            // 本田按 iOS 端实车抓包：supportFunction=0、要 I 帧能力、带 App 指纹。
            j.put("supportH264IFrame", true).put("supportFunction", 0).put("appVersionFingerPrint", "hondadash");
        } else if (zeeho()) {
            j.put("supportH264IFrame", true).put("supportFunctionEx", 1073741952);
        } else {
            j.put("supportH264IFrame", false).put("supportFunction", 128);
        }
        return j.toString();
    }

    // ------------------------------------------------------------ 媒体面

    private void auxiliary(Socket s) throws Exception {
        InputStream in = s.getInputStream(); OutputStream out = s.getOutputStream();
        boolean configuredLocal = false; s.setSoTimeout(0);
        while (!closed) {
            TailingProtocol.Auxiliary request = TailingProtocol.readAuxiliary(in);
            int command = request.command(), token = request.token(); byte[] payload = request.payload();
            if (honda()) { hondaMedia(s, out, command, token, payload, configuredLocal); configuredLocal = configured; continue; }
            switch (command) {
                case 16:
                    if (payload.length < 32) throw new IOException("台铃媒体配置过短");
                    int dimensions = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    int expected = zeeho() ? (488 << 16 | 1024) : (272 << 16 | 480);
                    if (dimensions != expected) throw new IOException("仪表媒体参数与配置不符：" + (dimensions & 65535) + "×" + (dimensions >>> 16));
                    if (!identified.await(5, TimeUnit.SECONDS)) throw new IOException("媒体配置早于有效仪表身份");
                    byte[] echoed = Base64.decode(Arrays.copyOfRange(payload, 32, payload.length), Base64.DEFAULT);
                    if (!Arrays.equals(echoed, signedIdentity)) throw new IOException("台铃媒体身份回显不匹配");
                    Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding"); rsa.init(Cipher.DECRYPT_MODE, keys.getPublic());
                    if (!instrumentIdentity.equals(new String(rsa.doFinal(echoed), StandardCharsets.UTF_8))) throw new IOException("台铃媒体身份校验失败");
                    byte[] response = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(zeeho() ? 2 : 1)
                            .putShort((short) profile.width()).putShort((short) profile.height()).array();
                    out.write(TailingProtocol.auxiliary(17, token, response)); out.flush(); configuredLocal = true; configured = true;
                    listener.log("台铃媒体配置已回应：" + payload.length + "字节，身份回显核对通过"); break;
                case 112:
                    if (!configuredLocal) throw new IOException("仪表在媒体配置前请求启动");
                    out.write(TailingProtocol.auxiliary(113, token, null)); out.flush(); mediaStarted.countDown();
                    listener.log("台铃媒体启动请求0x70已回应0x71"); break;
                case 64:
                    out.write(TailingProtocol.auxiliary(65, token, null)); out.flush(); break;
                case 48:
                    out.write(TailingProtocol.auxiliary(49, token, ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(5002).putInt(1).array())); out.flush(); break;
                case 96:
                    // Only the captured single-frame pull mode is implemented; no movie credits.
                    out.write(TailingProtocol.auxiliary(97, token, "{\"supportFunction\":0}".getBytes(StandardCharsets.UTF_8))); out.flush(); break;
                case 32: break; // Do not execute screen touch commands.
                default:
                    out.write(TailingProtocol.auxiliary(32514, token, null)); out.flush();
                    listener.log("台铃配套通道暂不支持0x" + Integer.toHexString(command)); break;
            }
        }
    }

    /**
     * 本田媒体通道，逐条对应 iOS PxcConnection.media()：
     * <ul>
     *   <li>16 采集配置：u16 宽 + u16 高 + 可选 u32 帧率 + u32 编码字段，回 17 带 9 字节（含第 30 字节的扩展位）；</li>
     *   <li>48 版本 → 回 49（u32 3, u32 1）；64 心跳 → 回 65 空包；96 扩展配置 → 回 97 {"state":0}；</li>
     *   <li>112 开流 → 回 113；114 逐帧拉取 → 不回复，只放行一帧；</li>
     *   <li>32 触摸（NWZ 等带触摸车机）→ 转成 MotionEvent 交给 CarLife 触控通道。</li>
     * </ul>
     */
    private void hondaMedia(Socket s, OutputStream out, int command, int token, byte[] payload, boolean configuredLocal) throws Exception {
        switch (command) {
            case 16: {
                HondaMedia.Negotiated negotiated;
                try {
                    negotiated = HondaMedia.parse(payload, profile.width(), profile.height());
                } catch (IllegalArgumentException e) {
                    throw new IOException(e.getMessage(), e);
                }
                if (configured && (negotiated.width() != mediaWidth || negotiated.height() != mediaHeight))
                    throw new IOException("仪表会话内媒体尺寸发生变化，请重新连接");
                out.write(TailingProtocol.auxiliary(17, token, HondaMedia.response(negotiated))); out.flush();
                mediaWidth = negotiated.width(); mediaHeight = negotiated.height();
                mediaFps = negotiated.fps(); configured = true;
                listener.log("本田仪表要求 " + (payload.length >= 4
                        ? ((payload[1] & 0xff) << 8 | (payload[0] & 0xff)) + "×" + ((payload[3] & 0xff) << 8 | (payload[2] & 0xff))
                        : "?") + "，帧率参考=" + negotiated.fps() + "，编码字段=" + negotiated.encoder()
                        + " → 回 17（" + mediaWidth + "×" + mediaHeight + "）");
                break;
            }
            case 48:
                out.write(TailingProtocol.auxiliary(49, token, ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(3).putInt(1).array()));
                out.flush();
                break;
            case 64:
                out.write(TailingProtocol.auxiliary(65, token, null)); out.flush(); break;
            case 96:
                out.write(TailingProtocol.auxiliary(97, token, "{\"state\":0}".getBytes(StandardCharsets.UTF_8))); out.flush();
                listener.log("本田扩展采集配置 " + payload.length + " 字节 → 回 97"); break;
            case 112:
                if (!configuredLocal && !configured) throw new IOException("仪表在媒体配置前请求开流");
                out.write(TailingProtocol.auxiliary(113, token, null)); out.flush(); mediaStarted.countDown();
                listener.log("本田仪表要求开流，已回 113（等待逐帧拉画面）"); break;
            case 114:
                frameRequests.release(); break;
            case 32:
                hondaTouch(payload); break;
            default:
                listener.log("本田媒体通道未命名命令 " + command + "（" + payload.length + " 字节）");
        }
    }

    /**
     * 仪表触摸：u16 action + u16 x + u16 y + …；action 1=按下，2/3=移动（车机不发独立抬起码）。
     * 与 iOS 端一致：100ms 内的重复按下只算一次，位置没变不重发，静默 50ms 视为抬手。
     */
    private void hondaTouch(byte[] payload) {
        TouchSink sink = touchSink;
        if (sink == null || payload.length < 6) return;
        ByteBuffer body = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        int action = body.getShort() & 0xffff;
        int rawX = body.getShort() & 0xffff, rawY = body.getShort() & 0xffff;
        float x = Math.max(0f, Math.min(1f, rawX / (float) Math.max(1, mediaWidth)));
        float y = Math.max(0f, Math.min(1f, rawY / (float) Math.max(1, mediaHeight)));
        long now = SystemClock.elapsedRealtime();
        if (action == 1) {
            if (now - lastTouchDownAt > 100) {
                sink.touch(MotionEvent.ACTION_DOWN, x, y);
                touchX = x; touchY = y;
            }
            lastTouchDownAt = now;
        } else if (Math.abs(x - touchX) > 0.001f || Math.abs(y - touchY) > 0.001f) {
            sink.touch(MotionEvent.ACTION_MOVE, x, y);
            touchX = x; touchY = y;
        }
        lastTouchEventAt = now;
        scheduleTouchRelease();
    }

    private void scheduleTouchRelease() {
        if (touchSink == null) return;
        if (touchRelease != null) touchRelease.cancel(false);
        touchRelease = scheduler.schedule(() -> {
            TouchSink sink = touchSink;
            if (sink != null && SystemClock.elapsedRealtime() - lastTouchEventAt >= 45) sink.touch(MotionEvent.ACTION_UP, touchX, touchY);
        }, 50, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------ 逐帧发送

    void send(byte[] jpeg) throws IOException {
        check(); Socket s = video; if (s == null) throw new IOException("台铃视频通道未连接");
        s.setSoTimeout(5000);
        TailingProtocol.Auxiliary request = TailingProtocol.readAuxiliary(s.getInputStream());
        if (request.command() != 114 || request.payload().length != 0) throw new IOException("台铃逐帧请求格式不匹配");
        TailingProtocol.writeJpeg(s.getOutputStream(), jpeg);
    }

    void sendAvc(byte[] annexB) throws IOException {
        check();
        Socket s = video;
        if (s == null) throw new IOException("极核视频通道未连接");
        s.setSoTimeout(5000);
        if (!TailingProtocol.feedback(TailingProtocol.exact(s.getInputStream(), 8)))
            throw new IOException("极核逐帧请求格式不匹配");
        OutputStream out = s.getOutputStream();
        if (!videoPrefixSent) { out.write(new byte[8]); videoPrefixSent = true; }
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(annexB.length).array());
        out.write(annexB);
        out.flush();
    }

    /** 本田：114 拉取请求走媒体通道，视频通道只写不回读；第一帧前带 8 字节 0x00（NWF125 实测需要）。 */
    void sendHondaAvc(byte[] annexB) throws IOException {
        check();
        Socket s = video;
        if (s == null) throw new IOException("本田视频通道未连接");
        if (annexB.length <= 4 || annexB.length > 8 * 1024 * 1024) throw new IOException("H.264 帧无效或过长");
        if (!awaitFrameRequest(10_000)) throw new IOException("等待仪表逐帧拉取画面超时");
        try {
            OutputStream out = s.getOutputStream();
            if (!videoPrefixSent) { out.write(new byte[8]); videoPrefixSent = true; }
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(annexB.length).array());
            out.write(annexB);
            out.flush();
        } catch (IOException e) {
            fail(e);
            throw e;
        }
        framesSent++;
        if (framesSent <= 5 || framesSent % 60 == 0) listener.log(brand() + " 第 " + framesSent + " 帧 " + annexB.length + " 字节已送");
    }

    private boolean awaitFrameRequest(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!closed && failure == null) {
            long left = deadline - SystemClock.elapsedRealtime();
            if (left <= 0) return false;
            try {
                if (frameRequests.tryAcquire(Math.min(left, 200), TimeUnit.MILLISECONDS)) return true;
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
        return false;
    }

    void cancelVideoRead() {
        Socket socket = video;
        // Wake a blocked frame request. The session worker still owns the control channel.
        if (socket != null) try { socket.shutdownInput(); } catch (IOException ignored) {}
    }

    void finishMedia() {
        Socket control = reverseControl;
        if (!closed && control != null) try { sendControl(control, 0x20590, "{\"control\":0}"); }
        catch (IOException ignored) {}
    }

    private void check() throws IOException { if (failure != null) throw failure; if (closed) throw new IOException("PXC 会话已停止"); }

    private void fail(Exception e) {
        if (!closed) {
            failure = e instanceof IOException ? (IOException) e : new IOException(e);
            listener.log(brand() + " 会话失败：" + failure.getMessage());
            close();
        }
    }

    @Override public void close() {
        closed = true;
        for (Closeable c : resources) try { c.close(); } catch (IOException ignored) {}
        threads.shutdownNow();
        scheduler.shutdownNow();
    }
}
