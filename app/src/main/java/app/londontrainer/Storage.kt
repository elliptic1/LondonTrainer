package app.londontrainer

import android.content.SharedPreferences
import org.json.JSONArray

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

/** Saved progress, written back on every change, so leaving mid-line never loses what was just learned. */
fun loadMemory(prefs: SharedPreferences) = Memory(
    parseCards(prefs.getString("cards", "").orEmpty()),
    prefs.getInt("streak", 0),
    prefs.getLong("lastDay", Long.MIN_VALUE),
    prefs.getInt("lines", 0),
    prefs.getInt("cleanLines", 0),
) { m ->
    prefs.edit()
        .putString("cards", m.serialize())
        .putInt("streak", m.streak).putLong("lastDay", m.lastDay)
        .putInt("lines", m.lines).putInt("cleanLines", m.cleanLines)
        .apply()
}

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
class ProgressStore(private val prefs: (String) -> SharedPreferences, private val read: (String) -> String) {
    fun memory(opening: Opening, today: Long): Memory {
        val file = prefs(progressFile(opening.id))
        opening.legacy?.let { path ->
            migrateV1(file, prefs(V1File), { JSONArray(read(path)).let { a -> List(a.length()) { a.getString(it) } } }, today)
        }
        return loadMemory(file)
    }

    /** An opening's cards and last practice day, read without migrating or writing anything (for the reminder). */
    fun peek(opening: Opening): Pair<Map<String, Card>, Long> = prefs(progressFile(opening.id)).let {
        parseCards(it.getString("cards", "").orEmpty()) to it.getLong("lastDay", Long.MIN_VALUE)
    }
}
