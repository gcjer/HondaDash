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
