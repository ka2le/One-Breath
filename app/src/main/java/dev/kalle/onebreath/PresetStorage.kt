package dev.kalle.onebreath

import org.json.JSONArray
import org.json.JSONObject

/** Versioned local snapshots. One malformed entry never discards its healthy neighbours. */
internal fun decodePresets(encoded: String?): List<MeditationPreset> = runCatching {
    val root = JSONObject(encoded ?: "{}")
    val version=root.optInt("version", 1)
    if (version !in 1..8) return@runCatching emptyList()
    val values = root.optJSONArray("presets") ?: JSONArray()
    (0 until values.length()).mapNotNull { index -> runCatching {
        val item = values.getJSONObject(index)
        val id = item.getString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = item.getString("name").trim().take(80).takeIf { it.isNotBlank() } ?: return@mapNotNull null
        fun configurationFrom(item: JSONObject): MeditationConfiguration {
        val queues = item.getJSONObject("queues")
        val configuration = MeditationConfiguration(item.getInt("minutes"), item.getInt("intervalSeconds"),
            ChimeEvent.entries.associateWith { event ->
                decodeChimeQueue(event, queues.optString(event.key).takeIf { queues.has(event.key) }, null, null)
            }, item.optString("guidedAudioId").takeIf { it.isNotBlank() },
            if(item.has("guidedPauseSeconds") && !item.isNull("guidedPauseSeconds")) {
                val seconds=item.getInt("guidedPauseSeconds")
                if(version<6) GuidedPauses.migrateSeconds(item.optString("guidedAudioId"),seconds) else seconds
            }
            else GuidedPauses.legacySeconds(item.optString("guidedAudioId"),item.optLong("guidedExtraMs",0)),
            item.optInt("guidanceSections", 0)).normalized()
        return configuration
        }
        val configuration = configurationFrom(item)
        // A damaged working copy must not discard the saved setup.
        val current = if(version >= 8) configuration else item.optJSONObject("current")?.let { runCatching { configurationFrom(it) }.getOrNull() } ?: configuration
        MeditationPreset(id, name, configuration, current)
    }.getOrNull() }.distinctBy { it.id }
}.getOrDefault(emptyList())

private fun configurationJson(value: MeditationConfiguration): JSONObject {
    val configuration = value.normalized()
    return JSONObject().put("minutes", configuration.minutes).put("intervalSeconds", configuration.intervalSeconds)
        .put("guidedAudioId", configuration.guidedAudioId)
        .put("guidedPauseSeconds", configuration.guidedPauseSeconds)
        .apply { if (configuration.guidanceSections < Guidance.full(configuration.guidedAudioId)) put("guidanceSections", configuration.guidanceSections) }
        .put("queues", JSONObject().also { queues -> configuration.cues.forEach { (event, cue) -> queues.put(event.key, cue.entryKeys) } })
}

internal fun encodePresets(values: List<MeditationPreset>): String = JSONObject().put("version", 8)
    .put("presets", JSONArray().also { array -> values.forEach { preset ->
        array.put(configurationJson(preset.configuration).put("id", preset.id).put("name", preset.name))
    } }).toString()
