package com.trulysuite.truly_narcolepsy

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Truly Awake's settings saved under a name, and put back (the user asked,
 * 2026-11-18: "Add ability to save the settings to a profile, and ability
 * to load a profile. By default creating a Driving profile").
 *
 * A profile is every setting in NarcolepsySettings' store but the watch's
 * running state and the last check; each value kept with its type. Loading
 * one writes them back (the plugin then starts or stops the watch to match
 * its two challenges). Kept in their own store, on the phone only.
 */
object NarcolepsyProfiles {
    private const val PREFS = "truly_narcolepsy_profiles"
    private const val NAMES = "names"
    private const val SEEDED = "seeded"
    private const val SEEDED_NAMES = "seeded_names"
    private const val PREFIX = "profile_"
    /**
     * The idle-check-only profile, "Relaxing" since 2026-12-13 (the user
     * asked: "RENAME THE PROFILE"; it was "Driving", while the store text
     * says never to rely on Truly Awake for driving). A phone with a saved
     * "Driving" has it renamed by [seed]; its mark keeps the old word so it
     * is not made again.
     */
    const val RELAXING = "Relaxing"
    private const val OLD_DRIVING = "Driving"
    const val DESK_JOB = "Desk Job"

    /**
     * The profiles made for the user, each once (2026-11-18): name, the
     * mark kept once made (a new mark makes it again, over the old: Desk
     * Job's first settings were replaced by the user's the same night),
     * settings.
     */
    private val starters: List<Triple<String, String, Map<String, Any>>>
        get() = listOf(
            // "#2": the user's own settings for it, the same night.
            Triple(RELAXING, "$OLD_DRIVING#2", NarcolepsySettings.RELAXING),
            Triple(DESK_JOB, "$DESK_JOB#2", NarcolepsySettings.DESK_JOB),
        )

    private fun store(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The profiles' names, in the order made; Relaxing made the first time. */
    fun names(context: Context): List<String> {
        seed(context)
        val raw = store(context).getString(NAMES, "[]") ?: "[]"
        val a = JSONArray(raw)
        return List(a.length()) { a.getString(it) }
    }

    private fun setNames(context: Context, names: List<String>) {
        store(context).edit().putString(NAMES, JSONArray(names).toString()).apply()
    }

    /**
     * Each starter profile made once, added to a phone that has the others
     * already (deleting one later is the user's choice: it is not made
     * again).
     */
    private fun seed(context: Context) {
        val s = store(context)
        val done = JSONArray(s.getString(SEEDED_NAMES, null) ?: "[]").let { a ->
            MutableList(a.length()) { a.getString(it) }
        }
        // Driving was made before this list (the first build with profiles).
        if (s.getBoolean(SEEDED, false) && OLD_DRIVING !in done) done.add(OLD_DRIVING)
        val names = JSONArray(s.getString(NAMES, "[]") ?: "[]").let { a ->
            MutableList(a.length()) { a.getString(it) }
        }
        val e = s.edit()
        var changed = false
        // A saved "Driving" becomes "Relaxing" (2026-12-13), its settings
        // kept, unless the user already has a "Relaxing" of their own.
        val i = names.indexOf(OLD_DRIVING)
        if (i >= 0 && RELAXING !in names) {
            s.getString(PREFIX + OLD_DRIVING, null)?.let { e.putString(PREFIX + RELAXING, it) }
            e.remove(PREFIX + OLD_DRIVING)
            names[i] = RELAXING
            changed = true
        }
        for ((name, mark, settings) in starters) {
            if (mark in done) continue
            val json = JSONObject()
            for ((k, v) in settings) json.put(k, typed(v))
            e.putString(PREFIX + name, json.toString())
            if (name !in names) names.add(name)
            done.add(mark)
            changed = true
        }
        if (!changed) return
        e.putString(NAMES, JSONArray(names).toString())
            .putString(SEEDED_NAMES, JSONArray(done).toString())
            .putBoolean(SEEDED, true)
            .apply()
    }

    /** The settings now, saved as [name] (replacing one of that name). */
    fun save(context: Context, name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        val json = JSONObject()
        for ((k, v) in NarcolepsySettings.store(context).all) {
            if (k in NarcolepsySettings.NOT_IN_PROFILE || v == null) continue
            json.put(k, typed(v))
        }
        val names = names(context).toMutableList()
        if (n !in names) names.add(n)
        store(context).edit().putString(PREFIX + n, json.toString()).apply()
        setNames(context, names)
        return true
    }

    /** [name]'s settings written back; false when there is none. */
    fun load(context: Context, name: String): Boolean {
        val raw = store(context).getString(PREFIX + name, null) ?: return false
        val json = JSONObject(raw)
        val e = NarcolepsySettings.store(context).edit()
        for (k in json.keys()) {
            if (k in NarcolepsySettings.NOT_IN_PROFILE) continue
            val t = json.getJSONObject(k)
            when (t.getString("t")) {
                "b" -> e.putBoolean(k, t.getBoolean("v"))
                "i" -> e.putInt(k, t.getInt("v"))
                "l" -> e.putLong(k, t.getLong("v"))
                "f" -> e.putFloat(k, t.getDouble("v").toFloat())
                "s" -> e.putString(k, t.getString("v"))
            }
        }
        e.apply()
        return true
    }

    fun delete(context: Context, name: String) {
        store(context).edit().remove(PREFIX + name).apply()
        setNames(context, names(context).filter { it != name })
    }

    private fun typed(v: Any): JSONObject = JSONObject().apply {
        when (v) {
            is Boolean -> { put("t", "b"); put("v", v) }
            is Int -> { put("t", "i"); put("v", v) }
            is Long -> { put("t", "l"); put("v", v) }
            is Float -> { put("t", "f"); put("v", v.toDouble()) }
            is Double -> { put("t", "f"); put("v", v) }
            else -> { put("t", "s"); put("v", v.toString()) }
        }
    }
}
