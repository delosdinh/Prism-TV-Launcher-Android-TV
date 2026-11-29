package com.prismtv.launcher.home

import org.json.JSONArray
import org.json.JSONObject

/** What a Control Centre tile does with OK. */
enum class HaAction { Toggle, Activate, Press, None }

/** One Home Assistant entity as Prism shows it: a light, switch, scene, camera… */
data class HaEntity(
    val id: String,
    val state: String,
    val name: String,
    /** Light brightness 0–255, when the light can dim and is on. */
    val brightness: Int? = null,
    val dimmable: Boolean = false,
    val supportedFeatures: Int = 0,
    val deviceClass: String? = null,
) {
    val domain: String get() = id.substringBefore('.')
    val on: Boolean get() = state in OnStates
    val unavailable: Boolean get() = state == "unavailable" || state == "unknown" && domain !in StatelessDomains

    val action: HaAction get() = when (domain) {
        in ToggleDomains -> HaAction.Toggle
        "scene", "script" -> HaAction.Activate
        "button", "input_button" -> HaAction.Press
        else -> HaAction.None
    }

    /** Brightness as 0–100 (iOS shows percentages). */
    val brightnessPct: Int? get() = brightness?.let { ((it * 100 + 127) / 255).coerceIn(1, 100) }

    /** Cameras that can stream video (Home Assistant's "stream" feature), not only pictures. */
    val canStream: Boolean get() = domain == "camera" && supportedFeatures and 2 != 0

    companion object {
        val OnStates = setOf("on", "open", "opening", "playing", "home", "unlocked")
        val ToggleDomains = setOf("light", "switch", "fan", "input_boolean", "cover", "siren", "humidifier")
        /** States that are a time, not on/off (scenes and buttons remember when they were last used). */
        val StatelessDomains = setOf("scene", "button", "input_button", "script")
        /** What Control Centre can show as a tile, in the order Settings lists them. */
        val TileDomains = listOf("light", "switch", "fan", "input_boolean", "scene", "script", "cover", "button", "input_button", "siren", "humidifier")

        /** From a full state (REST /api/states or WebSocket get_states). */
        fun fromState(o: JSONObject): HaEntity {
            val attrs = o.optJSONObject("attributes") ?: JSONObject()
            return from(o.getString("entity_id"), o.optString("state"), attrs)
        }

        fun from(id: String, state: String, attrs: JSONObject): HaEntity {
            val modes = attrs.optJSONArray("supported_color_modes")
            val dimmable = id.startsWith("light.") && (modes?.let { m -> (0 until m.length()).any { m.optString(it) != "onoff" } } ?: attrs.has("brightness"))
            val b = if (attrs.isNull("brightness")) null else attrs.optInt("brightness", -1).takeIf { it >= 0 }
            return HaEntity(
                id = id,
                state = state,
                name = attrs.optString("friendly_name").ifBlank { prettyId(id) },
                brightness = if (state == "on") b else null,
                dimmable = dimmable,
                supportedFeatures = attrs.optInt("supported_features", 0),
                deviceClass = attrs.optString("device_class").ifBlank { null },
            )
        }

        /** "light.living_room_lamp" → "Living Room Lamp". */
        fun prettyId(id: String): String =
            id.substringAfter('.').split('_').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
    }
}

/**
 * The states of the entities Control Centre shows, kept current by `subscribe_entities`. Its events
 * are compressed: `a` adds whole states (`s` state, `a` attributes), `c` changes them (`+` sets,
 * `-` removes attributes) and `r` removes entities.
 */
class HaStates {
    private val raw = LinkedHashMap<String, Pair<String, JSONObject>>()

    val ids: Set<String> get() = raw.keys

    fun entity(id: String): HaEntity? = raw[id]?.let { (s, a) -> HaEntity.from(id, s, a) }

    fun all(): List<HaEntity> = raw.map { (id, v) -> HaEntity.from(id, v.first, v.second) }

    fun clear() = raw.clear()

