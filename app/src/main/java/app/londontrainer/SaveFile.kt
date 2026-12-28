package app.londontrainer

import org.json.JSONException
import org.json.JSONObject

/**
 * The version of the saved game this build reads and writes. Raise it whenever an older build would lose or misread
 * something, including a new review interval: older builds then leave the save alone and ask for an update.
 */
const val SaveFormat = 1

/** Who gets the lines finished before each phone counted its own. The same on every phone, so a restored backup can't count twice. */
const val LegacyDevice = "legacy"

/**
 * A phone counts under its device id, and under a new id after each reset: "device~time of the reset". Counts merge to
 * the larger, so under the old id new ones would hide behind old progress that comes back from a save.
 */
fun countingId(device: String, resetAt: Long) = if (resetAt == 0L) device else "$device~$resetAt"

/** The device a counting id belongs to. */
fun phoneOf(id: String) = id.substringBefore('~')

/** The reset a counting id dates from, or 0 for a phone's first. */
fun idSince(id: String) = id.substringAfter('~', "").toLongOrNull() ?: 0

/** One phone's lifetime counts. Each only ever goes up. */
data class Count(
    val lines: Int = 0,
    val clean: Int = 0,
    /** For everything but quests and milestones, which are worked out instead: see [totalXp]. */
    val xp: Long = 0,
    /** Right moves from memory at the first try, outside Blitz, and how many of them answered one of Black's surprises. */
    val recalled: Int = 0,
    val adjustments: Int = 0,
    val branches: Int = 0,
    val blitzMoves: Int = 0,
) {
    fun merge(o: Count) = Count(
        maxOf(lines, o.lines), maxOf(clean, o.clean), maxOf(xp, o.xp), maxOf(recalled, o.recalled),
        maxOf(adjustments, o.adjustments), maxOf(branches, o.branches), maxOf(blitzMoves, o.blitzMoves),
    )
}

/** What one phone did on one day, for the daily quests. Every figure only ever goes up. */
data class Tally(
    /** Right moves from memory at the first try, outside Blitz. */
    val recalled: Int = 0,
    /** The recalled moves that answered one of Black's surprises. */
    val adjustments: Int = 0,
    val lines: Int = 0,
    val cleanLines: Int = 0,
    /** Branch Drills finished. */
    val branches: Int = 0,
    /** Right moves in finished Blitz runs. */
    val blitzMoves: Int = 0,
) {
    private fun with(o: Tally, pick: (Int, Int) -> Int) = Tally(
        pick(recalled, o.recalled), pick(adjustments, o.adjustments), pick(lines, o.lines),
        pick(cleanLines, o.cleanLines), pick(branches, o.branches), pick(blitzMoves, o.blitzMoves),
    )

    operator fun plus(other: Tally) = with(other, Int::plus)

    /** Two versions of the same phone's day. */
    fun merge(other: Tally) = with(other, ::maxOf)
}

/** Days of tallies kept: yesterday, today and tomorrow cover every pair of timezones, so phones in different ones can't push out each other's day. */
const val TallyDays = 3

/** One opening's progress. Merging is idempotent and gives the same result either way round, so phones can sync in any order. */
data class Progress(
    val cards: Map<String, Card> = emptyMap(),
    val streak: Int = 0,
    val lastDay: Long = Long.MIN_VALUE,
    /** By device id. Each phone only ever raises its own. */
    val counts: Map<String, Count> = emptyMap(),
    /** Every phone whose learning may be in here, by device id, with the latest reset that covered that phone (0: none). */
    val resets: Map<String, Long> = emptyMap(),
    /** The longest Blitz Survival streak. */
    val blitzBest: Int = 0,
    /** Milestones and achievements ("a:" first) earned. They stay earned, and ids this version doesn't know are kept. */
    val badges: Set<String> = emptySet(),
    /** Every epoch day practiced, with a bit for each of its quests that's done. */
    val days: Map<Long, Int> = emptyMap(),
    /** By epoch day, then device id: what each phone did on the latest [TallyDays] days. */
    val tallies: Map<Long, Map<String, Tally>> = emptyMap(),
) {
    val lines get() = counts.values.sumOf { it.lines }
    val cleanLines get() = counts.values.sumOf { it.clean }
    val adjustments get() = counts.values.sumOf { it.adjustments }

    /** Practiced days in a row up to today. A streak survives until a full day is skipped. */
    fun streakOn(today: Long): Int {
        var day = if (today in days) today else today - 1
        var n = 0
        while (day-- in days) n++
        return n
    }

    val bestStreak: Int get() {
        var best = 0
        var run = 0
        var last = Long.MIN_VALUE
        for (day in days.keys.sorted()) {
            run = if (day == last + 1) run + 1 else 1
            best = maxOf(best, run)
            last = day
        }
        return best
    }

    /** A later reset covered every phone `other` holds learning from, so all of it has been cleared. */
    private fun clears(other: Progress): Boolean {
        if (other.resets.isEmpty()) return false
        val latest = HashMap<String, Long>()
        for ((id, at) in resets) latest.merge(phoneOf(id), at, ::maxOf)
        // A reset covers the phone, even if it had moved on to a new counting id nobody had heard of yet.
        return other.resets.all { (id, at) -> (resets[id] ?: -1) > at || (latest[phoneOf(id)] ?: -1) > maxOf(at, idSince(id)) }
    }

    /** Without tallies further ahead than any timezone: those can only come from a clock that was wrong. */
    fun upTo(today: Long) = if (tallies.keys.all { it <= today + 1 }) this else copy(tallies = tallies.filterKeys { it <= today + 1 })

    fun merge(other: Progress): Progress {
        if (clears(other)) return this
        if (other.clears(this)) return other
        val (streak, lastDay) = mergeStreaks(streak to lastDay, other.streak to other.lastDay)
        return Progress(
            cards.mergeWith(other.cards) { a, b -> maxOf(a, b, CardOrder) },
            streak,
            lastDay,
            counts.mergeWith(other.counts) { a, b -> a.merge(b) },
            resets.mergeWith(other.resets, ::maxOf),
            maxOf(blitzBest, other.blitzBest),
            badges + other.badges,
            days.mergeWith(other.days, Int::or),
            tallies.mergeWith(other.tallies) { a, b -> a.mergeWith(b, Tally::merge) }.latest(),
        )
    }
}

