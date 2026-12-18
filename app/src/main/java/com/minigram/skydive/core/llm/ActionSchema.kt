package com.minigram.skydive.core.llm

import org.json.JSONArray
import org.json.JSONObject

/**
 * One action the model asked the phone to perform. Coordinates are normalized fractions
 * (0..1) of screen width/height; `ref` addresses a numbered element from the accessibility
 * tree dump (preferred — re-validated against a fresh tree before the tap lands).
 */
data class AgentAction(
    val type: String,
    val x: Float? = null,
    val y: Float? = null,
    val toX: Float? = null,
    val toY: Float? = null,
    val ref: Int? = null,
    val direction: String? = null,
    val text: String? = null,
    val pkg: String? = null,
    val ms: Long? = null,
    /** The model explicitly marked this as consequential (send / delete / purchase…). */
    val confirm: Boolean = false,
) {
    /** Actions that always deserve a pause, plus anything the model flagged. */
    val isRisky: Boolean
        get() = confirm || type in RISKY_TYPES

    /** Short human-readable chip for the transcript, e.g. `tap @12` or `type "hello…"`. */
    fun label(): String = when (type) {
        "tap", "long_press" ->
            if (ref != null) "$type @$ref" else "$type (${fmt(x)}, ${fmt(y)})"
        "swipe" -> "swipe (${fmt(x)}, ${fmt(y)}) → (${fmt(toX)}, ${fmt(toY)})"
        "scroll" -> "scroll ${direction ?: "down"}"
        "type_text", "set_text" -> {
            val t = (text ?: "").replace('\n', ' ')
            val short = if (t.length > 28) t.take(28) + "…" else t
            "$type \"$short\""
        }
        "open_app" -> "open ${pkg ?: "app"}"
        "wait" -> "wait ${ms ?: 0} ms"
        "pointer" -> "point (${fmt(x)}, ${fmt(y)})"
        else -> type
    }

    private fun fmt(v: Float?) = v?.let { String.format("%.2f", it) } ?: "?"

    companion object {
        private val RISKY_TYPES = setOf("type_text", "set_text")

        val KNOWN_TYPES = setOf(
            "tap", "long_press", "swipe", "scroll", "back", "home", "recents",
            "notifications", "open_app", "type_text", "set_text", "wait", "pointer", "done"
        )

        fun fromJson(o: JSONObject): AgentAction? {
            val type = o.optString("type").lowercase().trim()
            if (type.isEmpty()) return null
            fun num(k: String): Float? = if (o.has(k) && !o.isNull(k)) o.getDouble(k).toFloat() else null
            return AgentAction(
                type = type,
                x = num("x") ?: num("x1"),
                y = num("y") ?: num("y1"),
                toX = num("to_x") ?: num("x2"),
                toY = num("to_y") ?: num("y2"),
                ref = if (o.has("ref") && !o.isNull("ref")) o.getInt("ref") else null,
                direction = o.optString("direction").ifBlank { null },
                text = if (o.has("text")) o.getString("text") else null,
                pkg = o.optString("package").ifBlank { o.optString("app").ifBlank { null } },
                ms = if (o.has("ms")) o.getLong("ms") else if (o.has("wait")) o.getLong("wait") else null,
                confirm = o.optBoolean("confirm", false) || o.optBoolean("confirm_first", false),
            )
        }
    }
}

/**
 * Extracts the fenced ```actions block from a raw model reply.
 * Returns parsed actions and the spoken reply with the fence stripped out.
 */
object ActionParser {

    private val FENCE = Regex("```actions")
    private val BARE_TYPE = Regex("\\{\\s*\"type\"")

    fun parse(raw: String): ParsedReply {
        val actions = mutableListOf<AgentAction>()
        val fences = FENCE.findAll(raw).toList()
        if (fences.isNotEmpty()) {
            // Every ```actions block counts — models like to split a chain across fences.
            for (m in fences) {
                val after = raw.substring(m.range.last + 1)
                val closeIdx = after.indexOf("```")
                val jsonRegion = if (closeIdx >= 0) after.substring(0, closeIdx) else after
                val start = jsonRegion.indexOf('[')
                val end = jsonRegion.lastIndexOf(']')
                if (start >= 0 && end > start) {
                    actions += parseArray(jsonRegion.substring(start, end + 1))
                }
            }
        } else {
            // No fence at all: models sometimes emit the actions array inline.
            val bare = BARE_TYPE.find(raw) ?: return ParsedReply(cleanReply(raw), emptyList())
            val open = raw.lastIndexOf('[', bare.range.first)
            if (open >= 0) actions += parseArray(raw.substring(open))
        }
        return ParsedReply(cleanReply(raw), actions)
    }

    /** Markdown → speakable plain text (TTS reads `#`, `*` and URLs literally). */
    fun stripForSpeech(text: String): String {
        var t = text
        t = Regex("(?s)```.*?```").replace(t, " ")
        t = Regex("\\[([^\\]]+)\\]\\([^)]*\\)").replace(t, "$1")
        t = Regex("https?://\\S+").replace(t, " ")
        t = Regex("(?m)^\\s*#{1,6}\\s*").replace(t, "")
        t = Regex("(?m)^\\s*[-*+]\\s+").replace(t, "")
        t = t.replace("**", " ").replace("__", " ").replace('`', ' ')
        t = Regex("[*_]").replace(t, " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** Reply text without any actions payload (what gets shown and spoken). */
    fun cleanReply(raw: String): String {
        val fenceIdx = FENCE.find(raw)?.range?.first
        if (fenceIdx != null) return raw.substring(0, fenceIdx).trim()
        val bare = BARE_TYPE.find(raw)
        if (bare != null) {
            val open = raw.lastIndexOf('[', bare.range.first)
            if (open >= 0) return raw.substring(0, open).trim()
        }
        return raw.trim()
    }

    private fun parseArray(json: String): List<AgentAction> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val el = arr.opt(i)
            if (el is JSONObject) AgentAction.fromJson(el) else null
        }
    } catch (t: Throwable) {
        emptyList()
    }
}

data class ParsedReply(val reply: String, val actions: List<AgentAction>)
