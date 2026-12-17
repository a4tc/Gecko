package app.geckopresence.host

import app.geckopresence.host.core.ArtworkMediaPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkMediaPolicyTest {
    @Test fun `discord upload exact limit and over limit`() {
        assertTrue(ArtworkMediaPolicy.isWithinDiscordUploadLimit(25_000_000L))
        assertFalse(ArtworkMediaPolicy.isWithinDiscordUploadLimit(25_000_001L))
        assertFalse(ArtworkMediaPolicy.isWithinDiscordUploadLimit(0L))
    }

    @Test fun `gallery import exact limit and over limit`() {
        val limit = 50L * 1024L * 1024L
        assertTrue(ArtworkMediaPolicy.isWithinGalleryImportLimit(limit))
        assertFalse(ArtworkMediaPolicy.isWithinGalleryImportLimit(limit + 1L))
    }

    @Test fun `static crop exact limit and over limit`() {
        val limit = 8L * 1024L * 1024L
        assertTrue(ArtworkMediaPolicy.isWithinStaticCropLimit(limit))
        assertFalse(ArtworkMediaPolicy.isWithinStaticCropLimit(limit + 1L))
    }

    @Test fun `gallery aggregate and item limits remain`() {
        assertTrue(ArtworkMediaPolicy.MAX_TOTAL_BYTES == 64L * 1024L * 1024L)
        assertTrue(ArtworkMediaPolicy.MAX_ITEMS == 40)
    }
}
