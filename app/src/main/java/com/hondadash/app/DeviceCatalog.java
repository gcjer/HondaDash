package com.hondadash.app;

/** Name families suggest a protocol; the P2P controller still verifies the full selected identity. */
public final class DeviceCatalog {
    private DeviceCatalog() {}
    public static boolean ninebotCandidate(String name) {
        return name!=null && name.matches("DIRECT-9c4h[A-Za-z0-9]{4,16}");
    }
    public static boolean zeehoCandidate(String name) {
        return name!=null && name.matches("ZEEHO-[A-Fa-f0-9]{6}");
    }
    /** 五羊本田 / 新大洲本田：仪表自建热点，手机直接加入，不走 Wi-Fi Direct 扫描，
     *  所以这里只是给"当前输出"列表用的宽松匹配，真实 SSID 待真机确认。 */
    public static boolean hondaCandidate(String name) {
        return name!=null && name.toLowerCase(java.util.Locale.ROOT)
                .matches("(?:nwf|nwz|sdh|wh|honda|wuyang|qy)[a-z0-9._-]*");
    }
    public static boolean tailingCandidate(String name) {
        return name!=null && name.matches("TL-DASH-[A-Fa-f0-9]{6}");
    }
}
