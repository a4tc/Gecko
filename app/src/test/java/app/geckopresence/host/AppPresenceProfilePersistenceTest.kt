package app.geckopresence.host

import app.geckopresence.host.core.AppPresenceProfile
import app.geckopresence.host.core.PresenceActivityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppPresenceProfilePersistenceTest {
    @Test
    fun `empty details and state round trip`() {
        val profile = AppPresenceProfile(
            activityLabel = "Despair",
            details = "",
            state = "",
            activityType = PresenceActivityType.WATCHING,
        )

        val json = AppPresenceProfileStore.encodeProfileJson(profile)
        val restored = AppPresenceProfileStore.decodeProfileJson(json)

        assertEquals("", restored?.details)
        assertEquals(null, restored?.state)
        assertEquals(PresenceActivityType.WATCHING, restored?.activityType)
    }

    @Test
    fun `details and state remain independent after round trip`() {
        val detailsOnly = AppPresenceProfile("Despair", "lol", null, PresenceActivityType.WATCHING)
        val detailsRestored = AppPresenceProfileStore.decodeProfileJson(AppPresenceProfileStore.encodeProfileJson(detailsOnly))
        assertEquals("lol", detailsRestored?.details)
        assertEquals(null, detailsRestored?.state)

        val stateOnly = AppPresenceProfile("Despair", "", "lol", PresenceActivityType.WATCHING)
        val stateRestored = AppPresenceProfileStore.decodeProfileJson(AppPresenceProfileStore.encodeProfileJson(stateOnly))
        assertEquals("", stateRestored?.details)
        assertEquals("lol", stateRestored?.state)
    }

    @Test
    fun `legacy profile without details remains distinguishable from explicit empty details`() {
        val legacyJson = "{\"schemaVersion\":1,\"activityLabel\":\"Browser\",\"enabled\":true}"
        assertEquals(null, AppPresenceProfileStore.decodeProfileJson(legacyJson))

        val explicitJson = "{\"schemaVersion\":2,\"activityLabel\":\"Browser\",\"details\":\"\",\"enabled\":true}"
        val explicit = AppPresenceProfileStore.decodeProfileJson(explicitJson)
        assertEquals("", explicit?.details)
    }
}
