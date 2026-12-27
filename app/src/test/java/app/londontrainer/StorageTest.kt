package app.londontrainer

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import com.tbse.london.Grade

class StorageTest {
    private val files = mutableMapOf<String, MutableMap<String, Any?>>()
    private val store = ProgressStore(::prefs, ::asset)
    private val french = OPENINGS.byId("french")!!
    private val today = 100L

    @Test fun upgradingFromTwentyOneKeepsLondonProgressInTheOriginalFile() {
        val old = mutableMapOf<String, Any?>(
            "cards" to "${LONDON_REP.keys[0]}:4:120:2",
            "streak" to 12, "lastDay" to 99L, "lines" to 17, "cleanLines" to 9,
            "migratedV1" to true, "teach" to false,
        )
        files["trainer"] = old.toMutableMap()
        val launchOpening = OPENINGS.choose(prefs("trainer").getString(OpeningKey, null), OPENINGS.offered(true))
        val progress = store.memory(launchOpening, today)
        assertEquals(LONDON, launchOpening)
        assertEquals(old["cards"], progress.serialize())
        assertEquals(12, progress.streak)
        assertEquals(99L, progress.lastDay)
        assertEquals(17, progress.lines)
        assertEquals(9, progress.cleanLines)
        assertEquals(old, files["trainer"])
        assertTrue(store.memory(french, today).cards.isEmpty())
    }

    @Test fun oldNodeIdsMigrateOnlyOnceAndOnlyIntoLondon() {
        files["progress-2551"] = mutableMapOf("seen" to setOf("0", "1"), "missed" to setOf("1"), "runs" to 7, "clean" to 4)
        assertTrue(store.memory(french, today).cards.isEmpty())
        val progress = store.memory(LONDON, today)
        assertEquals(2, progress.cards.size)
        assertEquals(1, progress.cards.values.count { it.lapses == 1 && it.box == 0 })
        assertEquals(7, progress.lines)
        assertEquals(4, progress.cleanLines)
        progress.reset()
        assertTrue(store.memory(LONDON, today).cards.isEmpty())
    }

    @Test fun cardsRunsAndStreaksPersistInSeparateFilesEvenWhenPositionKeysOverlap() {
        val key = LONDON_REP.keys[0]
        val london = store.memory(LONDON, today)
        london.grade(key, Grade.Clean, today - 1)
        london.grade(key, Grade.Clean, today)
        london.lineDone(clean = true)
        val other = store.memory(french, today)
        other.grade(key, Grade.Missed, today)
        other.lineDone(clean = false)
        val reopenedLondon = store.memory(LONDON, today)
        val reopenedFrench = store.memory(french, today)
        assertEquals(today + 3, reopenedLondon.cards.getValue(key).due)
        assertEquals(today, reopenedFrench.cards.getValue(key).due)
        assertEquals(2, reopenedLondon.streak)
        assertEquals(1, reopenedFrench.streak)
        assertEquals(1, reopenedLondon.cleanLines)
        assertEquals(0, reopenedFrench.cleanLines)
        reopenedFrench.reset()
        assertEquals(1, store.memory(LONDON, today).lines)
        assertTrue(store.memory(french, today).cards.isEmpty())
    }

    private fun prefs(name: String): SharedPreferences {
        val values = files.getOrPut(name) { mutableMapOf() }
        return proxy(SharedPreferences::class.java) { method, args ->
            when (method) {
                "contains" -> values.containsKey(args[0])
                "getString", "getStringSet", "getInt", "getLong", "getBoolean" -> values.getOrDefault(args[0] as String, args[1])
                "edit" -> {
                    val pending = mutableMapOf<String, Any?>()
                    lateinit var edit: SharedPreferences.Editor
                    edit = proxy(SharedPreferences.Editor::class.java) { action, operands ->
                        when (action) {
                            "commit", "apply" -> {
                                values.putAll(pending)
                                if (action == "commit") true else null
                            }
                            "putString", "putInt", "putLong", "putBoolean" -> {
                                pending[operands[0] as String] = operands[1]
                                edit
                            }
                            else -> error("Unexpected editor method: $action")
                        }
                    }
                    edit
                }
                else -> error("Unexpected preferences method: $method")
            }
        }
    }

    private fun <T> proxy(type: Class<T>, call: (String, Array<out Any?>) -> Any?): T =
        type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        })!!
}
