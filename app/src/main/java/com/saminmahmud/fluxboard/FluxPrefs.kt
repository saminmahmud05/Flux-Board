package com.saminmahmud.fluxboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import org.json.JSONArray

data class FluxTheme(
    val id: String,
    val name: String,
    val shellBg: String,
    val shellBorder: String,
    val keyBg: String,
    val keyText: String,
    val keySub: String,
    val keyBorder: String,
    val keyShadow: String,
    val specialBg: String,
    val specialText: String,
    val spaceBg: String,
    val spaceText: String,
    val accent: String,
    val accentText: String,
    val radiusDp: Float,
    val swatches: List<String>,
    val perKey: Map<String, Pair<String, String>> = emptyMap(),
    val specialShadow: String = "",
    val spaceShadow: String = "",
    val accentShadow: String = ""
)

object FluxPrefs {
    private const val PREF_NAME = "flux_board_prefs"

    const val KEY_THEME = "theme_id"
    const val KEY_APP_MODE = "app_theme_mode" // system, light, dark
    const val KEY_LANG = "active_lang"
    const val KEY_ENABLED_LANGS = "enabled_langs_csv"
    const val KEY_ADDED_LANGS = "added_langs_csv"
    const val KEY_AVRO_MODE = "avro_mode" // "smart" | "exact"
    const val KEY_SIZE = "key_size_pct"
    const val KEY_RADIUS = "key_radius_dp"
    const val KEY_BORDERS = "key_borders"
    const val KEY_SHADOW = "key_shadow"
    const val KEY_FONT = "font_style" // sans, serif, mono, rounded
    const val KEY_POPUP = "key_popup"
    const val KEY_POPUP_STYLE = "key_popup_style" // rounded, square, fluid, burst
    const val KEY_NUM_ROW = "number_row"
    const val KEY_GLOBE = "globe_key"
    const val KEY_DOUBLE_SPACE = "double_space_period"
    const val KEY_AUTO_SPACE = "auto_space_punct"
    const val KEY_QUICK_DELETE = "quick_delete"
    const val KEY_GESTURE_TYPING = "gesture_typing"
    const val KEY_SLIDE_LEFT_DEL = "slide_left_delete"
    const val KEY_VIBRATE = "vibrate_enabled"
    const val KEY_VIB_MS = "vibrate_ms"
    const val KEY_SOUND = "sound_enabled"
    const val KEY_SOUND_VOL = "sound_vol_pct"
    const val KEY_PINNED_TOOLS = "pinned_tools_csv"
    const val KEY_MENU_TOOLS = "menu_tools_csv"
    const val KEY_CLIPS = "clip_history_json"
    const val KEY_DICT = "personal_dict_json"
    const val KEY_WORD_FREQ = "word_freq_json"
    const val KEY_RECENT_EMOJIS = "recent_emojis_csv"
    const val KEY_SHORTCUTS = "personal_shortcuts_json"
    const val KEY_VERSION = "cached_gh_version"
    const val KEY_AUTO_CORRECT = "auto_correct"
    const val KEY_AUTO_CAP = "auto_capitalization"
    const val KEY_SPELL_CHECK = "spell_check"
    const val KEY_GRAMMAR_CHECK = "grammar_check"
    const val KEY_FILTER_OFFENSIVE = "filter_offensive"
    const val KEY_SUGG_STRIP = "suggestion_strip"
    const val KEY_WORD_SUGG = "word_suggestions"
    const val KEY_NEXT_WORD_SUGG = "next_word_suggestions"
    const val KEY_SUGG_CONTACTS = "suggest_contacts"
    const val KEY_EMOJI_PRED = "emoji_predictions"
    const val KEY_VOICE = "voice_typing"
    const val KEY_ONE_HANDED = "one_handed_mode" // none, left, right
    const val KEY_NUM_ROW_PW = "number_row_pw"
    const val KEY_AUTO_APOSTROPHE = "auto_switch_apostrophe"
    const val KEY_TOUCH_HOLD_SYM = "touch_hold_symbols"
    const val KEY_FLICK_SYM = "flick_symbols"
    const val KEY_FLICK_SENS = "flick_sensitivity"
    const val KEY_SLIDE_RIGHT_SPACE = "slide_right_space"
    const val KEY_EMOJI_FAST_ROW = "emoji_fast_row"
    const val KEY_EMOJI_IN_SYM = "emoji_in_symbols"
    const val KEY_EMOJI_ON_ENTER = "emoji_on_enter"
    const val KEY_EMOJI_FONT = "emoji_font"
    const val KEY_CLIP_SUGG = "clipboard_suggestions"
    const val KEY_GIF_SUGG = "gif_suggestions"
    const val KEY_ARROW_KEYS = "arrow_keys"
    const val KEY_LP_SYMBOLS = "long_press_symbols"
    const val KEY_ACCENTS = "accented_chars"
    const val KEY_LARGE_TEXT = "large_key_text"
    const val KEY_LP_DUR = "long_press_duration_ms"
    const val KEY_SOUND_STYLE = "sound_style"

