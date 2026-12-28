package app.londontrainer

import android.content.SharedPreferences
import java.lang.reflect.Proxy

/** Preferences kept in `values`, with only what the app uses. */
fun fakePrefs(values: MutableMap<String, Any?>): SharedPreferences {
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
