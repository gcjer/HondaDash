package com.hondadash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrWifiTest {

    @Test
    fun parsesStandardWifiQr() {
        val wifi = QrWifi.parse("WIFI:T:WPA;S:MyNet;P:12345678;;")
        assertEquals("MyNet", wifi?.ssid)
        assertEquals("12345678", wifi?.password)
        assertEquals("WPA", wifi?.auth)
    }

    @Test
    fun handlesEscapedDelimiters() {
        val wifi = QrWifi.parse("WIFI:S:My\\;Net\\:5G;T:WPA;P:p\\\\assword;H:true;;")
        assertEquals("My;Net:5G", wifi?.ssid)
        assertEquals("p\\assword", wifi?.password)
    }

    @Test
    fun acceptsOpenNetwork() {
        val wifi = QrWifi.parse("WIFI:T:NOPASS;S:Dash-Open;;")
        assertEquals("Dash-Open", wifi?.ssid)
        assertTrue(wifi!!.isOpen)
    }

    @Test
    fun parsesUrlQuery() {
        val wifi = QrWifi.parse("https://example.com/pair?ssid=Cafe&pwd=12345678&auth=WPA")
        assertEquals("Cafe", wifi?.ssid)
        assertEquals("12345678", wifi?.password)
    }


    @Test
    fun parsesCarbitNwg150Link() {
        val wifi = QrWifi.parse(
            "http://www.carbit.com.cn/downsdk/740/741/_sdk?modelid=49905&sn=NFXB&action=9" +
                "&ssid=NWG150-4ee2e4&pwd=ca656cabc4&auth=wpa2-psk" +
                "&mac=DC%3A0D%3A30%3A92%3AB1%3AF9&name=NWG150-4ee2e4",
        )
        assertEquals("NWG150-4ee2e4", wifi?.ssid)
        assertEquals("ca656cabc4", wifi?.password)
        assertEquals("WPA", wifi?.auth)
    }

    @Test
    fun usesSsidNotNameForCarbitLink() {
        val wifi = QrWifi.parse(
            "http://www.carbit.com.cn/downsdk/738/739/_sdk?modelid=66660780&action=73" +
                "&ssid=DIRECT-go-SDH-827AC8&pwd=12345678&auth=WPA" +
                "&mac=fa%3Af6%3Ab7%3A82%3A7a%3Ac8&name=SDH-827AC8" +
                "&bm=DD%3A0D%3A30%3A9E%3AF2%3A96",
        )
        assertEquals("DIRECT-go-SDH-827AC8", wifi?.ssid)
        assertEquals("12345678", wifi?.password)
        assertEquals("WPA", wifi?.auth)
    }

    @Test
    fun acceptsWpaPskAuthWithoutSn() {
        val wifi = QrWifi.parse(
            "http://www.carbit.com.cn/downsdk/721/722/_sdk?modelid=37510&action=9" +
                "&ssid=DIRECT-NWF125-034269&pwd=12345678&auth=WPA-PSK&name=NWF125-034269",
        )
        assertEquals("DIRECT-NWF125-034269", wifi?.ssid)
        assertEquals("WPA", wifi?.auth)
    }

    @Test
    fun parsesNwt150Link() {
        val wifi = QrWifi.parse(
            "http://www.carbit.com.cn/downsdk/721/722/_sdk?modelid=66660766&action=73" +
                "&ssid=DIRECT-go-NWT150-B839A5&pwd=12345678&auth=WPA" +
                "&mac=96%3Aba%3A06%3Ab8%3A39%3Aa5&name=NWT150-B839A5" +
                "&bm=DD%3A0D%3A30%3A24%3AC4%3A07",
        )
        assertEquals("DIRECT-go-NWT150-B839A5", wifi?.ssid)
        assertEquals("WPA", wifi?.auth)
    }

    @Test
    fun fallsBackToNameOnlyWhenSsidIsMissing() {
        val wifi = QrWifi.parse("https://example.com/pair?name=Dash-5G&pwd=12345678&auth=WPA")
        assertEquals("Dash-5G", wifi?.ssid)
    }

    @Test
    fun parsesUrlQueryWithUrlEncoding() {
        val wifi = QrWifi.parse("http://192.168.1.1/?name=%E4%BA%94%E7%BE%8A%205G&password=12345678")
        assertEquals("五羊 5G", wifi?.ssid)
    }

    @Test
    fun rejectsNonWifiContent() {
        assertNull(QrWifi.parse("https://example.com"))
        assertNull(QrWifi.parse("just some text"))
        assertNull(QrWifi.parse(""))
    }

    @Test
    fun rejectsTooShortPassword() {
        assertNull(QrWifi.parse("WIFI:T:WPA;S:MyNet;P:1234567;;"))
        assertNull(QrWifi.parse("WIFI:T:WPA;S:;P:12345678;;"))
    }

    @Test
    fun rejectsOverlongSsid() {
        val ssid = "a".repeat(33)
        assertNull(QrWifi.parse("WIFI:T:WPA;S:$ssid;P:12345678;;"))
    }

    @Test
    fun distinguishesWpa3() {
        assertEquals("WPA3", QrWifi.parse("WIFI:T:WPA3;S:New;P:12345678;;")?.auth)
        assertEquals("WPA3", QrWifi.parse("WIFI:T:SAE;S:New;P:12345678;;")?.auth)
    }

    @Test
    fun acceptsWepLengths() {
        assertEquals("WEP", QrWifi.parse("WIFI:T:WEP;S:Old;P:abcde;;")?.auth)
        assertNull(QrWifi.parse("WIFI:T:WEP;S:Old;P:abcd;;"))
    }
}