/** The latest days win, whichever side they came from. */
fun Map<Long, Map<String, Tally>>.latest() = if (size <= TallyDays) this else keys.sortedDescending().take(TallyDays).associateWith(::getValue)

/** [review] only ever moves a card up this order, so of two versions the greater is the one that has seen more. */
val CardOrder: Comparator<Card> = compareBy({ it.lapses }, { it.box }, { it.due })

private fun <K, V> Map<K, V>.mergeWith(other: Map<K, V>, pick: (V, V) -> V): Map<K, V> {
    val changed = buildMap {
        for ((key, theirs) in other) {
            val mine = this@mergeWith[key]
            val picked = if (mine == null) theirs else pick(mine, theirs)
            if (picked != mine) put(key, picked)
        }
    }
    return if (changed.isEmpty()) this else this + changed
}

/** A streak is the run of days ending on `lastDay`. Runs that touch join up; otherwise the later one is current. */
private fun mergeStreaks(a: Pair<Int, Long>, b: Pair<Int, Long>): Pair<Int, Long> {
    val (early, late) = if (compareValuesBy(a, b, { it.second }, { it.first }) <= 0) a to b else b to a
    if (early.first <= 0 || late.first <= 0) return if (late.first <= 0 && early.first > 0) early else late
    // Counted back from the later end, so neither Long.MIN_VALUE nor a silly streak can overflow.
    val gap = late.second - early.second
    if (gap < 0 || gap > late.first) return late
    return maxOf(late.first.toLong(), early.first + gap).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() to late.second
}

/** The settings that follow the player, and when they last changed (0: never). */
data class SavedSettings(val sound: Boolean = true, val teach: Boolean = true, val board: Int = 0, val at: Long = 0, val hard: Boolean = false)

/** Everything in the Play Games saved game. */
data class SaveFile(val openings: Map<String, Progress> = emptyMap(), val settings: SavedSettings = SavedSettings()) {
    fun upTo(today: Long) = copy(openings = openings.mapValues { it.value.upTo(today) })

    /** Openings only one side knows are kept as they are. If settings changed at the same moment, this side's stay. */
    fun merge(other: SaveFile) = SaveFile(
        openings.mergeWith(other.openings) { a, b -> a.merge(b) },
        if (other.settings.at > settings.at) other.settings else settings,
    )
}

fun encodeSave(save: SaveFile): ByteArray {
    val openings = JSONObject()
    for ((id, p) in save.openings) {
        val o = JSONObject().put("cards", serializeCards(p.cards)).put("counts", serializeCounts(p.counts)).put("resets", serializeResets(p.resets)).put("streak", p.streak)
            .put("blitzBest", p.blitzBest).put("badges", serializeBadges(p.badges)).put("days", serializeDays(p.days)).put("tallies", serializeTallies(p.tallies))
        if (p.lastDay != Long.MIN_VALUE) o.put("lastDay", p.lastDay)
        openings.put(id, o)
    }
    val root = JSONObject().put("format", SaveFormat).put("openings", openings)
    save.settings.takeIf { it.at > 0 }?.let {
        root.put("settings", JSONObject().put("sound", it.sound).put("teach", it.teach).put("board", it.board).put("at", it.at).put("hard", it.hard))
    }
    return root.toString().toByteArray()
}

