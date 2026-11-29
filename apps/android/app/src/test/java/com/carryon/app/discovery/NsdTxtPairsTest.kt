/*
 * NsdTxtPairsTest.kt — JVM unit tests for the pure half of the Android
 * discovery bridge (stage 4): NSD attribute extraction and engine pairs-JSON
 * decoding. The CONTRACT half (encode/validate, fail-closed filtering) lives
 * in the engine and is exercised through the FFI in the instrumented tests
 * and on the Rust side — a JVM unit test cannot load the engine .so.
 *
 * Labels (§2): pure-logic tests, no network or transport claim.
 */
package com.carryon.app.discovery

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class NsdTxtPairsTest {

    @Test
    fun `null attribute values become empty-value pairs`() {
        // DNS-SD allows "=value-less" keys; NSD hands them back as null bytes.
        val pairs = NsdTxtPairs.fromAttributes(
            mapOf("pm" to "1".toByteArray(), "ch" to null)
        )
        assertEquals(listOf("pm" to "1", "ch" to ""), pairs)
    }

    @Test
    fun `decodePairs roundtrips the engine canonical form`() {
        val json = JSONArray()
            .put(JSONArray().put("pm").put("1"))
            .put(JSONArray().put("id").put("ab12cd34"))
            .put(JSONArray().put("pr").put("1"))
            .put(JSONArray().put("dc").put("mobile"))
            .put(JSONArray().put("ch").put("none"))
            .toString()
        val pairs = NsdTxtPairs.decodePairs(json)
        assertEquals(5, pairs.size)
        assertEquals("pm" to "1", pairs[0])
        assertEquals("ch" to "none", pairs[4])
        // §18.3 minimality: the decoded canonical form has exactly these keys.
        assertEquals(listOf("pm", "id", "pr", "dc", "ch"), pairs.map { it.first })
    }

    @Test
    fun `foreign keys survive extraction for the engine to ignore`() {
        // A hostile record carries foreign keys; extraction must preserve them
        // so the ENGINE (not this file) ignores them — fail-closed centralization.
        val pairs = NsdTxtPairs.fromAttributes(
            mapOf(
                "pm" to "1".toByteArray(),
                "id" to "ab12cd34".toByteArray(),
                "pr" to "true".toByteArray(),
                "dc" to "desktop".toByteArray(),
                "ch" to "49152".toByteArray(),
                "evil_key" to "never interpreted".toByteArray(),
            )
        )
        assertEquals(6, pairs.size)
        assertTrue(pairs.contains("evil_key" to "never interpreted"))
    }

    @Test
    fun `address picker prefers site-local IPv4 over IPv6 link-local and skips wildcard`() {
        val linkLocalV6 = InetAddress.getByName("fe80::1234:5678:9abc:def0")
        val wildcardV4 = InetAddress.getByName("0.0.0.0")
        val lanV4 = InetAddress.getByName("192.168.1.24")

        assertEquals(
            "192.168.1.24",
            NsdAddressPicker.pickBestHost(listOf(linkLocalV6, wildcardV4, lanV4)),
        )
        assertNull(NsdAddressPicker.pickBestHost(listOf(linkLocalV6, wildcardV4)))
    }

    @Test
    fun `address picker rejects loopback and link-local v4 and prefers site-local v4 over global v6`() {
        val loopbackV4 = InetAddress.getByName("127.0.0.1")
        val linkLocalV4 = InetAddress.getByName("169.254.10.20")
        val globalV6 = InetAddress.getByName("2001:db8::42")
        val lanV4 = InetAddress.getByName("10.0.0.15")

        assertNull(NsdAddressPicker.pickBestHost(listOf(loopbackV4, linkLocalV4)))
        assertEquals("10.0.0.15", NsdAddressPicker.pickBestHost(listOf(globalV6, loopbackV4, lanV4)))
        assertEquals(globalV6.hostAddress, NsdAddressPicker.pickBestHost(listOf(globalV6)))
    }

    @Test
    fun `formatHostPort brackets IPv6 and strips scope suffix`() {
        assertEquals("192.168.1.20:48961", NsdAddressPicker.formatHostPort("192.168.1.20", 48961))
        assertEquals(
            "[2001:db8::1]:48961",
            NsdAddressPicker.formatHostPort("2001:db8::1%wlan0", 48961),
        )
        assertEquals("", NsdAddressPicker.formatHostPort("192.168.1.20", 0))
    }
}