    val ALL_TOOL_IDS = listOf("sticker", "gif", "emoji", "onehanded", "textedit", "share", "resize", "floating", "undo", "lang", "autofill", "clipboard", "numpad", "theme", "translate", "settings")

    private val VARIED_SLOTS: Map<String, Int> = mapOf(
        "q" to 0, "w" to 1, "e" to 0, "r" to 2, "t" to 1, "y" to 0, "u" to 1, "i" to 0, "o" to 2, "p" to 0,
        "a" to 1, "s" to 2, "d" to 1, "f" to 0, "g" to 1, "h" to 0, "j" to 1, "k" to 2, "l" to 1,
        "z" to 0, "x" to 1, "c" to 2, "v" to 1, "b" to 1, "n" to 3, "m" to 1,
        "1" to 0, "2" to 1, "3" to 0, "4" to 2, "5" to 1, "6" to 0, "7" to 1, "8" to 0, "9" to 2, "0" to 0,
        "@" to 1, "#" to 2, "$" to 1, "%" to 0, "^" to 1, "&" to 0, "*" to 1, "(" to 2, ")" to 1,
        "-" to 0, "+" to 1, "=" to 2, ":" to 1, ";" to 0, "'" to 1, "\"" to 2
    )

    private fun buildMix(colors: List<Pair<String, String>>): Map<String, Pair<String, String>> {
        val map = mutableMapOf<String, Pair<String, String>>()
        for ((k, idx) in VARIED_SLOTS) map[k] = colors[idx % colors.size]
        return map
    }

    private val berryPalette = mapOf(
        "1" to ("#f092a5" to "#2d1218"), "2" to ("#f6b3c0" to "#2d1218"), "3" to ("#f09c7b" to "#2d1218"),
        "4" to ("#a9a5a0" to "#1f1d1b"), "5" to ("#e98aa3" to "#2d1218"), "6" to ("#e35675" to "#ffffff"),
        "7" to ("#d3e0cf" to "#232d21"), "8" to ("#ee9e7e" to "#2d1218"), "9" to ("#e8647d" to "#ffffff"),
        "0" to ("#f4b9c5" to "#2d1218"),
        "q" to ("#b82e46" to "#ffffff"), "w" to ("#ecc6d7" to "#2d1218"), "e" to ("#de2826" to "#ffffff"),
        "r" to ("#ef9b7c" to "#2d1218"), "t" to ("#e57f99" to "#2d1218"), "y" to ("#db4e6d" to "#ffffff"),
        "u" to ("#e86279" to "#ffffff"), "i" to ("#df2b2a" to "#ffffff"), "o" to ("#f29eab" to "#2d1218"),
        "p" to ("#e8987c" to "#2d1218"),
        "a" to ("#ed6f89" to "#ffffff"), "s" to ("#d94456" to "#ffffff"), "d" to ("#f08d6c" to "#2d1218"),
        "f" to ("#f198a5" to "#2d1218"), "g" to ("#be2942" to "#ffffff"), "h" to ("#eab8cb" to "#2d1218"),
        "j" to ("#d4e0cf" to "#232d21"), "k" to ("#ec9c7e" to "#2d1218"), "l" to ("#ecc3d0" to "#2d1218"),
        "z" to ("#d7e2d3" to "#232d21"), "x" to ("#ee8699" to "#2d1218"), "c" to ("#c82d44" to "#ffffff"),
        "v" to ("#aba6a0" to "#1f1d1b"), "b" to ("#ef93a6" to "#2d1218"), "n" to ("#f3b9c8" to "#2d1218"),
        "m" to ("#e67f95" to "#2d1218"), "." to ("#e74f6c" to "#ffffff"), "," to ("#d72625" to "#ffffff")
    )

