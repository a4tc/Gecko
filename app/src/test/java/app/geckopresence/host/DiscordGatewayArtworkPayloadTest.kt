package app.geckopresence.host

import app.geckopresence.host.core.DiscordGatewayProtocol
import app.geckopresence.host.core.PresenceActivity
import app.geckopresence.host.core.PresenceAsset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DiscordGatewayArtworkPayloadTest {
    @Test fun `serialized payload sends signed HTTPS artwork and no legacy mp reference`() {
        val attachmentUrl =
            "https://cdn.discordapp.com/attachments/111111111111111111/222222222222222222/cover.webp?ex=1&is=2&hm=abc"
        val activity = PresenceActivity(
            name = "External artwork",
            largeImage = PresenceAsset(attachmentUrl, "Registered artwork"),
        )
        val data = DiscordGatewayProtocol.presenceUpdate(activity, 1569772369344602173L).data as Map<*, *>
        val serialized = JSONObject(data).toString()
        val image = JSONObject(data)
            .getJSONArray("activities")
            .getJSONObject(0)
            .getJSONObject("assets")
            .getString("large_image")

        assertEquals(attachmentUrl, image)
        assertFalse(serialized.contains("mp:attachments/"))
        assertFalse(serialized.contains("mp:external/"))
    }
}
