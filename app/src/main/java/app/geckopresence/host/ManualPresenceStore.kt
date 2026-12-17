package app.geckopresence.host

import android.content.Context
import android.content.SharedPreferences
import app.geckopresence.host.core.PresenceActivityType
import app.geckopresence.host.core.PresenceAsset
import app.geckopresence.host.core.PresenceButton
import app.geckopresence.host.core.PresencePlatform
import app.geckopresence.host.core.PresenceRules
import app.geckopresence.host.core.PresenceSourceArbiter
import app.geckopresence.host.core.PresenceTimestampDisplayMode
import app.geckopresence.host.core.PresenceUpdate
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One user-authored manual presence. Multiple entries may be active and stacked together. */
data class ManualPresenceEntry(
    val id: String,
    val name: String,
    val details: String,
    val state: String?,
    val activityType: PresenceActivityType = PresenceActivityType.PLAYING,
    val startTimestampSeconds: Long = 0L,
    val endsAtEpochSeconds: Long? = null,
    val timestampDisplayMode: PresenceTimestampDisplayMode = PresenceTimestampDisplayMode.ELAPSED,
    val platform: PresencePlatform? = null,
    val streamUrl: String? = null,
    val largeImage: PresenceAsset? = null,
    val smallImage: PresenceAsset? = null,
    val buttons: List<PresenceButton> = emptyList(),
    val accountStatus: String? = null,
) {
    fun toPresenceUpdate(): PresenceUpdate = PresenceUpdate(
        source = ManualPresenceStore.sourceFor(id),
        name = name,
        details = details,
        state = state,
        mediaState = "playing",
        startTimestampSeconds = startTimestampSeconds,
        sourceType = PresenceSourceArbiter.SOURCE_TYPE_MANUAL,
        priority = ManualPresenceStore.MANUAL_PRIORITY,
        activityType = activityType,
        endsAtEpochSeconds = endsAtEpochSeconds,
        timestampDisplayMode = timestampDisplayMode,
        platform = platform,
        largeImage = largeImage,
        smallImage = smallImage,
        buttons = buttons,
        streamUrl = streamUrl,
        accountStatus = accountStatus,
    )
}

/** Local-only store for stacked manual/custom Studio overrides; no account or network data is stored. */
object ManualPresenceStore {
    const val LEGACY_ENTRY_ID = "legacy"
    const val MANUAL_PRIORITY = 100

    private const val PREFS = PresenceEngineService.PREFS_SETTINGS
    private const val KEY_ENTRIES = "manual_presence_entries"
    private const val KEY_EDITING_ID = "manual_presence_editing_id"
    private const val MAX_STORE_JSON_CHARS = 256 * 1024
    private val ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val ALLOWED_ACCOUNT_STATUSES = setOf("online", "idle", "dnd", "invisible", "offline")

    // Legacy single-override flat keys, migrated once when no entry list exists yet.

    fun sourceFor(id: String): String =
        if (id == LEGACY_ENTRY_ID) "manual" else "manual:$id"

    fun newId(): String = UUID.randomUUID().toString()

    fun list(context: Context): List<ManualPresenceEntry> {
        val settings = prefs(context)
        val raw = settings.getString(KEY_ENTRIES, null)
        if (raw != null) return decode(raw)
        val legacy = decodeLegacy(settings) ?: return emptyList()
        val migrated = listOf(legacy)
        settings.edit()
            .putString(KEY_ENTRIES, encode(migrated))
            .apply()
        return migrated
    }

    fun editingEntry(context: Context): ManualPresenceEntry? {
        val id = prefs(context).getString(KEY_EDITING_ID, null) ?: return null
        return list(context).firstOrNull { it.id == id }
    }

    fun setEditingId(context: Context, id: String?) {
        val editor = prefs(context).edit()
        if (id == null) editor.remove(KEY_EDITING_ID) else editor.putString(KEY_EDITING_ID, id)
        editor.apply()
    }

    fun save(context: Context, entry: ManualPresenceEntry): Boolean {
        val current = list(context)
        val encoded = encode(current.filterNot { it.id == entry.id } + entry)
        if (encoded.length > MAX_STORE_JSON_CHARS) return false
        return prefs(context).edit().putString(KEY_ENTRIES, encoded).commit()
    }

