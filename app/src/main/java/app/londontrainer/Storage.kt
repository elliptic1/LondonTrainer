package app.londontrainer

import android.content.SharedPreferences
import org.json.JSONArray
import java.io.File
import java.util.UUID

/** Settings (sound, teaching, board, chosen opening) live here, and so does London's progress, from before other openings. */
const val SettingsFile = "trainer"

/** The key in [SettingsFile] that remembers the chosen opening. Absent after an upgrade from 2.1, which means London. */
const val OpeningKey = "opening"

/** v1 progress: node ids into the original 2,551-node London repertoire. */
private const val V1File = "progress-2551"

/**
 * Where an opening's progress is saved. Every opening has its own file with the same keys, so nothing is shared
 * between openings. London keeps the file and keys that 2.0 and 2.1 wrote: an upgrade migrates nothing.
 * Never rename a shipped opening's id: its progress is found by it.
 */
fun progressFile(openingId: String) = if (openingId == LondonId) SettingsFile else "$SettingsFile-$openingId"

/** This phone's lines go under `device`. Older versions saved only totals: those belong to [LegacyDevice]. */
fun loadProgress(prefs: SharedPreferences, device: String = LegacyDevice) = Progress(
    parseCards(prefs.getString("cards", "").orEmpty()),
    prefs.getInt("streak", 0),
    prefs.getLong("lastDay", Long.MIN_VALUE),
    if (prefs.contains("counts")) parseCounts(prefs.getString("counts", "").orEmpty())
    else Count(prefs.getInt("lines", 0), prefs.getInt("cleanLines", 0)).let { if (it == Count()) emptyMap() else mapOf(LegacyDevice to it) },
    parseResets(prefs.getString("resets", "").orEmpty()),
    prefs.getInt("blitzBest", 0),
    parseBadges(prefs.getString("badges", "").orEmpty()),
    parseDays(prefs.getString("days", "").orEmpty()),
    parseTallies(prefs.getString("tallies", "").orEmpty()),
).let { if (prefs.contains("days")) it else it.seeded() }.let { if (prefs.contains("resets") || it == Progress()) it else it.copy(resets = mapOf(device to 0)) }

/**
 * Credit for practice done before 2.3 had XP, and the streak's days carried over. It comes from the old figures alone and
 * goes under [LegacyDevice] with the old lines, so phones restored from one backup agree on it and it's never paid twice.
 */
fun Progress.seeded(): Progress {
    val xp = lines.toLong() * LineXp + cleanLines * CleanLineXp + cards.values.count { it.box >= 1 } * RecalledXp
    val old = counts[LegacyDevice] ?: Count()
    return copy(
        counts = if (xp == 0L) counts else counts + (LegacyDevice to old.copy(xp = xp)),
        days = if (streak <= 0 || lastDay == Long.MIN_VALUE) emptyMap() else (0 until minOf(streak, 3650)).associate { lastDay - it to 0 },
    )
}

/**
 * Saved progress, written back on every change, so leaving mid-line never loses what was just learned. Badges it had
 * already earned before there were badges are added here, and saved with the next change.
 */
fun loadMemory(prefs: SharedPreferences, device: String = LegacyDevice) = Memory(loadProgress(prefs, device).settled(), device, prefs.getLong("resetAt", 0)) { m ->
    prefs.edit()
        .putString("cards", m.serialize())
        .putInt("streak", m.streak).putLong("lastDay", m.lastDay)
        .putInt("lines", m.lines).putInt("cleanLines", m.cleanLines)
        .putString("counts", serializeCounts(m.progress.counts)) // empty after a reset, but present: the old totals stay gone
        .putString("resets", serializeResets(m.progress.resets)).putLong("resetAt", m.resetAt)
        .putInt("blitzBest", m.blitzBest)
        .putString("badges", serializeBadges(m.progress.badges))
        .putString("days", serializeDays(m.progress.days))
        .putString("tallies", serializeTallies(m.progress.tallies))
        .apply()
}

/** A random id for this install, which counts its own lines. Kept out of Android backup: a second phone must not share it. */
fun deviceId(file: File): String =
    runCatching { UUID.fromString(file.readText()).toString() }.getOrNull()
        ?: UUID.randomUUID().toString().also { id -> runCatching { file.writeText(id) } }

/**
 * Turns v1 progress into position cards, once. The marker survives a progress reset so old data can't reappear,
 * and cards already saved by 2.x take precedence.
 */
fun migrateV1(progress: SharedPreferences, old: SharedPreferences, legacyKeys: () -> List<String>, today: Long) {
    if (progress.getBoolean("migratedV1", false)) return
    val migrated = migrateCards(legacyKeys(), old.getStringSet("seen", emptySet()).orEmpty(), old.getStringSet("missed", emptySet()).orEmpty(), today)
    val current = parseCards(progress.getString("cards", "").orEmpty())
    val edit = progress.edit()
    if (migrated.keys.any { it !in current }) edit.putString("cards", Memory(migrated + current).serialize())
    if (!progress.contains("lines")) edit.putInt("lines", old.getInt("runs", 0))
    if (!progress.contains("cleanLines")) edit.putInt("cleanLines", old.getInt("clean", 0))
    edit.putBoolean("migratedV1", true).commit()
}

/** Each opening's saved progress. `prefs` opens a preferences file by name; `read` reads an asset by path. */
class ProgressStore(
    private val prefs: (String) -> SharedPreferences,
    private val read: (String) -> String,
    private val device: String = LegacyDevice,
) {
    fun memory(opening: Opening, today: Long): Memory {
        val file = prefs(progressFile(opening.id))
        opening.legacy?.let { path ->
            migrateV1(file, prefs(V1File), { JSONArray(read(path)).let { a -> List(a.length()) { a.getString(it) } } }, today)
        }
        return loadMemory(file, device)
    }

    /** An opening's cards and last practice day, read without migrating or writing anything (for the reminder). */
    fun peek(opening: Opening): Pair<Map<String, Card>, Long> = prefs(progressFile(opening.id)).let {
        parseCards(it.getString("cards", "").orEmpty()) to it.getLong("lastDay", Long.MIN_VALUE)
    }
}
