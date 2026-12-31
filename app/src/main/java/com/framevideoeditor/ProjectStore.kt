package com.framevideoeditor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedProject(val id: String, val name: String, val createdAt: Long, val updatedAt: Long, val durationMs: Long = 0)
class ProjectStore(context: Context) {
    private val prefs = context.getSharedPreferences("projects", Context.MODE_PRIVATE)
    fun list(): List<SavedProject> = runCatching {
        val a = JSONArray(prefs.getString("items", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SavedProject(o.getString("id"), o.getString("name"), o.getLong("createdAt"), o.getLong("updatedAt"), o.optLong("durationMs"))
        }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())
    fun create(name: String = "New project"): SavedProject {
        val now = System.currentTimeMillis()
        return SavedProject(UUID.randomUUID().toString(), name, now, now).also { save(it) }
    }
    fun save(p: SavedProject) {
        val all = list().filterNot { it.id == p.id } + p
        prefs.edit().putString("items", encode(all)).apply()
    }
    fun duplicate(id: String) {
        val projects = list()
        val original = projects.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        val copy = original.copy(id = UUID.randomUUID().toString(), name = original.name + " copy", createdAt = now, updatedAt = now)
        prefs.edit().putString("items", encode(projects + copy))
            .putString("edit:${copy.id}", prefs.getString("edit:$id", null)).apply()
    }
    fun delete(id: String) {
        val edit = prefs.edit().putString("items", encode(list().filterNot { it.id == id })).remove("edit:$id").remove("previous:$id")
        RewardPlacement.entries.filter { it.lasting }.forEach { edit.remove(rewardKey(id, it)) }
        edit.apply()
    }

    internal fun rewardUnlocked(id: String, placement: RewardPlacement): Boolean =
        placement.lasting && prefs.getBoolean(rewardKey(id, placement), false)

    internal fun unlockReward(id: String, placement: RewardPlacement) {
        if (placement.lasting && list().any { it.id == id }) prefs.edit().putBoolean(rewardKey(id, placement), true).apply()
    }

    private fun rewardKey(id: String, placement: RewardPlacement) = "reward:$id:${placement.name}"
    private fun decode(key: String): EditorSnapshot? = prefs.getString(key, null)?.let {
        runCatching { JSONObject(it).editorSnapshot() }.getOrNull()
    }

    internal fun readEdit(id: String): EditorSnapshot? = decode("edit:$id") ?: decode("previous:$id")
    fun hasPrevious(id: String) = prefs.contains("previous:$id")

    fun recover(id: String): SavedProject {
        val project = list().first { it.id == id }
        return restoreCopy(project.name, requireNotNull(decode("previous:$id")))
    }

    internal fun restoreCopy(name: String, snapshot: EditorSnapshot): SavedProject {
        val now = System.currentTimeMillis()
        val copy = SavedProject(UUID.randomUUID().toString(), name.take(80) + " (restored)", now, now,
            snapshot.clips.sumOf { it.length() })
        val encoded = snapshot.toJson().toString()
        prefs.edit().putString("items", encode(list() + copy)).putString("edit:${copy.id}", encoded).apply()
        return copy
    }

    internal fun saveEdit(id: String, snapshot: EditorSnapshot, encoded: String) {
        val projects = list()
        val project = projects.firstOrNull { it.id == id } ?: return
        val previous = prefs.getString("edit:$id", null)
        if (previous == encoded) return
        val updated = project.copy(updatedAt = System.currentTimeMillis(), durationMs = snapshot.clips.sumOf { it.length() })
        prefs.edit().putString("items", encode(projects.map { if (it.id == id) updated else it }))
            .apply { if (previous != null) putString("previous:$id", previous) }
            .putString("edit:$id", encoded).apply()
    }
    fun rename(id: String, name: String) {
        val project = list().firstOrNull { it.id == id } ?: return
        if (name.isNotBlank()) save(project.copy(name = name.trim(), updatedAt = System.currentTimeMillis()))
    }
    private fun encode(items: List<SavedProject>) = JSONArray().apply {
        items.forEach { p -> put(JSONObject().apply { put("id", p.id); put("name", p.name); put("createdAt", p.createdAt); put("updatedAt", p.updatedAt); put("durationMs", p.durationMs) }) }
    }.toString()
}