    fun remove(context: Context, id: String): Boolean {
        val updated = list(context).filterNot { it.id == id }
        val editor = prefs(context).edit().putString(KEY_ENTRIES, encode(updated))
        if (prefs(context).getString(KEY_EDITING_ID, null) == id) editor.remove(KEY_EDITING_ID)
        return editor.commit()
    }

    fun clear(context: Context): Boolean {
        return prefs(context).edit()
            .putString(KEY_ENTRIES, "[]")
            .remove(KEY_EDITING_ID)
            .putBoolean(PresenceEngineService.KEY_MANUAL_ACTIVE, false)
            .remove(PresenceEngineService.KEY_MANUAL_START)
            .commit()
    }

    fun encode(entries: List<ManualPresenceEntry>): String = JSONArray().also { array ->
        entries.forEach { array.put(it.toJson()) }
    }.toString()

    fun decode(raw: String): List<ManualPresenceEntry> {
        if (raw.length > MAX_STORE_JSON_CHARS) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                decodeEntry(item)?.let(::add)
            }
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun decodeLegacy(settings: SharedPreferences): ManualPresenceEntry? {
        if (!settings.getBoolean(PresenceEngineService.KEY_MANUAL_ACTIVE, false)) return null
        val name = PresenceRules.cleanText(settings.getString(PresenceEngineService.KEY_MANUAL_NAME, null), 80) ?: "Gecko Presence"
        val details = PresenceRules.cleanText(settings.getString(PresenceEngineService.KEY_MANUAL_DETAILS, null), 120).orEmpty()
        val state = PresenceRules.cleanText(settings.getString(PresenceEngineService.KEY_MANUAL_STATE, null), 120)
        fun asset(imageKey: String, tooltipKey: String): PresenceAsset? {
            val image = settings.getString(imageKey, null)?.trim()?.takeIf(String::isNotEmpty) ?: return null
            val tooltip = settings.getString(tooltipKey, null)?.trim()?.takeIf(String::isNotEmpty)
            return PresenceAsset(image, tooltip)
        }
        val buttons = buildList {
            val label1 = settings.getString(PresenceEngineService.KEY_MANUAL_BUTTON1_LABEL, null)?.trim().orEmpty()
            val url1 = settings.getString(PresenceEngineService.KEY_MANUAL_BUTTON1_URL, null)?.trim().orEmpty()
            if (label1.isNotEmpty() || url1.isNotEmpty()) add(PresenceButton(label1, url1))
            val label2 = settings.getString(PresenceEngineService.KEY_MANUAL_BUTTON2_LABEL, null)?.trim().orEmpty()
            val url2 = settings.getString(PresenceEngineService.KEY_MANUAL_BUTTON2_URL, null)?.trim().orEmpty()
            if (label2.isNotEmpty() || url2.isNotEmpty()) add(PresenceButton(label2, url2))
        }
        return ManualPresenceEntry(
            id = LEGACY_ENTRY_ID,
            name = name,
            details = details,
            state = state,
            activityType = PresenceActivityType.fromWireValue(settings.getInt(PresenceEngineService.KEY_MANUAL_ACTIVITY_TYPE, 0))
                ?: PresenceActivityType.PLAYING,
            startTimestampSeconds = settings.getLong(PresenceEngineService.KEY_MANUAL_START, 0L).takeIf { it > 0L }
                ?: System.currentTimeMillis() / 1_000L,
            endsAtEpochSeconds = settings.getString(PresenceEngineService.KEY_MANUAL_END, null)?.toLongOrNull()?.takeIf { it > 0L },
            timestampDisplayMode = PresenceTimestampDisplayMode.fromStorage(
                settings.getString(PresenceEngineService.KEY_MANUAL_TIMESTAMP_DISPLAY_MODE, null),
            ),
            platform = PresencePlatform.fromWireValue(settings.getString(PresenceEngineService.KEY_MANUAL_PLATFORM, null)),
            streamUrl = settings.getString(PresenceEngineService.KEY_MANUAL_STREAM_URL, null)?.trim()?.takeIf(String::isNotEmpty),
            largeImage = asset(PresenceEngineService.KEY_MANUAL_LARGE_IMAGE, PresenceEngineService.KEY_MANUAL_LARGE_TOOLTIP),
            smallImage = asset(PresenceEngineService.KEY_MANUAL_SMALL_IMAGE, PresenceEngineService.KEY_MANUAL_SMALL_TOOLTIP),
            buttons = buttons,
        )
    }

