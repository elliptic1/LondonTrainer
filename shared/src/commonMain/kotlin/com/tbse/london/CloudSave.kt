package com.tbse.london

import kotlinx.serialization.json.*

private const val SaveFormat = 1

/** One opening's progress as data, for saving elsewhere. */
data class SavedMemory(val cards: Map<String, Card>, val streak: Int, val lastDay: Long, val lines: Int, val cleanLines: Int) {
    fun merge(other: SavedMemory): SavedMemory {
        val (early, late) = if (lastDay <= other.lastDay) this to other else other to this
        val lateStart = late.lastDay - late.streak + 1
        val joined = early.streak > 0 && late.streak > 0 && early.lastDay >= lateStart - 1
        val start = if (joined) minOf(lateStart, early.lastDay - early.streak + 1) else lateStart
        return SavedMemory(
            cards = mergeCards(cards, other.cards),
            streak = if (late.streak == 0) 0 else (late.lastDay - start + 1).toInt(),
            lastDay = late.lastDay,
            // ponytail: the larger count, not the sum. Player.counts adds devices up properly; these only feed one line of text.
            lines = maxOf(lines, other.lines),
            cleanLines = maxOf(cleanLines, other.cleanLines),
        )
    }
}

/** Settings that follow the player. The most recently changed set wins; `at` is 0 if they were never changed. */
data class SavedSettings(val at: Long = 0, val values: Map<String, String> = emptyMap())

/**
 * A whole cloud save. `ids` names the save: a device remembers it, and so can tell its own save from another
 * account's. Merging is commutative and idempotent, and no part of it ever goes backwards.
 */
data class CloudSave(val ids: Set<String>, val player: PlayerState, val openings: Map<String, SavedMemory>, val settings: SavedSettings) {
    fun merge(other: CloudSave) = CloudSave(
        ids + other.ids,
        player.merge(other.player),
        (openings.keys + other.openings.keys).associateWith { id ->
            val a = openings[id]
            val b = other.openings[id]
            if (a != null && b != null) a.merge(b) else a ?: b!!
        },
        if (other.settings.at > settings.at) other.settings else settings,
    )

    fun encode(): String = buildJsonObject {
        put("format", SaveFormat)
        put("ids", JsonArray(ids.sorted().map(::JsonPrimitive)))
        put("player", encodePlayerJson(player))
        putJsonObject("openings") {
            for ((id, m) in openings) putJsonObject(id) {
                put("cards", serializeCards(m.cards))
                put("streak", m.streak)
                put("lastDay", m.lastDay)
                put("lines", m.lines)
                put("clean", m.cleanLines)
            }
        }
        putJsonObject("settings") {
            put("at", settings.at)
            putJsonObject("values") { settings.values.forEach { (k, v) -> put(k, v) } }
        }
    }.toString()
}

/** Null if this version can't read it: a newer format, or damage. The caller must then leave it alone. */
fun decodeCloudSave(text: String): CloudSave? = runCatching {
    val o = Json.parseToJsonElement(text).jsonObject
    require(o.getValue("format").jsonPrimitive.int == SaveFormat)
    val settings = o.getValue("settings").jsonObject
    CloudSave(
        ids = o.getValue("ids").jsonArray.map { it.jsonPrimitive.content }.toSet(),
        player = decodePlayerJson(o.getValue("player").jsonObject),
        openings = o.getValue("openings").jsonObject.mapValues { (_, value) ->
            val m = value.jsonObject
            SavedMemory(
                parseCards(m.getValue("cards").jsonPrimitive.content),
                m.getValue("streak").jsonPrimitive.int,
                m.getValue("lastDay").jsonPrimitive.long,
                m.getValue("lines").jsonPrimitive.int,
                m.getValue("clean").jsonPrimitive.int,
            )
        },
        settings = SavedSettings(settings.getValue("at").jsonPrimitive.long, settings.getValue("values").jsonObject.mapValues { it.value.jsonPrimitive.content }),
    )
}.getOrNull()

private fun countsJson(counts: Counts) = buildJsonObject {
    for ((device, tallies) in counts) putJsonObject(device) { tallies.forEach { (k, n) -> put(k, n) } }
}

private fun parseCounts(o: JsonObject): Counts =
    o.mapValues { (_, tallies) -> tallies.jsonObject.mapValues { it.value.jsonPrimitive.long.coerceAtLeast(0) } }

private fun encodePlayerJson(s: PlayerState) = buildJsonObject {
    put("counts", countsJson(s.counts))
    putJsonObject("days") { s.days.forEach { (day, bits) -> put(day.toString(), bits) } }
    put("tallyDay", s.tallyDay)
    put("tally", countsJson(s.tally))
    put("done", JsonArray(s.done.sorted().map(::JsonPrimitive)))
    put("blitz", s.blitz)
}

private fun decodePlayerJson(o: JsonObject) = PlayerState(
    counts = parseCounts(o.getValue("counts").jsonObject),
    days = o.getValue("days").jsonObject.entries.associate { (day, bits) -> day.toLong() to bits.jsonPrimitive.int },
    tallyDay = o.getValue("tallyDay").jsonPrimitive.long,
    tally = parseCounts(o.getValue("tally").jsonObject),
    done = o.getValue("done").jsonArray.map { it.jsonPrimitive.content }.toSet(),
    blitz = o.getValue("blitz").jsonPrimitive.int.coerceAtLeast(0),
)

fun encodePlayer(state: PlayerState): String = encodePlayerJson(state).toString()

fun decodePlayer(text: String): PlayerState? = runCatching { decodePlayerJson(Json.parseToJsonElement(text).jsonObject) }.getOrNull()

/** Why the app is looking at the cloud save. */
enum class SyncReason { Routine, ServerChange, AccountChange }

/**
 * Whether this device's progress may be mixed with the cloud save, without asking. `mine` is every save id this
 * device has been part of, `cloud` the ids in the save (null if there isn't one), `paused` whether an account
 * switch is still waiting for the player to decide.
 *
 * A device that has never synced may join any save. Otherwise the save must be one it knows, or have arrived by
 * itself (two devices that each started a save while offline). An account that is new to this device waits.
 */
fun maySync(mine: Set<String>, cloud: Set<String>?, reason: SyncReason, paused: Boolean): Boolean = when {
    cloud != null && cloud.any { it in mine } -> true
    paused -> false
    mine.isEmpty() -> true
    cloud == null -> false
    else -> reason == SyncReason.ServerChange
}