    /** Applies one subscribe_entities event; returns the ids that changed. */
    fun apply(event: JSONObject): Set<String> {
        val changed = HashSet<String>()
        event.optJSONObject("a")?.let { add ->
            for (id in add.keys()) {
                val o = add.getJSONObject(id)
                raw[id] = o.optString("s") to (o.optJSONObject("a") ?: JSONObject())
                changed += id
            }
        }
        event.optJSONObject("c")?.let { diff ->
            for (id in diff.keys()) {
                val current = raw[id] ?: continue
                var state = current.first
                val attrs = JSONObject(current.second.toString())
                val d = diff.getJSONObject(id)
                d.optJSONObject("+")?.let { plus ->
                    if (plus.has("s")) state = plus.optString("s")
                    plus.optJSONObject("a")?.let { a -> for (k in a.keys()) attrs.put(k, a.get(k)) }
                }
                d.optJSONObject("-")?.optJSONArray("a")?.let { gone -> for (i in 0 until gone.length()) attrs.remove(gone.optString(i)) }
                raw[id] = state to attrs
                changed += id
            }
        }
        event.optJSONArray("r")?.let { removed ->
            for (i in 0 until removed.length()) {
                val id = removed.optString(i)
                if (raw.remove(id) != null) changed += id
            }
        }
        return changed
    }

    /** Sets a state at once (a tile pressed), before Home Assistant confirms it. */
    fun assume(id: String, state: String, attrs: Map<String, Any?> = emptyMap()) {
        val current = raw[id] ?: return
        val a = JSONObject(current.second.toString())
        for ((k, v) in attrs) if (v == null) a.remove(k) else a.put(k, v)
        raw[id] = state to a
    }
}

/** Home Assistant's registries: areas (rooms), and which entities are hidden or are settings. */
data class HaRegistry(
    val areaNames: Map<String, String> = emptyMap(),
    /** Entity → area, directly or through its device. */
    val entityArea: Map<String, String> = emptyMap(),
    /** Hidden entities and configuration/diagnostic ones: never picked for you. */
    val notForTiles: Set<String> = emptySet(),
) {
    fun area(id: String): String? = entityArea[id]?.let(areaNames::get)

    companion object {
        /**
         * From `config/area_registry/list`, `config/device_registry/list` and
         * `config/entity_registry/list_for_display` (`ai` area, `di` device, `ec` category, `hb` hidden).
         */
        fun parse(areas: JSONArray?, devices: JSONArray?, entities: JSONObject?): HaRegistry {
            val names = HashMap<String, String>()
            if (areas != null) for (i in 0 until areas.length()) {
                val a = areas.optJSONObject(i) ?: continue
                names[a.optString("area_id")] = a.optString("name")
            }
            val deviceArea = HashMap<String, String>()
            if (devices != null) for (i in 0 until devices.length()) {
                val d = devices.optJSONObject(i) ?: continue
                val area = d.optString("area_id")
                if (area.isNotEmpty() && !d.isNull("area_id")) deviceArea[d.optString("id")] = area
            }
            val entityArea = HashMap<String, String>()
            val skip = HashSet<String>()
            val list = entities?.optJSONArray("entities")
            if (list != null) for (i in 0 until list.length()) {
                val e = list.optJSONObject(i) ?: continue
                val id = e.optString("ei")
                if (id.isEmpty()) continue
                val area = e.optString("ai").takeIf { it.isNotEmpty() && !e.isNull("ai") }
                    ?: e.optString("di").takeIf { it.isNotEmpty() && !e.isNull("di") }?.let(deviceArea::get)
                if (area != null) entityArea[id] = area
                if (e.optBoolean("hb", false) || e.has("ec") && !e.isNull("ec")) skip += id
            }
            return HaRegistry(names, entityArea, skip)
        }
    }
}

/**
 * Picks what Control Centre shows before you choose: lights first (they're what people reach for),
 * then switches, fans and the like, in rooms' order; never hidden entities or devices' settings.
 */
object HaDefaults {
    const val MaxTiles = 8
    const val MaxCameras = 4

    fun tiles(all: List<HaEntity>, reg: HaRegistry, count: Int = 4): List<String> {
        val order = listOf("light", "switch", "fan", "input_boolean")
        return all.asSequence()
            .filter { it.domain in order && it.id !in reg.notForTiles && it.state != "unavailable" }
            .sortedWith(compareBy<HaEntity>({ order.indexOf(it.domain) }, { reg.area(it.id) ?: "￿" }, { it.name.lowercase() }))
            .map { it.id }
            .take(count)
            .toList()
    }

    fun cameras(all: List<HaEntity>, reg: HaRegistry): List<String> =
        all.filter { it.domain == "camera" && it.id !in reg.notForTiles }
            .sortedBy { it.name.lowercase() }
            .take(1)
            .map { it.id }
}