sealed interface Decoded {
    class Ok(val save: SaveFile) : Decoded

    /** Written by a newer version of the app. */
    data object Newer : Decoded

    data object Unreadable : Decoded
}

/** A new saved game is empty. Anything else this can't read must never be overwritten. */
fun decodeSave(bytes: ByteArray): Decoded {
    if (bytes.isEmpty()) return Decoded.Ok(SaveFile())
    return try {
        val root = JSONObject(bytes.decodeToString())
        val format = root.getInt("format")
        if (format > SaveFormat) return Decoded.Newer
        if (format < 1) return Decoded.Unreadable
        val openings = root.getJSONObject("openings")
        val settings = root.optJSONObject("settings")
        Decoded.Ok(
            SaveFile(
                openings.keys().asSequence().associateWith { id ->
                    val o = openings.getJSONObject(id)
                    Progress(
                        whole(o.getString("cards"), ::parseCards),
                        o.getInt("streak"),
                        if (o.has("lastDay")) o.getLong("lastDay") else Long.MIN_VALUE,
                        whole(o.getString("counts"), ::parseCounts),
                        whole(o.getString("resets"), ::parseResets),
                        o.optInt("blitzBest").coerceAtLeast(0),
                        parseBadges(o.optString("badges")),
                        whole(o.optString("days"), ::parseDays),
                        whole(o.optString("tallies"), ::parseTallies) { it.values.sumOf { day -> day.size } },
                    )
                },
                if (settings == null) SavedSettings()
                else SavedSettings(settings.getBoolean("sound"), settings.getBoolean("teach"), settings.getInt("board"), settings.getLong("at"), settings.optBoolean("hard")),
            ),
        )
    } catch (_: JSONException) {
        Decoded.Unreadable
    }
}

/** On the phone a bad entry is skipped. Here that would delete it from the save, so the whole save counts as unreadable. */
private fun <K, V> whole(saved: String, parse: (String) -> Map<K, V>, size: (Map<K, V>) -> Int = { it.size }): Map<K, V> = parse(saved).also {
    if (size(it) != if (saved.isEmpty()) 0 else saved.count { c -> c == ',' } + 1) throw JSONException("Bad entry")
}

fun serializeResets(resets: Map<String, Long>) = resets.entries.joinToString(",") { (id, at) -> "$id:$at" }

fun parseResets(saved: String): Map<String, Long> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val at = p.getOrNull(1)?.toLongOrNull()
    if (at == null || at < 0 || p[0].isBlank()) null else p[0] to at
}.toMap()

fun serializeCounts(counts: Map<String, Count>) = counts.entries.joinToString(",") { (id, c) -> "$id:${c.lines}:${c.clean}:${c.xp}:${c.recalled}:${c.adjustments}:${c.branches}:${c.blitzMoves}" }

/** Just the lines are enough: that's all a count once was. */
fun parseCounts(saved: String): Map<String, Count> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val n = p.drop(1).mapNotNull { it.toLongOrNull()?.takeIf { v -> v >= 0 } }
    fun at(i: Int) = n.getOrElse(i) { 0 }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    if (n.size != p.size - 1 || n.size != 2 && n.size != 7 || p[0].isBlank()) null
    else p[0] to Count(at(0), at(1), n.getOrElse(2) { 0 }, at(3), at(4), at(5), at(6))
}.toMap()

fun serializeBadges(badges: Set<String>) = badges.joinToString(",")

fun parseBadges(saved: String): Set<String> = saved.split(",").filterTo(LinkedHashSet()) { it.isNotBlank() }

fun serializeDays(days: Map<Long, Int>) = days.entries.joinToString(",") { (day, mask) -> "$day:$mask" }

fun parseDays(saved: String): Map<Long, Int> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val day = p[0].toLongOrNull()
    val mask = p.getOrNull(1)?.toIntOrNull()
    if (day == null || mask == null || mask < 0) null else day to mask
}.toMap()

fun serializeTallies(tallies: Map<Long, Map<String, Tally>>) = tallies.entries.flatMap { (day, phones) ->
    phones.map { (id, t) -> "$day:$id:${t.recalled}:${t.adjustments}:${t.lines}:${t.cleanLines}:${t.branches}:${t.blitzMoves}" }
}.joinToString(",")

fun parseTallies(saved: String): Map<Long, Map<String, Tally>> = saved.split(",").mapNotNull { entry ->
    val p = entry.split(":")
    val day = p[0].toLongOrNull()
    val n = p.drop(2).mapNotNull { it.toIntOrNull() }
    if (day == null || p.size != 8 || n.size != 6 || p[1].isBlank() || n.any { it < 0 }) null
    else Triple(day, p[1], Tally(n[0], n[1], n[2], n[3], n[4], n[5]))
}.groupBy { it.first }.mapValues { (_, phones) -> phones.associate { it.second to it.third } }