    val THEMES: List<FluxTheme> = listOf(
        FluxTheme("bumblebee", "Bumblebee Dark", "#161616", "#2c2c2c", "#222222", "#f5f5f4", "#a3a3a3", "#333333", "#0a0a0a", "#f3f2ed", "#1f1f1f", "#e6b82e", "#1b1b1b", "#e6b82e", "#1b1b1b", 7f, listOf("#242424", "#3d3d3d", "#e6b82e", "#f3f2ed"), buildMix(listOf("#242424" to "#f5f5f4", "#3d3d3d" to "#f5f5f4", "#e6b82e" to "#1b1b1b", "#f3f2ed" to "#1f1f1f")), specialShadow = "#c7c4bc", spaceShadow = "#b58c16", accentShadow = "#b58c16"),
        FluxTheme("cyber-yellow", "Cyber Yellow", "#f2be0f", "#d9a707", "#f6f4ec", "#1b1d20", "#5b5e63", "#e2dfd3", "#c9c4b4", "#ffd633", "#1b1d20", "#f6f4ec", "#1b1d20", "#212529", "#ffffff", 8f, listOf("#f6f4ec", "#ffd633", "#26292e", "#f5b921"), buildMix(listOf("#f6f4ec" to "#1b1d20", "#ffd633" to "#1b1d20", "#26292e" to "#ffffff", "#f5b921" to "#1b1d20"))),
        FluxTheme("arctic-slate", "Arctic Slate", "#dfe7ee", "#c5d1dc", "#f0eee7", "#2e485d", "#587389", "#dcd9cf", "#c3bfb3", "#4b6b84", "#f3f6f9", "#9db8d6", "#1f3547", "#9db8d6", "#1f3547", 8f, listOf("#f0eee7", "#cddbe8", "#4b6b84", "#9db8d6"), buildMix(listOf("#f0eee7" to "#2e485d", "#cddbe8" to "#243d52", "#4b6b84" to "#ffffff", "#9db8d6" to "#1c3345"))),
        FluxTheme("warm-navy", "Warm Navy", "#d8cfc5", "#c2b7aa", "#efe8de", "#252d35", "#5b646e", "#dcd3c7", "#bfb5a6", "#2c3844", "#f2f4f6", "#dfe3e6", "#252d35", "#2c3844", "#f2f4f6", 8f, listOf("#efe8de", "#c9beb2", "#2c3844", "#dfe3e6"), buildMix(listOf("#efe8de" to "#252d35", "#c9beb2" to "#252d35", "#2c3844" to "#ffffff", "#dfe3e6" to "#252d35"))),
        FluxTheme("mint-obsidian", "Mint Obsidian", "#15181c", "#262d36", "#f7f8fa", "#1a2430", "#556475", "#e1e5eb", "#c6cdd6", "#1e2d3b", "#eef2f6", "#f7f8fa", "#1a2430", "#4aa89e", "#ffffff", 8f, listOf("#f7f8fa", "#dce5eb", "#4aa89e", "#1e2d3b"), buildMix(listOf("#f7f8fa" to "#1a2430", "#dce5eb" to "#1a2430", "#4aa89e" to "#ffffff", "#1e2d3b" to "#ffffff"))),
        FluxTheme("sakura-pink", "Sakura Pink", "#f7e3e8", "#ecc4ce", "#ffffff", "#6b4852", "#a37c88", "#e5eff8", "#f0c8d2", "#f1a7b3", "#ffffff", "#ffffff", "#6b4852", "#e5899a", "#ffffff", 8f, listOf("#ffffff", "#fad1d8", "#f1a7b3", "#dcecf7"), buildMix(listOf("#ffffff" to "#6b4852", "#fad1d8" to "#5b2d3b", "#f1a7b3" to "#ffffff", "#dcecf7" to "#334e63"))),
        FluxTheme("matcha-sky", "Matcha Sky", "#2b3033", "#1f2326", "#f7f7f5", "#2c3437", "#636e73", "#e1e3de", "#c7cac4", "#9ed9bc", "#1f3d2f", "#f7f7f5", "#2c3437", "#a8c9de", "#1c3647", 8f, listOf("#f7f7f5", "#e2ebe7", "#9ed9bc", "#a8c9de"), buildMix(listOf("#f7f7f5" to "#2c3437", "#e2ebe7" to "#243c32", "#9ed9bc" to "#1f3d2f", "#a8c9de" to "#1c3647"))),
        FluxTheme("retro-sage", "Retro Sage", "#eef0dc", "#d6dac2", "#f7f8e8", "#3f4438", "#717665", "#dcdfc7", "#c3c7ac", "#9ba08b", "#ffffff", "#f7f8e8", "#3f4438", "#4c5045", "#f7f8e8", 28f, listOf("#f7f8e8", "#e3e6cf", "#9ba08b", "#5c6152"), buildMix(listOf("#f7f8e8" to "#3f4438", "#e3e6cf" to "#3f4438", "#9ba08b" to "#ffffff", "#5c6152" to "#f7f8e8"))),
        FluxTheme("milk-tea", "Milk Tea Peach", "#edd9c8", "#dcc2ad", "#f6f0e6", "#4d3b32", "#8a7062", "#e3d6c7", "#cdbca9", "#e19c87", "#3f261d", "#f6f0e6", "#4d3b32", "#d98870", "#ffffff", 28f, listOf("#f6f0e6", "#edc2ae", "#e19c87", "#b58d79"), buildMix(listOf("#f6f0e6" to "#4d3b32", "#edc2ae" to "#452b20", "#e19c87" to "#3a2117", "#b58d79" to "#ffffff"))),
        FluxTheme("vintage-espresso", "Vintage Espresso", "#4c3d35", "#362b25", "#f2cfb0", "#3d2d25", "#6e5345", "#dcb899", "#a98569", "#5d4a40", "#f6dec7", "#5d4a40", "#f6dec7", "#ef9e56", "#362313", 28f, listOf("#f2cfb0", "#8b6d5c", "#ef9e56", "#5d4a40"), buildMix(listOf("#f2cfb0" to "#3d2d25", "#8b6d5c" to "#ffffff", "#ef9e56" to "#362313", "#5d4a40" to "#f6dec7"))),
        FluxTheme("berry-retro", "Berry Retro", "#1d1b1d", "#342c30", "#f08ea2", "#2f1118", "#5e2130", "#f7b5c3", "#59222d", "#a11f32", "#fff1f3", "#a11f32", "#fff1f3", "#e02826", "#ffffff", 28f, listOf("#f2a889", "#e88b9f", "#d83d5e", "#e02826"), berryPalette),
        FluxTheme("copper-leather", "Copper Leather", "#1b1c1f", "#d39763", "#36383b", "#f5f5f5", "#d89a64", "#d89a64", "#8f5c32", "#2c2e32", "#f3d4b5", "#2c2e32", "#f3d4b5", "#d39763", "#1b1c1f", 28f, listOf("#36383b", "#26282c", "#d39763", "#694d36"), buildMix(listOf("#36383b" to "#f5f5f5", "#26282c" to "#f3d4b5", "#d39763" to "#1b1c1f", "#694d36" to "#fff3e6")))
    )

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getTheme(ctx: Context): FluxTheme {
        val id = prefs(ctx).getString(KEY_THEME, "bumblebee") ?: "bumblebee"
        return THEMES.firstOrNull { it.id == id } ?: THEMES.first()
    }

