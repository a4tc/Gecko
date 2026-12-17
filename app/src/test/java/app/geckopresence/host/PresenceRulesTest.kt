package app.geckopresence.host

import app.geckopresence.host.core.PresenceRules
import app.geckopresence.host.core.PresenceActivity
import app.geckopresence.host.core.PresenceActivityMapper
import app.geckopresence.host.core.PresenceActivityType
import app.geckopresence.host.core.DiscordGatewayProtocol
import app.geckopresence.host.core.GatewayJsonNull
import app.geckopresence.host.core.PresenceUpdate
import app.geckopresence.host.core.AppActivityRules
import app.geckopresence.host.core.ForegroundEventKind
import app.geckopresence.host.core.ForegroundEventReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresenceRulesTest {
    @Test
    fun normalizesWebsiteHostWithoutSharingPath() {
        assertEquals("youtube.com", PresenceRules.sanitizeHost("www.YouTube.com"))
        assertNull(PresenceRules.sanitizeHost("https://youtube.com/watch?v=secret"))
        assertNull(PresenceRules.sanitizeHost("youtube.com/private/path"))
    }

    @Test
    fun dropsMalformedHosts() {
        assertNull(PresenceRules.sanitizeHost("bad..host"))
        assertNull(PresenceRules.sanitizeHost("-bad.example"))
        assertNull(PresenceRules.sanitizeHost(""))
    }

    @Test
    fun extractsOnlyPublicHostnameFromHttpAddressField() {
        assertEquals(
            "example.org",
            PresenceRules.extractPublicWebHost("HTTPS://WWW.Example.org:8443/watch?token=private"),
        )
        assertNull(PresenceRules.extractPublicWebHost("ftp://example.org/file"))
        assertNull(PresenceRules.extractPublicWebHost("https://127.0.0.1/admin"))
        assertNull(PresenceRules.extractPublicWebHost("https://192.168.1.10/router"))
        assertNull(PresenceRules.extractPublicWebHost("https://printer.local/status"))
        assertNull(PresenceRules.extractPublicWebHost("https://mail.example.org"))
    }

    @Test
    fun normalizesPortsAndNeverReturnsAddressPaths() {
        assertEquals("example.org", PresenceRules.extractPublicWebHost("https://example.org:443/private/path"))
        assertEquals("youtube.com", PresenceRules.extractPublicWebHost("youtube.com/watch?v=secret"))
    }

    @Test
    fun textIsWhitespaceNormalizedAndLengthBounded() {
        assertEquals("Video title", PresenceRules.cleanText("  Video\n title  ", 120))
        assertEquals(120, PresenceRules.cleanText("x".repeat(200), 120)?.length)
    }

    @Test
    fun excludesSensitiveAndBrowserAppsFromTheAllowlist() {
        assertEquals(false, AppActivityRules.isSelectableApp("id.co.bca.bcamobile", "myBCA", "app.geckopresence.host"))
        assertEquals(false, AppActivityRules.isSelectableApp("com.android.chrome", "Chrome", "app.geckopresence.host"))
        assertEquals(false, AppActivityRules.isSelectableApp("com.android.settings", "Settings", "app.geckopresence.host"))
        assertEquals(true, AppActivityRules.isSelectableApp("com.instagram.android", "Instagram", "app.geckopresence.host"))
        assertEquals(true, AppActivityRules.isSelectableApp("com.example.game", "Example Game", "app.geckopresence.host"))
    }

    @Test
    fun foregroundEventReducerTracksOnlyAllowListedPackages() {
        assertEquals(
            "com.spotify.music",
            ForegroundEventReducer.reduce(null, "com.spotify.music", ForegroundEventKind.RESUMED, true),
        )
        assertNull(
            ForegroundEventReducer.reduce("com.spotify.music", "com.android.launcher", ForegroundEventKind.RESUMED, false),
        )
    }

    @Test
    fun foregroundEventReducerDoesNotClearNewerAppForOldPauseEvent() {
        assertEquals(
            "com.youtube",
            ForegroundEventReducer.reduce("com.youtube", "com.spotify.music", ForegroundEventKind.PAUSED, false),
        )
        assertNull(
            ForegroundEventReducer.reduce("com.youtube", "com.youtube", ForegroundEventKind.PAUSED, false),
        )
    }

    @Test
    fun foregroundEventReducerClearsOnScreenOff() {
        assertNull(ForegroundEventReducer.reduce("com.youtube", null, ForegroundEventKind.SCREEN_NON_INTERACTIVE, false))
    }

    @Test
    fun providesUsefulDefaultLabelsForKnownApps() {
        assertEquals("Watching short videos", AppActivityRules.defaultActivityDetails("com.zhiliaoapp.musically", "TikTok"))
        assertEquals("Watching Reels", AppActivityRules.defaultActivityDetails("com.instagram.android", "Instagram"))
        assertEquals("Watching videos", AppActivityRules.defaultActivityDetails("com.google.android.youtube", "YouTube"))
        assertEquals("Listening to music", AppActivityRules.defaultActivityDetails("com.spotify.music", "Spotify"))
        assertEquals("Listening to music", AppActivityRules.defaultActivityDetails("com.google.android.apps.youtube.music", "YouTube Music"))
        assertEquals("Watching", AppActivityRules.defaultActivityDetails("com.netflix.mediaclient", "Netflix"))
    }

    @Test
    fun mapsActivityNameDetailsAndStateToSeparateDiscordFields() {
        val activity = PresenceActivityMapper.fromUpdate(
            PresenceUpdate(
                source = "manual",
                name = "YouTube",
                details = "Never Gonna Give You Up",
                state = "Rick Astley",
                mediaState = "playing",
                startTimestampSeconds = 1_800_000_000L,
                sourceType = "manual",
            ),
        )
        assertEquals("YouTube", activity.name)
        assertEquals("Never Gonna Give You Up", activity.details)
        assertEquals("Rick Astley", activity.state)
        val noDetails = PresenceActivityMapper.fromUpdate(
            PresenceUpdate("manual", "Focus", "", null, "playing", 1_800_000_000L, "manual"),
        )
        assertEquals("Focus", noDetails.name)
        assertEquals(null, noDetails.details)
        assertEquals(null, noDetails.state)
    }

    @Test
    fun watchingPresenceKeepsNameDetailsAndStateIndependent() {
        fun wire(details: String?, state: String?) = DiscordGatewayProtocol.presenceUpdate(
            PresenceActivity("Despair", PresenceActivityType.WATCHING, details, state),
            1569772369344602173L,
        ).data

        val noDetailsNoState = (wire("", "") as Map<*, *>)["activities"] as List<*>
        val onlyState = (wire("", "lol") as Map<*, *>)["activities"] as List<*>
        val onlyDetails = (wire("lol", "") as Map<*, *>)["activities"] as List<*>

        val noDetailsNoStateWire = noDetailsNoState.single() as Map<*, *>
        assertEquals("Despair", noDetailsNoStateWire["name"])
        assertEquals(GatewayJsonNull, noDetailsNoStateWire["details"])
        assertEquals(GatewayJsonNull, noDetailsNoStateWire["state"])

        val onlyStateWire = onlyState.single() as Map<*, *>
        assertEquals("Despair", onlyStateWire["name"])
        assertEquals(GatewayJsonNull, onlyStateWire["details"])
        assertEquals("lol", onlyStateWire["state"])

        val onlyDetailsWire = onlyDetails.single() as Map<*, *>
        assertEquals("Despair", onlyDetailsWire["name"])
        assertEquals("lol", onlyDetailsWire["details"])
        assertEquals(GatewayJsonNull, onlyDetailsWire["state"])
    }

    @Test
    fun boundsDiscordStateAndRejectsEmptyState() {
        assertEquals("Paused", PresenceActivityMapper.stateLine(" Paused "))
        assertNull(PresenceActivityMapper.stateLine("  "))
        val unicode = PresenceRules.cleanText("A".repeat(127) + "😀X", 128)!!
        assertEquals(128, unicode.codePointCount(0, unicode.length))
        assertEquals(false, unicode.last().isHighSurrogate())
    }

    @Test
    fun mediaStatesMapToStableActivityDetails() {
        assertEquals("playing", PresenceRules.normalizeMediaState("PLAYING"))
        assertEquals("browsing", PresenceRules.normalizeMediaState("unrecognized"))
        assertEquals("Watching", PresenceRules.defaultDetails("playing"))
    }
}