    private fun ManualPresenceEntry.toJson(): JSONObject = JSONObject()
        .put("schemaVersion", 1)
        .put("id", id)
        .put("name", name)
        .put("details", details)
        .put("state", state ?: JSONObject.NULL)
        .put("activityType", activityType.wireValue)
        .put("start", startTimestampSeconds)
        .put("end", endsAtEpochSeconds ?: JSONObject.NULL)
        .put("timestampDisplayMode", timestampDisplayMode.storageValue)
        .put("platform", platform?.wireValue ?: JSONObject.NULL)
        .put("streamUrl", streamUrl ?: JSONObject.NULL)
        .put("largeImage", largeImage?.toJson() ?: JSONObject.NULL)
        .put("smallImage", smallImage?.toJson() ?: JSONObject.NULL)
        .put("buttons", JSONArray().apply { buttons.take(2).forEach { put(it.toJson()) } })
        .put("accountStatus", accountStatus ?: JSONObject.NULL)

    private fun decodeEntry(item: JSONObject): ManualPresenceEntry? {
        val id = item.optString("id").trim()
        if (!ID_PATTERN.matches(id)) return null
        val name = PresenceRules.cleanText(item.optString("name"), 80) ?: return null
        val details = PresenceRules.cleanText(item.optString("details"), 120).orEmpty()
        val state = PresenceRules.cleanText(item.optString("state"), 120)
        val activityType = PresenceActivityType.fromWireValue(item.optInt("activityType", 0))
            ?: PresenceActivityType.PLAYING
        val start = item.optLong("start", 0L).coerceAtLeast(0L)
        val end = if (item.has("end") && !item.isNull("end")) {
            item.optLong("end", 0L).takeIf { it > 0L }
        } else null
        return ManualPresenceEntry(
            id = id,
            name = name,
            details = details,
            state = state,
            activityType = activityType,
            startTimestampSeconds = start,
            endsAtEpochSeconds = end,
            timestampDisplayMode = PresenceTimestampDisplayMode.fromStorage(
                item.optString("timestampDisplayMode"),
            ),
            platform = PresencePlatform.fromWireValue(
                item.optString("platform").takeIf { it.isNotBlank() },
            ),
            streamUrl = item.optString("streamUrl").trim().takeIf { it.isNotEmpty() },
            largeImage = item.optJSONObject("largeImage")?.toAsset(),
            smallImage = item.optJSONObject("smallImage")?.toAsset(),
            buttons = item.optJSONArray("buttons")?.toButtons().orEmpty(),
            accountStatus = item.optString("accountStatus").takeIf { it in ALLOWED_ACCOUNT_STATUSES },
        )
    }

    private fun PresenceAsset.toJson(): JSONObject = JSONObject()
        .put("image", image)
        .put("tooltip", tooltip ?: JSONObject.NULL)
        .put("clickUrl", clickUrl ?: JSONObject.NULL)

    private fun JSONObject.toAsset(): PresenceAsset? {
        val image = optString("image").trim().take(520).takeIf(String::isNotEmpty) ?: return null
        return PresenceAsset(
            image = image,
            tooltip = optString("tooltip").trim().take(128).takeIf(String::isNotEmpty),
            clickUrl = optString("clickUrl").trim().take(256).takeIf(String::isNotEmpty),
        )
    }

    private fun PresenceButton.toJson(): JSONObject = JSONObject().put("label", label).put("url", url)

    private fun JSONArray.toButtons(): List<PresenceButton> = buildList {
        for (index in 0 until minOf(length(), 2)) {
            val item = optJSONObject(index) ?: continue
            val label = item.optString("label").trim().take(32)
            val url = item.optString("url").trim().take(512)
            if (label.isNotEmpty() && url.isNotEmpty()) add(PresenceButton(label, url))
        }
    }
}
