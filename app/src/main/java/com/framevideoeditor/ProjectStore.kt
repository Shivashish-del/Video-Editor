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
    fun duplicate(id: String) = list().firstOrNull { it.id == id }?.let { create(it.name + " copy") }
    fun delete(id: String) { prefs.edit().putString("items", encode(list().filterNot { it.id == id })).apply() }
    private fun encode(items: List<SavedProject>) = JSONArray().apply {
        items.forEach { p -> put(JSONObject().apply { put("id", p.id); put("name", p.name); put("createdAt", p.createdAt); put("updatedAt", p.updatedAt); put("durationMs", p.durationMs) }) }
    }.toString()
}