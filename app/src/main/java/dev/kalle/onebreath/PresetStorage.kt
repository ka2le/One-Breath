package dev.kalle.onebreath

import org.json.JSONArray
import org.json.JSONObject

/** Versioned local snapshots. One malformed entry never discards its healthy neighbours. */
internal fun decodePresets(encoded: String?): List<MeditationPreset> = runCatching {
    val root = JSONObject(encoded ?: "{}")
    if (root.optInt("version", 1) !in 1..3) return@runCatching emptyList()
    val values = root.optJSONArray("presets") ?: JSONArray()
    (0 until values.length()).mapNotNull { index -> runCatching {
        val item = values.getJSONObject(index)
        val id = item.getString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = item.getString("name").trim().take(80).takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val queues = item.getJSONObject("queues")
        val configuration = MeditationConfiguration(item.getInt("minutes"), item.getInt("intervalSeconds"),
            ChimeEvent.entries.associateWith { event ->
                decodeChimeQueue(event, queues.optString(event.key).takeIf { queues.has(event.key) }, null, null)
            }, item.optString("guidedAudioId").takeIf { it.isNotBlank() }, item.optBoolean("mixItUp", false)).normalized()
        MeditationPreset(id, name, configuration)
    }.getOrNull() }.distinctBy { it.id }
}.getOrDefault(emptyList())

internal fun encodePresets(values: List<MeditationPreset>): String = JSONObject().put("version", 3)
    .put("presets", JSONArray().also { array -> values.forEach { preset ->
        val configuration = preset.configuration.normalized()
        array.put(JSONObject().put("id", preset.id).put("name", preset.name)
            .put("minutes", configuration.minutes).put("intervalSeconds", configuration.intervalSeconds)
            .put("guidedAudioId", configuration.guidedAudioId)
            .put("mixItUp", configuration.mixItUp)
            .put("queues", JSONObject().also { queues -> configuration.cues.forEach { (event, cue) -> queues.put(event.key, cue.entryKeys) } }))
    } }).toString()