    fun getAppMode(ctx: Context): String = prefs(ctx).getString(KEY_APP_MODE, "system") ?: "system"
    fun getActiveLang(ctx: Context): String = prefs(ctx).getString(KEY_LANG, "en") ?: "en"
    fun setActiveLang(ctx: Context, lang: String) { prefs(ctx).edit().putString(KEY_LANG, lang).apply() }
    fun getAvroMode(ctx: Context): String = prefs(ctx).getString(KEY_AVRO_MODE, "exact") ?: "exact"
    fun setAvroMode(ctx: Context, mode: String) { prefs(ctx).edit().putString(KEY_AVRO_MODE, mode).apply() }

    fun getEnabledLangs(ctx: Context): List<String> {
        return getEnabledVariants(ctx)
    }

    fun getKeySizePct(ctx: Context): Int = prefs(ctx).getInt(KEY_SIZE, 100).coerceIn(80, 130)
    fun getKeyRadiusDp(ctx: Context): Float = prefs(ctx).getInt(KEY_RADIUS, -1).let {
        if (it < 0) getTheme(ctx).radiusDp else it.toFloat().coerceIn(0f, 28f)
    }

    fun hasKeyBorders(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_BORDERS, true)
    fun hasKeyShadow(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHADOW, true)
    fun isPopupOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_POPUP, true)
    fun getPopupStyle(ctx: Context): String = prefs(ctx).getString(KEY_POPUP_STYLE, "rounded") ?: "rounded"
    const val KEY_FONT_EN = "font_style_en"
    const val KEY_FONT_BN = "font_style_bn"

    fun getFontStyle(ctx: Context): String = getFontStyleEn(ctx)
    fun getFontStyleEn(ctx: Context): String = prefs(ctx).getString(KEY_FONT_EN, "system") ?: "system"
    fun getFontStyleBn(ctx: Context): String = prefs(ctx).getString(KEY_FONT_BN, "system") ?: "system"

    fun resolveTypefaceEn(id: String): Typeface = when (id) {
        "serif" -> Typeface.SERIF
        "vanilla" -> Typeface.DEFAULT
        "typewriter" -> Typeface.MONOSPACE
        else -> Typeface.DEFAULT
    }

    fun resolveTypefaceBn(id: String): Typeface = when (id) {
        "classic_bn" -> Typeface.SERIF
        "koi" -> Typeface.DEFAULT
        "mono_bn" -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        else -> Typeface.DEFAULT
    }

    fun getTypefaceForLang(ctx: Context, isBangla: Boolean): Typeface {
        return if (isBangla) resolveTypefaceBn(getFontStyleBn(ctx))
        else resolveTypefaceEn(getFontStyleEn(ctx))
    }

    fun getTypeface(ctx: Context): Typeface = getTypefaceForLang(ctx, false)

    fun showNumberRow(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NUM_ROW, false)
    fun showGlobeKey(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GLOBE, true)
    fun isDoubleSpacePeriod(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DOUBLE_SPACE, true)
    fun isAutoSpacePunct(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_SPACE, true)
    fun isQuickDelete(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_QUICK_DELETE, true)
    fun isGestureTyping(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GESTURE_TYPING, true)
    fun isSlideLeftDelete(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SLIDE_LEFT_DEL, true)
    fun isAutoCorrect(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_CORRECT, true)
    fun isAutoCap(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_CAP, true)
    fun isSpellCheck(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SPELL_CHECK, true)
    fun isGrammarCheck(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GRAMMAR_CHECK, true)
    fun isFilterOffensive(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FILTER_OFFENSIVE, true)
    fun isSuggStripOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SUGG_STRIP, true)
    fun isWordSuggOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WORD_SUGG, true)
    fun isNextWordSuggOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NEXT_WORD_SUGG, true)
    fun isSuggContactsOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SUGG_CONTACTS, false)
    fun isEmojiPred(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EMOJI_PRED, true)
    fun isVoiceOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_VOICE, true)
    fun isVibrateOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_VIBRATE, true)
    fun getVibrateMs(ctx: Context): Int = prefs(ctx).getInt(KEY_VIB_MS, 10).coerceIn(5, 60)
    fun isSoundOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SOUND, false)
    fun getSoundVolPct(ctx: Context): Int = prefs(ctx).getInt(KEY_SOUND_VOL, 60).coerceIn(0, 100)
    fun getOneHanded(ctx: Context): String = prefs(ctx).getString(KEY_ONE_HANDED, "none") ?: "none"

    fun getPinnedTools(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_PINNED_TOOLS, "clipboard,numpad,translate,settings") ?: "clipboard,numpad,translate,settings"
        val out = raw.split(",").map { it.trim() }.filter { it in ALL_TOOL_IDS }.distinct().toMutableList()
        if (out.isEmpty()) out.add("clipboard")
        return out
    }

    fun setPinnedTools(ctx: Context, list: List<String>) {
        prefs(ctx).edit().putString(KEY_PINNED_TOOLS, list.distinct().joinToString(",")).apply()
    }

    fun getClipHistory(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_CLIPS, "[]") ?: "[]"
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(arr.getString(i))
        } catch (_: Throwable) {}
        return out
    }

    fun pushClip(ctx: Context, text: String) {
        if (text.isBlank()) return
        val list = getClipHistory(ctx)
        list.remove(text)
        list.add(0, text)
        val trimmed = list.take(12)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_CLIPS, arr.toString()).apply()
    }

    fun removeClip(ctx: Context, text: String) {
        val list = getClipHistory(ctx)
        list.remove(text)
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_CLIPS, arr.toString()).apply()
    }

    fun clearClips(ctx: Context) {
        prefs(ctx).edit().putString(KEY_CLIPS, "[]").apply()
    }

    fun getWordFreq(ctx: Context): Map<String, Int> {
        val raw = prefs(ctx).getString(KEY_WORD_FREQ, "{}") ?: "{}"
        val out = mutableMapOf<String, Int>()
        try {
            val obj = org.json.JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optInt(k, 0)
            }
        } catch (_: Throwable) {}
        return out
    }

    fun recordWordUsage(ctx: Context, word: String) {
        val w = word.trim().lowercase()
        if (w.length < 2 || w.length > 24 || w.any { !it.isLetter() && it != '\'' }) return
        try {
            val cur = getWordFreq(ctx).toMutableMap()
            cur[w] = (cur[w] ?: 0) + 1
            val trimmed = cur.entries.sortedByDescending { it.value }.take(200)
            val obj = org.json.JSONObject()
            for ((k, v) in trimmed) obj.put(k, v)
            prefs(ctx).edit().putString(KEY_WORD_FREQ, obj.toString()).apply()
        } catch (_: Throwable) {}
    }

    fun getShortcuts(ctx: Context): MutableList<Pair<String, String>> {
        val defaultJson = "[{\"k\":\"omw\",\"v\":\"On my way!\"},{\"k\":\"brb\",\"v\":\"Be right back\"},{\"k\":\"ass\",\"v\":\"আসসালামু আলাইকুম\"}]"
        val raw = prefs(ctx).getString(KEY_SHORTCUTS, defaultJson) ?: "[]"
        val out = mutableListOf<Pair<String, String>>()
        try {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val k = obj.optString("k", "").trim()
                val v = obj.optString("v", "").trim()
                if (k.isNotEmpty() && v.isNotEmpty()) out.add(k to v)
            }
        } catch (_: Throwable) {}
        return out
    }

    fun saveShortcuts(ctx: Context, list: List<Pair<String, String>>) {
        val arr = org.json.JSONArray()
        for ((k, v) in list) {
            val obj = org.json.JSONObject()
            obj.put("k", k)
            obj.put("v", v)
            arr.put(obj)
        }
        prefs(ctx).edit().putString(KEY_SHORTCUTS, arr.toString()).apply()
    }

    fun getRecentEmojis(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_RECENT_EMOJIS, "😀,😂,❤️,👍,😊,🔥") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
    }

    fun pushRecentEmoji(ctx: Context, em: String) {
        val list = getRecentEmojis(ctx)
        list.remove(em)
        list.add(0, em)
        prefs(ctx).edit().putString(KEY_RECENT_EMOJIS, list.take(16).joinToString(",")).apply()
    }

    fun getPersonalDict(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_DICT, "[\"বাংলাদেশ\",\"রাজশাহী\",\"Hello\",\"Dhaka\"]") ?: "[]"
        val out = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(arr.getString(i))
        } catch (_: Throwable) {}
        return out
    }

    fun savePersonalDict(ctx: Context, words: List<String>) {
        val arr = JSONArray()
        words.forEach { arr.put(it) }
        prefs(ctx).edit().putString(KEY_DICT, arr.toString()).apply()
    }

    fun showNumRowPw(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NUM_ROW_PW, true)
    fun isAutoApostrophe(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_APOSTROPHE, true)
    fun isTouchHoldSym(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TOUCH_HOLD_SYM, true)
    fun isFlickSym(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FLICK_SYM, false)
    fun getFlickSens(ctx: Context): String = prefs(ctx).getString(KEY_FLICK_SENS, "normal") ?: "normal"
    fun isSlideRightSpace(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SLIDE_RIGHT_SPACE, true)
    fun isEmojiFastRow(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EMOJI_FAST_ROW, true)
    fun isEmojiInSym(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EMOJI_IN_SYM, false)
    fun isEmojiOnEnter(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_EMOJI_ON_ENTER, true)
    fun getEmojiFont(ctx: Context): String = prefs(ctx).getString(KEY_EMOJI_FONT, "system") ?: "system"
    fun isClipSugg(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CLIP_SUGG, true)
    fun isGifSugg(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_GIF_SUGG, true)
    fun showArrowKeys(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ARROW_KEYS, false)
    fun showLpSymbols(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LP_SYMBOLS, true)
    fun isAccentsOn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ACCENTS, true)
    fun isLargeKeyText(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LARGE_TEXT, false)
    fun getLpDurationMs(ctx: Context): Int = prefs(ctx).getInt(KEY_LP_DUR, 300).coerceIn(150, 700)
    fun getSoundStyle(ctx: Context): String = prefs(ctx).getString(KEY_SOUND_STYLE, "click") ?: "click"

    fun getAddedLangs(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_ADDED_LANGS, "bangla,english") ?: "bangla,english"
        val out = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
        if (out.isEmpty()) out.add("english")
        return out
    }

    fun setAddedLangs(ctx: Context, list: List<String>) {
        prefs(ctx).edit().putString(KEY_ADDED_LANGS, list.distinct().joinToString(",")).apply()
    }

    fun getEnabledVariants(ctx: Context): MutableList<String> {
        val raw = prefs(ctx).getString(KEY_ENABLED_LANGS, "avro,probhat,en") ?: "avro,probhat,en"
        val norm = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct().toMutableList()
        if (norm.isEmpty()) norm.add("en")
        return norm
    }

    fun setEnabledVariants(ctx: Context, list: List<String>) {
        prefs(ctx).edit().putString(KEY_ENABLED_LANGS, list.distinct().joinToString(",")).apply()
    }

    fun dashedBg(ctx: Context, bgHex: String, radiusDp: Float, strokeHex: String): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radiusDp * d
            setStroke((1.5f * d).toInt().coerceAtLeast(1), Color.parseColor(strokeHex), 6f * d, 4f * d)
        }
    }

    fun withAlpha(hex: String, alpha: Int): Int {
        val c = Color.parseColor(hex)
        return Color.argb(alpha.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    }

    fun softRoundedBg(ctx: Context, colorInt: Int, radiusDp: Float, strokeHex: String? = null, dashed: Boolean = false): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(colorInt)
            cornerRadius = radiusDp * d
            if (strokeHex != null) {
                if (dashed) setStroke((1.5f * d).toInt().coerceAtLeast(1), Color.parseColor(strokeHex), 6f * d, 4f * d)
                else setStroke((1f * d).toInt().coerceAtLeast(1), Color.parseColor(strokeHex))
            }
        }
    }

    fun roundedBg(
        ctx: Context,
        bgHex: String,
        radiusDp: Float,
        strokeHex: String? = null,
        strokeWidthDp: Float = 1f
    ): GradientDrawable {
        val d = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radiusDp * d
            if (strokeHex != null && strokeWidthDp > 0f) {
                setStroke((strokeWidthDp * d).toInt().coerceAtLeast(1), Color.parseColor(strokeHex))
            }
        }
    }

    fun isDarkBg(hex: String): Boolean {
        val c = Color.parseColor(hex)
        val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        return lum < 140
    }

    /** Crisp top-strip icon color that stays clearly legible on both dark and light theme shells. */
    /**
     * Borderless key text color: uses the key's vibrant color when it contrasts with shellBg,
     * and falls back to crisp shell-contrasting color (#E6E6E4 / #22252A) when they would blend
     * (fixes Mint Obsidian #5, Matcha Sky #7, Vintage Espresso #10, Berry Retro, Copper Leather).
     */
    fun borderlessTextColor(theme: FluxTheme, keyBgHex: String): Int {
        val sc = Color.parseColor(theme.shellBg)
        val kc = Color.parseColor(keyBgHex)
        val sLum = 0.299 * Color.red(sc) + 0.587 * Color.green(sc) + 0.114 * Color.blue(sc)
        val kLum = 0.299 * Color.red(kc) + 0.587 * Color.green(kc) + 0.114 * Color.blue(kc)
        return if (kotlin.math.abs(sLum - kLum) < 62.0) stripIconColor(theme) else kc
    }

    fun stripIconColor(theme: FluxTheme): Int {
        return Color.parseColor(if (isDarkBg(theme.shellBg)) "#E6E6E4" else "#22252A")
    }

    /**
     * Mechanical / MOFII-style 3D keycap drawable matching the reference screenshots:
     * subtle bottom lip shadow + crisp face fill + clean border ring.
     * Does not alter key view height or dimensions.
     */
    fun darkenHex(hex: String, factor: Float = 0.80f): String {
        val c = Color.parseColor(hex)
        val r = (Color.red(c) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(c) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) * factor).toInt().coerceIn(0, 255)
        return String.format("#%02x%02x%02x", r, g, b)
    }

    /** Returns the exact HTML-matched bottom lip shadow color for any key background. */
    fun shadowForBg(theme: FluxTheme, bgHex: String): String {
        if (theme.id == "copper-leather" && !bgHex.equals(theme.accent, true)) {
            return theme.keyShadow // Distinct deep copper-brown (#8f5c32) lip under #d89a64 border ring
        }
        return when {
            bgHex.equals(theme.accent, true) -> theme.accentShadow.ifEmpty { darkenHex(theme.accent, 0.78f) }
            bgHex.equals(theme.spaceBg, true) -> theme.spaceShadow.ifEmpty { darkenHex(theme.spaceBg, 0.80f) }
            bgHex.equals(theme.specialBg, true) -> theme.specialShadow.ifEmpty { darkenHex(theme.specialBg, 0.82f) }
            bgHex.equals(theme.keyBg, true) -> theme.keyShadow
            else -> darkenHex(bgHex, 0.78f)
        }
    }

    fun keycapBg(
        ctx: Context,
        bgHex: String,
        radiusDp: Float,
        borderHex: String?,
        shadowHex: String,
        useShadow: Boolean,
        strokeWidthDp: Float = 1f
    ): android.graphics.drawable.Drawable {
        val d = ctx.resources.displayMetrics.density
        val radPx = radiusDp * d
        val face = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = radPx
            if (strokeWidthDp > 0f) {
                setStroke((strokeWidthDp * d).toInt().coerceAtLeast(1), Color.parseColor(borderHex ?: bgHex))
            }
        }
        if (!useShadow) return face
        val lip = GradientDrawable().apply {
            setColor(Color.parseColor(shadowHex))
            cornerRadius = radPx
        }
        val ld = android.graphics.drawable.LayerDrawable(arrayOf(lip, face))
        val lipPx = if (radiusDp >= 20f) (2.6f * d).toInt().coerceAtLeast(3) else (2.2f * d).toInt().coerceAtLeast(2)
        val sidePx = (1.5f * d).toInt().coerceAtLeast(1)
        // Visual gap is baked into the drawable inset so 100% of the row stays tappable!
        ld.setLayerInset(0, sidePx, 0, sidePx, 0)
        ld.setLayerInset(1, sidePx, 0, sidePx, lipPx)
        return ld
    }

    fun langLabel(code: String): String = when (code) {
        "avro" -> "অভ্র"
        "probhat" -> "প্রভাত"
        "jatiyo" -> "জাতীয়"
        "en_uk" -> "English (UK)"
        else -> "English"
    }

    fun langFullLabel(code: String): String = when (code) {
        "avro" -> "বাংলা (অভ্র · Avro Phonetic)"
        "probhat" -> "বাংলা (প্রভাত · Probhat)"
        "jatiyo" -> "বাংলা (জাতীয় · Jatiyo)"
        "en_uk" -> "English (UK) · QWERTY"
        else -> "English (US) · QWERTY"
    }

    const val KEY_FLOATING = "floating_mode"
    const val KEY_FLOAT_X = "floating_offset_x"
    const val KEY_FLOAT_Y = "floating_offset_y"
    const val KEY_FLOAT_SCALE = "floating_scale"
    fun isFloating(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FLOATING, false)
    fun getFloatScale(ctx: Context): Float = prefs(ctx).getFloat(KEY_FLOAT_SCALE, 0.86f).coerceIn(0.72f, 1.0f)
    fun setFloatScale(ctx: Context, v: Float) = prefs(ctx).edit().putFloat(KEY_FLOAT_SCALE, v.coerceIn(0.72f, 1.0f)).apply()
    fun getFloatX(ctx: Context): Float = prefs(ctx).getFloat(KEY_FLOAT_X, 0f)
    fun getFloatY(ctx: Context): Float = prefs(ctx).getFloat(KEY_FLOAT_Y, 0f)
    fun setFloatOffset(ctx: Context, x: Float, y: Float) = prefs(ctx).edit().putFloat(KEY_FLOAT_X, x).putFloat(KEY_FLOAT_Y, y).apply()

    fun toolLabel(id: String): String = when (id) {
        "gif" -> "GIF"
        "share" -> "Share Flux"
        "resize" -> "Resize"
        "floating" -> "Floating"
        "autofill" -> "Autofill"
        "clipboard" -> "Clipboard"
        "numpad" -> "Numpad"
        "theme" -> "Theme"
        "translate" -> "Translate"
        "settings" -> "Settings"
        "emoji" -> "Emoji"
        "sticker" -> "Sticker"
        "onehanded" -> "One-handed"
        "textedit" -> "Text editing"
        "undo" -> "Undo"
        "lang" -> "Next language"
        else -> id
    }

    const val KEY_TR_FROM = "tr_from_lang"
    const val KEY_TR_TO = "tr_to_lang"
    fun getTranslateFrom(ctx: Context): String = prefs(ctx).getString(KEY_TR_FROM, "auto") ?: "auto"
    fun setTranslateFrom(ctx: Context, code: String) = prefs(ctx).edit().putString(KEY_TR_FROM, code).apply()
    fun getTranslateTo(ctx: Context): String = prefs(ctx).getString(KEY_TR_TO, "bn") ?: "bn"
    fun setTranslateTo(ctx: Context, code: String) = prefs(ctx).edit().putString(KEY_TR_TO, code).apply()
}
