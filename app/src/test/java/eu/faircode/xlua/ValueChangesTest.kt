/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2026 akano12
 */

package eu.faircode.xlua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// What an opened row of the log shows of two long texts
class ValueChangesTest {
    private fun wifi(ssid: String, bssid: String, ip: String, id: String) =
        "SSID: $ssid, BSSID: $bssid, MAC: 02:00:00:00:00:00, IP: $ip, Security type: 2, Supplicant state: COMPLETED, " +
                "RSSI: -53, Link speed: 144Mbps, Net ID: $id, Metered hint: false, score: 60, FQDN: <none>"

    private fun of(real: String, fake: String): ValueChanges {
        val changes = ValueChanges.of(real, fake)!!
        // Nothing of a text is lost, since the sheet shows all of it
        assertEquals(real, changes.parts.joinToString("") { it.real })
        assertEquals(fake, changes.parts.joinToString("") { it.fake })
        return changes
    }

    private fun texts(changes: ValueChanges) = changes.changes.map { "${it.label}|${it.real.trim()}|${it.fake.trim()}" }

    @Test
    fun onlyTheFieldsWhichDiffer() {
        val changes = of(
            wifi("\"Home 5G\"", "3c:84:6a:1f:22:90", "/192.0.2.20", "7"),
            wifi("<unknown ssid>", "02:00:00:00:00:00", "null", "-1")
        )
        assertEquals(
            listOf(
                "SSID|\"Home 5G\"|<unknown ssid>", "BSSID|3c:84:6a:1f:22:90|02:00:00:00:00:00",
                "IP|/192.0.2.20|null", "Net ID|7|-1"
            ), texts(changes)
        )
        assertTrue(changes.complete)

        val one = of(wifi("<unknown ssid>", "02:00:00:00:00:00", "/192.0.2.20", "-1"), wifi("<unknown ssid>", "02:00:00:00:00:00", "null", "-1"))
        assertEquals(listOf("IP|/192.0.2.20|null"), texts(one))
    }

    // LinkProperties has only spaces between its fields, and leaves some of them out
    @Test
    fun fieldsWithoutSeparators() {
        val changes = of(
            "{InterfaceName: wlan0 LinkAddresses: [ 192.0.2.20/24 ] DnsAddresses: [ /192.0.2.1 ] Domains: home.example MTU: 1500 " +
                    "ServerAddress: /192.0.2.1 TcpBufferSizes: 1,2,3 Routes: [ 0.0.0.0/0 ]}",
            "{InterfaceName: wlan0 LinkAddresses: [ ] DnsAddresses: [ ] Domains: null MTU: 1500 TcpBufferSizes: 1,2,3 Routes: [ ]}"
        )
        assertEquals(
            listOf(
                "LinkAddresses|192.0.2.20/24|", "DnsAddresses|/192.0.2.1|", "Domains|home.example|null",
                "|ServerAddress: /192.0.2.1|", "Routes|0.0.0.0/0|"
            ), texts(changes)
        )
    }

    @Test
    fun fieldsWithAnEqualsSign() {
        val changes = of(
            "NetworkRegistrationInfo{ domain=PS transportType=WWAN cellIdentity=CellIdentityLte:{ mCi=1234 mPci=5 } voiceSpecificInfo=null}",
            "NetworkRegistrationInfo{ domain=PS transportType=WWAN cellIdentity=null voiceSpecificInfo=null}"
        )
        assertEquals(listOf("cellIdentity|CellIdentityLte:{ mCi=1234 mPci=5 }|null"), texts(changes))
    }

    @Test
    fun partsWithoutAName() {
        val changes = of(
            "Mozilla/5.0 (Linux; Android 16; Pixel 9 Build/BP2A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Safari/537.36",
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Safari/537.36"
        )
        assertEquals(listOf("|16; Pixel 9 Build/BP2A)|10; K)"), texts(changes))
    }

    @Test
    fun shortDifferentAndEqualValuesHaveNone() {
        val text = wifi("a", "b", "c", "d")
        assertNull(ValueChanges.of("Vodafone", "T-Mobile"))
        assertNull(ValueChanges.of(text, "null"))
        assertNull(ValueChanges.of(text, null))
        assertNull(ValueChanges.of(null, text))
        assertNull(ValueChanges.of(text, "one two three four five six seven eight nine ten eleven"))
        assertNull(ValueChanges.of(text, text))
    }

    // The service keeps 1,024 characters of a value, so the longer text ends earlier
    @Test
    fun theEndOfATextCutOffIsNoChange() {
        val changes = of(
            wifi("<unknown ssid>", "3c:84:6a:1f:22:90", "/192.0.2.20", "-1").take(200) + "…",
            wifi("<unknown ssid>", "3c:84:6a:1f:22:90", "null", "-1").take(200) + "…"
        )
        assertEquals(listOf("IP|/192.0.2.20|null"), texts(changes))
        assertFalse(changes.complete)
    }

    // The worst case of what the service keeps
    @Test
    fun manyWords() {
        val real = "a ".repeat(512)
        assertEquals(1, of(real, "a ".repeat(400) + "b " + "a ".repeat(111)).changes.size)
    }
}
