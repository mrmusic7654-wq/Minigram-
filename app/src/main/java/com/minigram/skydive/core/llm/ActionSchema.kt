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

    fun parse(raw: String): ParsedReply {
        val idx = FENCE.findAll(raw).lastOrNull()?.range?.first ?: return ParsedReply(cleanReply(raw), emptyList())
        val after = raw.substring(idx)
        val body = after.substringAfter("```actions")
        val closeIdx = body.indexOf("```")
        val jsonRegion = if (closeIdx >= 0) body.substring(0, closeIdx) else body
        val start = jsonRegion.indexOf('[')
        val end = jsonRegion.lastIndexOf(']')
        val actions = if (start >= 0 && end > start) parseArray(jsonRegion.substring(start, end + 1)) else emptyList()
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

    /** Reply text without the actions fence or suggestions line (what gets shown and spoken). */
    fun cleanReply(raw: String): String {
        val idx = FENCE.find(raw)?.range?.first ?: return stripSuggestions(raw).trim()
        return stripSuggestions(raw.substring(0, idx)).trim()
    }

    private fun stripSuggestions(raw: String): String =
        SUGGESTIONS_LINE.replace(raw, "")

    private val SUGGESTIONS_LINE = Regex("(?m)^\\s*SUGGESTIONS:\\s*(\\[.*\\])\\s*$")

    /**
     * Optional follow-up chips the model offers after a task:
     * `SUGGESTIONS: ["Open settings", "Turn on Wi-Fi"]` — parsed into tappable
     * suggestions for the floating result box. Never spoken, never sent back as chat.
     */
    fun extractSuggestions(raw: String): List<String> {
        val line = SUGGESTIONS_LINE.find(raw) ?: return emptyList()
        val json = line.groupValues[1].ifBlank { return emptyList() }
        return try {
            val arr = JSONArray(json)
            (0 until arr.length())
                .mapNotNull { i -> arr.optString(i).trim().takeIf { t -> t.isNotBlank() } }
                .take(4)
        } catch (t: Throwable) {
            emptyList()
        }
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
