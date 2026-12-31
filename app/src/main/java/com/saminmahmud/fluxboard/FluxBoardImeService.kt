package com.saminmahmud.fluxboard

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.media.AudioAttributes
import android.os.Build
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.abs

class FluxBoardImeService : InputMethodService() {

    private lateinit var outerContainer: LinearLayout
    private lateinit var rootLayout: LinearLayout
    private lateinit var topStrip: LinearLayout
    private lateinit var panelContainer: LinearLayout
    private lateinit var rowsContainer: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val netExec = Executors.newSingleThreadExecutor()

    private var activeLang = "en"
    private var isChatInputField = false
    private var isPasswordField = false
    private val keySymbolHints = mapOf(
        "q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5",
        "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0",
        "a" to "@", "s" to "#", "d" to "&", "f" to "*", "g" to "-",
        "h" to "!", "j" to "?", "k" to "(", "l" to ")"
    )
    private val accentMap = mapOf(
        "a" to listOf("á","à","â","ä","ã"),
        "e" to listOf("é","è","ê","ë"),
        "i" to listOf("í","ì","î","ï"),
        "o" to listOf("ó","ò","ô","ö","õ"),
        "u" to listOf("ú","ù","û","ü"),
        "n" to listOf("ñ"),
        "c" to listOf("ç"),
        "s" to listOf("š","ß"),
        "y" to listOf("ý","ÿ")
    )
    private var isShifted = false
    private var isCapsLock = false
    private var isSymbols = false
    private var symbolTypedInSymMode = false
    private var symbolPage = 1 // 1 = ?123, 2 = =\<
    private var activePanel = "none" // none, tools, emoji, sticker, theme, translate, clipboard, textedit, langs
    private var editToolsMode = false
    private var toolsPage = 0
    private var emojiCategory = "all" // all | recent | smileys | people | hearts | food | kaomoji
    private var emojiSearch = ""
    private val avroBuffer = StringBuilder()

    // Spacebar cursor control + long-press language dialog
    private var spaceDownX = 0f
    private var spaceCursorMode = false
    private var spaceLangShown = false
    private val spaceCursorRunnable = Runnable { spaceCursorMode = true; feedback() }
    private val spaceLangRunnable = Runnable {
        if (!spaceCursorMode) {
            spaceLangShown = true
            feedback()
            activePanel = "langs"
            renderAll()
        }
    }

    // Cached system services for ultra-smooth 120Hz haptics & silent-mode-aware audio
    private var cachedVibrator: Vibrator? = null
    private var cachedAudioManager: AudioManager? = null

    // Backspace repeat + Gboard-style slide-to-select-and-delete (ALL keyboards)
    private var delDownX = 0f
    private var delLastStepX = 0f
    private var delSelecting = false
    private var delAnchorAbs = -1
    private var delSelStartAbs = -1
    private var delRepeating = false
    private var delHasTextSnapshot = ""
    private var lastDeletedForUndo = ""
    private var delTextStartOffset = 0
    private val delRunnable = object : Runnable {
        override fun run() {
            if (!delRepeating || delSelecting) return
            cursorTickHaptic()
            performBackspace()
            handler.postDelayed(this, 50)
        }
    }

    // Double-space period tracking
    private var lastSpaceTime = 0L
    private var lastShiftTime = 0L

    // Inline translation state
    private var trFromLang = "auto"
    private var trToLang = "bn"
    private var trDetectedLang = ""
    private var trPickingSide = "" // "" | "from" | "to"
    private var trReqSeq = 0L
    private var trErrorMsg = ""
    private var trLoading = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var voiceListening = false
    private var voicePartial = ""
    private var voiceStatus = "Listening..."
    private var trBuffer = StringBuilder()
    private var trPreviewText = ""
    private var trLastCommitted = ""
    private val trRunnable = Runnable { performTranslateRequest() }

    private val translateLangs = listOf(
        "auto" to "Auto Detect",
        "bn" to "বাংলা (Bangla)",
        "en" to "English",
        "hi" to "हिन्दी (Hindi)",
        "ar" to "العربية (Arabic)",
        "ur" to "اردو (Urdu)",
        "es" to "Español (Spanish)",
        "fr" to "Français (French)",
        "de" to "Deutsch (German)",
        "zh-CN" to "中文 (Chinese)",
        "ja" to "日本語 (Japanese)",
        "ko" to "한국어 (Korean)",
        "ru" to "Русский (Russian)",
        "pt" to "Português (Portuguese)",
        "tr" to "Türkçe (Turkish)",
        "it" to "Italiano (Italian)",
        "id" to "Indonesia",
        "ms" to "Melayu (Malay)",
        "th" to "ไทย (Thai)",
        "vi" to "Tiếng Việt (Vietnamese)",
        "ne" to "नेपाली (Nepali)",
        "ta" to "தமிழ் (Tamil)",
        "te" to "తెలుగు (Telugu)",
        "fa" to "فارسی (Persian)",
        "nl" to "Nederlands (Dutch)",
        "pl" to "Polski (Polish)",
        "sv" to "Svenska (Swedish)",
        "el" to "Ελληνικά (Greek)",
        "he" to "עברית (Hebrew)",
        "sw" to "Kiswahili (Swahili)"
    )

    private fun trLangLabel(code: String): String {
        val base = translateLangs.firstOrNull { it.first == code }?.second ?: code.uppercase()
        return base.substringBefore(" (")
    }

    // Live suggestion / auto-correction state
    private var currentWord = StringBuilder()
    private val baseWords = listOf(
        "the","be","to","of","and","a","in","that","have","I","it","for","not","on","with","he","as","you","do","at",
        "this","but","his","by","from","they","we","say","her","she","or","an","will","my","one","all","would","there",
        "their","what","so","up","out","if","about","who","get","which","go","me","when","make","can","like","time",
        "no","just","him","know","take","people","into","year","your","good","some","could","them","see","other","than",
        "then","now","look","only","come","its","over","think","also","back","after","use","two","how","our","work",
        "first","well","way","even","new","want","because","any","these","give","day","most","us","hello","hi","hey",
        "thanks","thank","please","sorry","yes","okay","ok","great","nice","awesome","friend","friends","morning","night",
        "today","tomorrow","yesterday","love","happy","home","school","college","university","office","phone","number",
        "keyboard","bangla","english","flux","board","samin","app","apps","update","download","upload","file","files",
        "folder","screen","screenshot","theme","themes","setting","settings","button","click","tap","press","hold","slide",
        "swipe","type","typing","text","message","messages","chat","call","video","audio","voice","sound","vibration",
        "battery","charge","charging","wifi","data","internet","online","offline","link","github","code","build","error",
        "fix","fixed","problem","issue","working","work","works","done","ready","open","close","start","stop","save",
        "saved","delete","remove","clear","copy","copied","paste","undo","redo","cancel","send","sent","read","write",
        "check","checked","change","changed","add","added","edit","edited","show","shown","hide","hidden","move","drag",
        "size","height","width","color","colors","dark","light","black","white","yellow","blue","green","pink","red",
        "right","left","top","bottom","middle","center","next","last","again","still","already","always","never","maybe",
        "really","very","much","many","more","less","few","lot","lots","both","each","every","everything","anything",
        "something","nothing","everyone","anyone","someone","nobody","here","where","why","while","before","during",
        "until","since","though","although","between","around","through","against","without","within","along","across",
        "should","might","must","need","needs","needed","try","trying","tried","help","helping","helped","ask","asked",
        "tell","told","talk","talking","speak","speaking","listen","listening","hear","heard","watch","watching","play",
        "playing","eat","eating","drink","sleep","wake","run","walk","wait","waiting","leave","stay","come","coming",
        "go","going","went","gone","got","getting","made","making","did","does","doing","done","been","being","was",
        "were","are","is","am","has","had","having","put","set","keep","let","lets","begin","turn","turned","follow",
        "mean","means","seem","seems","feel","feels","feeling","looks","looking","looked","find","found","call","called",
        "bring","brought","buy","bought","pay","paid","sell","sold","send","build","built","learn","learning","study",
        "studying","read","reading","remember","forget","forgot","understand","agree","sorry","excuse","welcome","bye",
        "goodbye","later","soon","early","late","fast","slow","easy","hard","big","small","long","short","old","young",
        "best","better","worst","worse","true","false","real","fake","same","different","similar","special","normal",
        "simple","clean","smooth","heavy","safe","secure","private","public","free","cool","fine","bad","sad","angry",
        "tired","busy","bored","excited","proud","glad","sure","certain","possible","important","different","beautiful",
        "perfect","amazing","wonderful","terrible","horrible","actually","basically","definitely","probably","usually",
        "sometimes","often","quickly","slowly","carefully","easily","exactly","directly","automatically","finally",
        "especially","however","instead","anyway","otherwise","meanwhile","together","alone","enough","almost","nearly",
        "quite","rather","pretty","fairly","super","extra","world","country","city","place","area","street","road",
        "house","room","door","window","table","chair","water","food","coffee","tea","rice","breakfast","lunch","dinner",
        "money","price","cost","time","hour","hours","minute","minutes","second","seconds","week","weeks","month","months",
        "years","monday","tuesday","wednesday","thursday","friday","saturday","sunday","january","february","march",
        "april","may","june","july","august","september","october","november","december","bangladesh","dhaka","rajshahi",
        "brother","sister","mother","father","mom","dad","family","person","people","child","children","student","teacher",
        "developer","designer","user","users","team","group","game","music","song","movie","photo","image","picture",
        "story","post","comment","share","like","follow","search","result","results","page","tab","bar","menu","list",
        "card","box","icon","line","row","space","enter","shift","backspace","symbol","symbols","emoji","sticker","gif",
        "clipboard","translate","language","languages","font","fonts","animation","animations","popup","preview","default",
        "custom","enable","disable","active","check","update","version","release","install","installed","password","account"
    ).distinct()
    private val emojiHints = mapOf(
        "love" to "❤️", "happy" to "😊", "hi" to "👋", "hello" to "👋", "fire" to "🔥",
        "thanks" to "🙏", "thank" to "🙏", "good" to "👍", "ok" to "👌", "okay" to "👌",
        "laugh" to "😂", "lol" to "🤣", "sad" to "😢", "night" to "🌙", "morning" to "☀️",
        "pizza" to "🍕", "coffee" to "☕", "heart" to "❤️", "wow" to "🤩", "cool" to "😎"
    )
    private var lastCommittedWord = ""
    private var lastAutoCorrectedFrom = ""
    private var lastAutoCorrectedTo = ""
    private var cachedWordFreq: Map<String, Int> = emptyMap()
    private val qwertyNeighbors = mapOf(
        'q' to "wa", 'w' to "qeas", 'e' to "wrsd", 'r' to "etdf", 't' to "ryfg",
        'y' to "tugh", 'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol",
        'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc", 'g' to "ftyhbv",
        'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
        'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb", 'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
    )
    private val autoCorrectMap = mapOf(
        "teh" to "the", "adn" to "and", "recieve" to "receive", "beleive" to "believe",
        "freind" to "friend", "wierd" to "weird", "definately" to "definitely", "untill" to "until",
        "becuase" to "because", "helo" to "hello", "thx" to "thanks", "plz" to "please",
        "goood" to "good", "yuo" to "you", "taht" to "that", "wiht" to "with",
        "wont" to "won't", "dont" to "don't", "cant" to "can't", "didnt" to "didn't",
        "isnt" to "isn't", "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't",
        "hasnt" to "hasn't", "havent" to "haven't", "hadnt" to "hadn't",
        "wouldnt" to "wouldn't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
        "doesnt" to "doesn't", "aint" to "ain't",
        "im" to "I'm", "ive" to "I've", "youre" to "you're", "youve" to "you've",
        "youll" to "you'll", "youd" to "you'd", "theyre" to "they're", "theyve" to "they've",
        "theyll" to "they'll", "theyd" to "they'd", "weve" to "we've",
        "hes" to "he's", "shes" to "she's", "thats" to "that's", "whats" to "what's",
        "whos" to "who's", "heres" to "here's", "theres" to "there's", "wheres" to "where's",
        "lets" to "let's"
    )
    // Dual valid words where both forms exist (keep typed word in middle, offer apostrophe form on the side)
    private val sideApostropheMap = mapOf(
        "its" to "it's", "were" to "we're", "well" to "we'll",
        "ill" to "I'll", "id" to "I'd", "shell" to "she'll", "hed" to "he'd", "wed" to "we'd"
    )
    private val offensiveFilter = setOf("damn", "hell", "crap", "idiot", "stupid", "shut up")
    private val nextWordMap = mapOf(
        "how" to listOf("are", "is", "about"),
        "good" to listOf("morning", "night", "idea"),
        "thank" to listOf("you", "god", "so"),
        "i" to listOf("am", "will", "have"),
        "im" to listOf("going", "good", "here"),
        "i'm" to listOf("going", "good", "here"),
        "you" to listOf("are", "can", "have"),
        "we" to listOf("are", "can", "will"),
        "they" to listOf("are", "will", "have"),
        "it" to listOf("is", "was", "will"),
        "this" to listOf("is", "was", "one"),
        "that" to listOf("is", "was", "sounds"),
        "please" to listOf("send", "let", "check"),
        "can" to listOf("you", "we", "i"),
        "will" to listOf("be", "do", "send"),
        "what" to listOf("is", "are", "about"),
        "where" to listOf("are", "is", "did"),
        "when" to listOf("are", "is", "you"),
        "are" to listOf("you", "we", "they"),
        "is" to listOf("the", "it", "not"),
        "the" to listOf("best", "new", "same"),
        "in" to listOf("the", "my", "this"),
        "on" to listOf("the", "my", "time"),
        "to" to listOf("the", "be", "you"),
        "for" to listOf("the", "you", "me"),
        "my" to listOf("phone", "name", "friend"),
        "thanks" to listOf("a lot", "bro", "for"),
        "see" to listOf("you", "what", "if")
    )

    // Popup preview
    private var keyPopup: PopupWindow? = null

    private val enRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL")
    )

    private val probhatRows = listOf(
        listOf("দ", "ূ", "ী", "র", "ট", "এ", "ু", "ি", "ও", "প"),
        listOf("া", "স", "ড", "ত", "গ", "হ", "জ", "ক", "ল"),
        listOf("SHIFT", "য়", "শ", "চ", "আ", "ব", "ন", "ম", "DEL")
    )

    private val jatiyoRows = listOf(
        listOf("ঙ", "য", "ড", "প", "ট", "চ", "জ", "হ", "গ", "ড়"),
        listOf("ৃ", "ু", "ি", "ব", "্", "া", "ক", "ত", "দ"),
        listOf("SHIFT", "ঁ", "ো", "ে", "র", "ন", "স", "ম", "DEL")
    )

    private val symbolRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/"),
        listOf("SYM2", "*", "\"", "'", ":", ";", "!", "?", "DEL")
    )

    private val symbolRows2 = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ"),
        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\"),
        listOf("SYM1", "%", "©", "®", "™", "✓", "[", "]", "DEL")
    )

    private val emojis = listOf(
        "😀","😁","😂","🤣","😃","😄","😅","😆","😉","😊","😋","😎","😍","😘","🥰","😗","😙","😚","🙂","🤗",
        "🤩","🤔","🤨","😐","😑","😶","🙄","😏","😣","😥","😮","🤐","😯","😪","😫","🥱","😴","😌","😛","😜",
        "😝","🤤","😒","😓","😔","😕","🙃","🤑","😲","☹️","🙁","😖","😞","😟","😤","😢","😭","😦","😧","😨",
        "😩","🤯","😬","😰","😱","🥵","🥶","😳","🤪","😵","😡","😠","🤬","😷","🤒","🤕","🤢","🤮","🤧","😇",
        "🥳","🥺","🤠","🤡","🤥","🤫","🤭","🧐","🤓","😈","👿","💀","☠️","👻","👽","🤖","💩","😺","😸","😹",
        "👍","👎","👌","✌️","🤞","🤟","🤘","🤙","👈","👉","👆","👇","☝️","✋","🤚","🖐","🖖","👋","👏","🙌",
        "👐","🤲","🙏","💪","❤️","🧡","💛","💚","💙","💜","🖤","🤍","💔","❣️","💕","💞","💓","💗","💖","💘",
        "🔥","✨","⭐","🌟","🎉","🎊","💯","✅","❌","⚡","☀️","🌙","🌈","☕","🍕","🍔","🍟","🎂","⚽","🎮"
    )

    private val stickerTexts = listOf(
        "HELLO!" to "#F5C43D", "WOW!" to "#FF7043", "LOL" to "#42A5F5",
        "LOVE ♥" to "#EC407A", "OK ✓" to "#66BB6A", "GG!" to "#AB47BC",
        "সাব্বাস!" to "#26A69A", "ধন্যবাদ!" to "#FFA726", "ভালোবাসা" to "#EF5350"
    )

    private fun requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val win = window?.window ?: return
                val modes = win.windowManager.defaultDisplay?.supportedModes ?: return
                val best = modes.maxByOrNull { it.refreshRate } ?: return
                val lp = win.attributes
                lp.preferredDisplayModeId = best.modeId
                win.attributes = lp
            } catch (_: Throwable) {}
        }
    }

    override fun onCreateInputView(): View {
        cachedAudioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        cachedVibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        activeLang = FluxPrefs.getActiveLang(this)
        outerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutTransition = android.animation.LayoutTransition().apply {
                enableTransitionType(android.animation.LayoutTransition.CHANGING)
                setDuration(160L)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        topStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42))
        }
        panelContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rootLayout.addView(topStrip)
        rootLayout.addView(panelContainer)
        val glideHost = GlideHostLayout(
            this,
            onGlideWord = { seq -> commitGlideWord(seq) },
            onShiftSlideChar = { upperChar ->
                val ic = currentInputConnection
                if (ic != null) {
                    feedback()
                    flushAvro()
                    ic.commitText(upperChar, 1)
                    if (activeLang == "en" || activeLang == "en_uk") currentWord.append(upperChar)
                    renderTopStrip(cachedTheme)
                }
            },
            onSlideLeft = {
                dismissKeyPopup()
                feedback()
                if (activeLang == "avro" && avroBuffer.isNotEmpty()) {
                    // Delete active composing Avro word immediately
                    avroBuffer.clear()
                    currentInputConnection?.setComposingText("", 1)
                    renderTopStrip(cachedTheme)
                } else {
                    flushAvro()
                    currentWord.clear()
                    deleteLastWord()
                    renderTopStrip(cachedTheme)
                }
            },
            onSlideRight = {
                dismissKeyPopup()
                feedback()
                handleKey("SPACE")
            },
            isGestureActive = { FluxPrefs.isGestureTyping(this) && activePanel == "none" && !isSymbols && activeLang in listOf("en", "en_uk") },
            isSlideLeftActive = { !FluxPrefs.isGestureTyping(this) && FluxPrefs.isSlideLeftDelete(this) && activePanel == "none" },
            isSlideRightActive = { !FluxPrefs.isGestureTyping(this) && FluxPrefs.isSlideRightSpace(this) && activePanel == "none" },
            trailColorProvider = { Color.parseColor(FluxPrefs.getTheme(this).accent) }
        )
        glideHost.addView(rowsContainer)
        rootLayout.addView(glideHost)
        outerContainer.addView(rootLayout)

        renderAll()
        return outerContainer
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activeLang = FluxPrefs.getActiveLang(this)
        avroBuffer.clear()
        activePanel = "none"
        editToolsMode = false
        requestHighRefreshRate()
        cachedVibOn = FluxPrefs.isVibrateOn(this)
        cachedVibMs = FluxPrefs.getVibrateMs(this).toLong()
        cachedSoundOn = FluxPrefs.isSoundOn(this)
        cachedSoundStyle = FluxPrefs.getSoundStyle(this)
        cachedSoundVol = FluxPrefs.getSoundVolPct(this) / 100f
        refreshCachesAsync()
        syncClipboardFromSystem()
        val varType = (info?.inputType ?: 0) and android.text.InputType.TYPE_MASK_VARIATION
        val imeAct = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val pkg = (info?.packageName ?: "").lowercase()
        val isKnownChatPkg = listOf(
            "whatsapp", "telegram", "orca", "messenger", "instagram", "snapchat",
            "discord", "signal", "viber", "imo", "mms", "messaging", "messages",
            "slack", "teams", "kakao", "line.android"
        ).any { pkg.contains(it) }
        val isSearchOrUrl = (imeAct == EditorInfo.IME_ACTION_SEARCH || imeAct == EditorInfo.IME_ACTION_GO ||
            varType == android.text.InputType.TYPE_TEXT_VARIATION_URI ||
            varType == android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        isChatInputField = !isSearchOrUrl && (
            varType == android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE ||
            imeAct == EditorInfo.IME_ACTION_SEND ||
            isKnownChatPkg
        )
        isPasswordField = (varType == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            varType == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            varType == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            varType == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        if (isPasswordField) {
            currentWord.clear()
            lastCommittedWord = ""
            avroBuffer.clear()
        }
        isShifted = FluxPrefs.isAutoCap(this) && (activeLang == "en" || activeLang == "en_uk") && (currentInputConnection?.let { shouldAutoCapNow(it) } ?: true)
        if (::rootLayout.isInitialized) renderAll()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (activePanel == "none" && activeLang in listOf("en", "en_uk") && !isSymbols && !delSelecting && !spaceCursorMode) {
            val prev = currentWord.toString()
            syncCurrentWordFromEditor()
            if (prev != currentWord.toString()) {
                renderTopStrip(cachedTheme)
            }
            if (!isCapsLock && FluxPrefs.isAutoCap(this)) {
                val ic = currentInputConnection
                val shouldCap = ic != null && shouldAutoCapNow(ic)
                if (shouldCap != isShifted) {
                    isShifted = shouldCap
                    renderKeys(cachedTheme)
                }
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        flushAvro()
        dismissKeyPopup()
        delRepeating = false
        delSelecting = false
        delAnchorAbs = -1
        delSelStartAbs = -1
        delHasTextSnapshot = ""
        lastDeletedForUndo = ""
        handler.removeCallbacks(delRunnable)
        handler.removeCallbacks(spaceCursorRunnable)
        handler.removeCallbacks(spaceLangRunnable)
        if (voiceListening) stopVoiceTyping()
        super.onFinishInputView(finishingInput)
    }

    // Performance caches (zero MediaStore/disk reads on keypress!)
    private var cachedScreenshotUri: android.net.Uri? = null
    private var cachedTheme: FluxTheme = FluxPrefs.THEMES.first()
    private var cachedAvroMode = "exact"
    private var cachedVibOn = true
    private var cachedVibMs = 10L
    private var cachedSoundOn = false
    private var cachedSoundStyle = "click"
    private var cachedSoundVol = 0.7f
    private var cachedPopupOn = true
    private var cachedPopupStyle = "rounded"
    private var cachedTfEn: android.graphics.Typeface = android.graphics.Typeface.DEFAULT
    private var cachedTfBn: android.graphics.Typeface = android.graphics.Typeface.DEFAULT
    private var popupWrap: FrameLayout? = null
    private var popupBurstRing: View? = null
    private var cachedClipSugg = true
    private var cachedRecentClipText = ""
    private var cachedClipShownTime = 0L
    private var cachedScreenshotTimeMs = 0L
    private var cachedScreenshotThumb: android.graphics.Bitmap? = null
    private var cachedSuggStrip = true
    private var cachedWordSugg = true
    private var cachedNextWordSugg = true
    private var cachedAutoSpace = true
    private var cachedAutoCap = true
    private var cachedAutoCorrect = true
    private var cachedGrammar = true
    private var cachedFilterOff = true
    private var cachedEmojiPred = true
    private var cachedAutoApostrophe = true
    private var cachedLpDur = 300L
    private var popupTv: TextView? = null

    private fun refreshCachesAsync() {
        cachedTheme = FluxPrefs.getTheme(this)
        cachedAvroMode = FluxPrefs.getAvroMode(this)
        cachedVibOn = FluxPrefs.isVibrateOn(this)
        cachedVibMs = FluxPrefs.getVibrateMs(this).toLong()
        cachedSoundOn = FluxPrefs.isSoundOn(this)
        cachedSoundStyle = FluxPrefs.getSoundStyle(this)
        cachedSoundVol = FluxPrefs.getSoundVolPct(this) / 100f
        cachedPopupOn = FluxPrefs.isPopupOn(this)
        cachedPopupStyle = FluxPrefs.getPopupStyle(this)
        cachedTfEn = FluxPrefs.getTypefaceForLang(this, false)
        cachedTfBn = FluxPrefs.getTypefaceForLang(this, true)
        cachedClipSugg = FluxPrefs.isClipSugg(this)
        cachedSuggStrip = FluxPrefs.isSuggStripOn(this)
        cachedWordSugg = FluxPrefs.isWordSuggOn(this)
        cachedNextWordSugg = FluxPrefs.isNextWordSuggOn(this)
        cachedAutoSpace = FluxPrefs.isAutoSpacePunct(this)
        cachedAutoCap = FluxPrefs.isAutoCap(this)
        cachedAutoCorrect = FluxPrefs.isAutoCorrect(this)
        cachedGrammar = FluxPrefs.isGrammarCheck(this)
        cachedFilterOff = FluxPrefs.isFilterOffensive(this)
        cachedEmojiPred = FluxPrefs.isEmojiPred(this)
        cachedAutoApostrophe = FluxPrefs.isAutoApostrophe(this)
        cachedLpDur = FluxPrefs.getLpDurationMs(this).toLong()
        cachedWordFreq = FluxPrefs.getWordFreq(this)
        if (cachedClipSugg) {
            netExec.execute {
                val found = getRecentScreenshotUri()
                val newUri = found?.first
                val newTimeMs = found?.second ?: 0L
                val changed = (newUri != cachedScreenshotUri) || (newTimeMs != cachedScreenshotTimeMs)
                if (changed) {
                    val prevUri = cachedScreenshotUri
                    cachedScreenshotUri = newUri
                    cachedScreenshotTimeMs = newTimeMs
                    if (newUri == null) {
                        cachedScreenshotThumb = null
                    } else if (newUri != prevUri || cachedScreenshotThumb == null) {
                        cachedScreenshotThumb = try {
                            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                            contentResolver.openInputStream(newUri)?.use { ins ->
                                android.graphics.BitmapFactory.decodeStream(ins, null, opts)
                            }
                        } catch (_: Throwable) { null }
                    }
                    handler.post {
                        if (::rootLayout.isInitialized) {
                            when (activePanel) {
                                "none" -> renderTopStrip(cachedTheme)
                                "clipboard" -> renderAll()
                            }
                        }
                    }
                }
            }
        } else {
            cachedScreenshotUri = null
            cachedScreenshotTimeMs = 0L
            cachedScreenshotThumb = null
        }
    }

    private val onlineBmpCache = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()

    private fun loadOnlineImage(urlStr: String, target: ImageView) {
        onlineBmpCache[urlStr]?.let { target.setImageBitmap(it); return }
        target.tag = urlStr
        netExec.execute {
            try {
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.connectTimeout = 4500
                conn.readTimeout = 4500
                conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                val bmp = android.graphics.BitmapFactory.decodeStream(conn.inputStream)
                if (bmp != null) {
                    onlineBmpCache[urlStr] = bmp
                    handler.post {
                        if (target.tag == urlStr) target.setImageBitmap(bmp)
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun getRecentScreenshotUri(): Pair<android.net.Uri, Long>? {
        return try {
            val nowMs = System.currentTimeMillis()
            val cutoffSec = (nowMs / 1000L) - 65L
            val proj = if (Build.VERSION.SDK_INT >= 29) {
                arrayOf(
                    android.provider.MediaStore.Images.Media._ID,
                    android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                    android.provider.MediaStore.Images.Media.DATE_ADDED,
                    android.provider.MediaStore.Images.Media.DATE_TAKEN,
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH
                )
            } else {
                arrayOf(
                    android.provider.MediaStore.Images.Media._ID,
                    android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                    android.provider.MediaStore.Images.Media.DATE_ADDED,
                    android.provider.MediaStore.Images.Media.DATE_TAKEN
                )
            }
            val sel = "${android.provider.MediaStore.Images.Media.DATE_ADDED} >= ?"
            val args = arrayOf(cutoffSec.toString())
            contentResolver.query(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj, sel, args,
                "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val id = cur.getLong(0)
                    val name = cur.getString(1)?.lowercase().orEmpty()
                    val dateAddedMs = cur.getLong(2) * 1000L
                    val dateTakenMs = if (!cur.isNull(3)) cur.getLong(3) else 0L
                    val relPath = if (Build.VERSION.SDK_INT >= 29) cur.getString(4)?.lowercase().orEmpty() else ""
                    val isShot = name.contains("screenshot") || name.contains("screen") || relPath.contains("screenshot")
                    if (isShot) {
                        val shotTimeMs = when {
                            dateTakenMs > nowMs - 120_000L && dateTakenMs <= nowMs + 5_000L -> dateTakenMs
                            else -> dateAddedMs
                        }
                        if (nowMs - shotTimeMs <= 60_000L) {
                            val uri = android.content.ContentUris.withAppendedId(
                                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
                            )
                            return uri to shotTimeMs
                        }
                    }
                }
            }
            null
        } catch (_: Throwable) { null }
    }

    private fun commitScreenshot(uri: android.net.Uri) {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        try {
            val desc = android.content.ClipDescription("Screenshot", arrayOf("image/png", "image/jpeg"))
            val contentInfo = androidx.core.view.inputmethod.InputContentInfoCompat(uri, desc, null)
            val flags = androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            androidx.core.view.inputmethod.InputConnectionCompat.commitContent(ic, info, contentInfo, flags, null)
        } catch (_: Throwable) {
            activePanel = "clipboard"
            renderAll()
        }
    }

    private fun syncClipboardFromSystem() {
        if (isPasswordField) return
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val isSensitive = clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
            if (isSensitive) return
            val txt = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            val cleanTxt = txt.trim()
            if (cleanTxt.isNotEmpty() && cleanTxt != cachedRecentClipText) {
                cachedRecentClipText = cleanTxt
                cachedClipShownTime = System.currentTimeMillis()
            }
            if (txt.isNotBlank()) FluxPrefs.pushClip(this, txt)
        } catch (_: Throwable) {}
    }

    private fun renderAll() {
        refreshCachesAsync()
        val theme = cachedTheme
        val oh = FluxPrefs.getOneHanded(this)
        outerContainer.setBackgroundColor(Color.parseColor(theme.shellBg))
        outerContainer.removeAllViews()

        val screenW = resources.displayMetrics.widthPixels
        if (oh == "left" || oh == "right") {
            val sideStrip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams((screenW * 0.16f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val swap = TextView(this).apply {
                text = if (oh == "left") "→" else "←"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keyText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 18f, theme.keyBorder)
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { bottomMargin = dp(10) }
                setOnClickListener {
                    feedback()
                    FluxPrefs.prefs(this@FluxBoardImeService).edit().putString(FluxPrefs.KEY_ONE_HANDED, if (oh == "left") "right" else "left").apply()
                    renderAll()
                }
            }
            val expand = TextView(this).apply {
                text = "⤢"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keyText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 18f, theme.keyBorder)
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener {
                    feedback()
                    FluxPrefs.prefs(this@FluxBoardImeService).edit().putString(FluxPrefs.KEY_ONE_HANDED, "none").apply()
                    renderAll()
                }
            }
            sideStrip.addView(swap)
            sideStrip.addView(expand)
            rootLayout.layoutParams = LinearLayout.LayoutParams((screenW * 0.84f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            if (oh == "left") {
                outerContainer.addView(rootLayout)
                outerContainer.addView(sideStrip)
            } else {
                outerContainer.addView(sideStrip)
                outerContainer.addView(rootLayout)
            }
        } else {
            rootLayout.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            outerContainer.addView(rootLayout)
        }

        // Remove any previous floating handle bar before re-adding
        val oldHandle = rootLayout.findViewWithTag<View>("float_handle_bar")
        if (oldHandle != null) rootLayout.removeView(oldHandle)

        if (FluxPrefs.isFloating(this)) {
            val fScale = FluxPrefs.getFloatScale(this)
            val fW = (screenW * fScale).toInt().coerceIn(dp(240), screenW)
            outerContainer.setBackgroundColor(Color.TRANSPARENT)
            outerContainer.clipChildren = false
            outerContainer.clipToPadding = false
            outerContainer.gravity = Gravity.CENTER_HORIZONTAL
            rootLayout.background = FluxPrefs.roundedBg(this, theme.shellBg, 22f, theme.shellBorder, 1.5f)
            rootLayout.setPadding(dp(6), dp(4), dp(6), dp(10))
            rootLayout.layoutParams = LinearLayout.LayoutParams(fW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(6)
                bottomMargin = dp(12)
            }
            rootLayout.translationX = FluxPrefs.getFloatX(this)
            rootLayout.translationY = FluxPrefs.getFloatY(this)

            // Floating handle bar: [-]  [::: Drag to move :::]  [+]  [X]
            val handleBar = LinearLayout(this).apply {
                tag = "float_handle_bar"
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(2), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32))
            }
            fun hBtn(txt: String, onTap: () -> Unit): TextView = TextView(this).apply {
                text = txt; textSize = 15f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(FluxPrefs.stripIconColor(theme))
                background = FluxPrefs.softRoundedBg(this@FluxBoardImeService, FluxPrefs.withAlpha(theme.keyBg, 200), 12f)
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(24)).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { feedback(); onTap() }
            }
            handleBar.addView(hBtn("−") {
                FluxPrefs.setFloatScale(this, FluxPrefs.getFloatScale(this) - 0.06f)
                renderAll()
            })
            val dragGrip = LinearLayout(this).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
                addView(View(this@FluxBoardImeService).apply {
                    background = FluxPrefs.softRoundedBg(this@FluxBoardImeService, FluxPrefs.withAlpha(theme.keySub, 170), 99f)
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(4))
                })
                var dX = 0f; var dY = 0f; var startTX = 0f; var startTY = 0f
                setOnTouchListener { v, ev ->
                    val screenH = resources.displayMetrics.heightPixels
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            dX = ev.rawX; dY = ev.rawY
                            startTX = rootLayout.translationX
                            startTY = rootLayout.translationY
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val maxX = ((screenW - fW) / 2f).coerceAtLeast(dp(12).toFloat())
                            val nX = (startTX + (ev.rawX - dX)).coerceIn(-maxX, maxX)
                            val nY = (startTY + (ev.rawY - dY)).coerceIn(-dp(360).toFloat(), dp(48).toFloat())
                            rootLayout.translationX = nX
                            rootLayout.translationY = nY
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            // Dragged to bottom edge -> snap back to normal docked keyboard
                            if (ev.rawY > screenH - dp(68) || rootLayout.translationY >= dp(36)) {
                                feedback()
                                FluxPrefs.prefs(this@FluxBoardImeService).edit().putBoolean(FluxPrefs.KEY_FLOATING, false).apply()
                                FluxPrefs.setFloatOffset(this@FluxBoardImeService, 0f, 0f)
                                rootLayout.translationX = 0f
                                rootLayout.translationY = 0f
                                renderAll()
                            } else {
                                FluxPrefs.setFloatOffset(this@FluxBoardImeService, rootLayout.translationX, rootLayout.translationY)
                            }
                            true
                        }
                        else -> false
                    }
                }
            }
            handleBar.addView(dragGrip)
            handleBar.addView(hBtn("+") {
                FluxPrefs.setFloatScale(this, FluxPrefs.getFloatScale(this) + 0.06f)
                renderAll()
            })
            handleBar.addView(hBtn("×") {
                FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_FLOATING, false).apply()
                FluxPrefs.setFloatOffset(this, 0f, 0f)
                rootLayout.translationX = 0f
                rootLayout.translationY = 0f
                renderAll()
            })
            rootLayout.addView(handleBar, 0)
        } else {
            rootLayout.translationX = 0f
            rootLayout.translationY = 0f
            rootLayout.setBackgroundColor(Color.parseColor(theme.shellBg))
            rootLayout.setPadding(dp(3), dp(4), dp(3), dp(8))
            (rootLayout.layoutParams as? LinearLayout.LayoutParams)?.setMargins(0, 0, 0, 0)
        }
        topStrip.visibility = if (FluxPrefs.isSuggStripOn(this) || activePanel != "none") View.VISIBLE else View.GONE
        renderTopStrip(theme)
        renderPanel(theme)
        renderKeys(theme)
    }

    private fun lineBtn(theme: FluxTheme, iconKind: String, active: Boolean = false, sizeDp: Int = 20, onClick: () -> Unit): ImageView {
        val col = if (active) Color.parseColor(theme.accentText) else FluxPrefs.stripIconColor(theme)
        return ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@FluxBoardImeService, iconKind, col))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp((38 - sizeDp) / 2), dp((38 - sizeDp) / 2), dp((38 - sizeDp) / 2), dp((38 - sizeDp) / 2))
            if (active) background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 19f)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { feedback(); onClick() }
        }
    }

    private fun makeUndoPill(theme: FluxTheme): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 18f, theme.keyBorder)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginStart = dp(6)
            }
            addView(ImageView(this@FluxBoardImeService).apply {
                setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "undo", Color.parseColor(theme.keyText)))
                layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(5) }
            })
            addView(TextView(this@FluxBoardImeService).apply {
                text = "Undo"
                textSize = 12.5f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.keyText))
            })
            setOnClickListener {
                val toRestore = lastDeletedForUndo
                lastDeletedForUndo = ""
                feedback()
                if (toRestore.isNotEmpty()) {
                    currentInputConnection?.commitText(toRestore, 1)
                }
                renderTopStrip(cachedTheme)
            }
        }
    }

    private fun renderTopStrip(theme: FluxTheme) {
        topStrip.removeAllViews()
        topStrip.setPadding(dp(4), 0, dp(4), dp(2))
        val fastRow = rootLayout.findViewWithTag<View>("fastEmojiRow")
        if (fastRow != null) rootLayout.removeView(fastRow)
        if (isChatInputField && FluxPrefs.isEmojiFastRow(this) && activePanel == "none") {
            val er = LinearLayout(this).apply {
                tag = "fastEmojiRow"
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(2), dp(4), dp(2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
            }
            for (em in listOf("😂","😘","😀","❤️","😭","😃","😄","😎","🔥","👍")) {
                er.addView(TextView(this).apply {
                    text = em; textSize = 18f; gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener { feedback(); flushAvro(); currentInputConnection?.commitText(em, 1) }
                })
            }
            rootLayout.addView(er, 0)
        }

        val isEditing = activePanel == "tools" && editToolsMode
        val leftIcon = if (isEditing) "check" else if (activePanel != "none") "close" else "grid"
        topStrip.addView(lineBtn(theme, leftIcon, activePanel != "none" || isEditing) {
            if (isEditing) {
                editToolsMode = false
            } else {
                activePanel = if (activePanel == "none") "tools" else "none"
            }
            renderAll()
        })

        val pinned = FluxPrefs.getPinnedTools(this)
        val showAvroBar = activeLang == "avro" && avroBuffer.isNotEmpty() && activePanel == "none"

        val midWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }

        val stripBefore = if (activePanel == "none" && avroBuffer.isEmpty()) {
            try { currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: "" } catch (_: Throwable) { "" }
        } else {
            ""
        }
        if (activePanel == "none" && activeLang in listOf("en", "en_uk") && !isSymbols) {
            syncCurrentWordFromText(stripBefore)
        }
        val afterSentenceOrEmpty = isAtStartOrAfterSentenceEndFromText(stripBefore)
        val hasFreshClipOrSs = activePanel == "none" && !isPasswordField && cachedClipSugg && currentWord.isEmpty() && (
            (cachedScreenshotUri != null && (System.currentTimeMillis() - cachedScreenshotTimeMs < 60_000L)) ||
            (cachedRecentClipText.isNotEmpty() && (System.currentTimeMillis() - cachedClipShownTime < 60_000L))
        )
        val showNextWords = activePanel == "none" && !isPasswordField && !afterSentenceOrEmpty && !hasFreshClipOrSs && currentWord.isEmpty() && lastCommittedWord.isNotEmpty() && FluxPrefs.isNextWordSuggOn(this) && (activeLang == "en" || activeLang == "en_uk")
        val showSuggestions = activePanel == "none" && !isPasswordField && !afterSentenceOrEmpty && currentWord.isNotEmpty() && FluxPrefs.isWordSuggOn(this) && (activeLang == "en" || activeLang == "en_uk")
        val showSymEmojiStrip = activePanel == "none" && isSymbols && FluxPrefs.isEmojiInSym(this)
        val ssIsFreshGlobal = activePanel == "none" && cachedClipSugg && cachedScreenshotUri != null && (System.currentTimeMillis() - cachedScreenshotTimeMs < 60_000L)
        if (activePanel == "none" && lastDeletedForUndo.isNotEmpty() && !ssIsFreshGlobal) {
            midWrap.gravity = Gravity.CENTER
            midWrap.addView(makeUndoPill(theme))
        } else if (showSymEmojiStrip) {
            val classic = FluxPrefs.getEmojiFont(this) == "classic"
            val emBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            for (em in FluxPrefs.getRecentEmojis(this).take(6)) {
                emBar.addView(TextView(this).apply {
                    text = em
                    textSize = if (classic) 17f else 20f
                    alpha = if (classic) 0.86f else 1f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener { feedback(); flushAvro(); currentInputConnection?.commitText(em, 1) }
                })
            }
            midWrap.addView(emBar)
        } else if (showAvroBar) {
            val rawA = avroBuffer.toString()
            val primaryBn = safeAvro(rawA)
            if (cachedAvroMode == "smart") {
                val exactBn = try { NativeEngine.processAvro(rawA) } catch (_: Throwable) { rawA }
                val opts = listOf(primaryBn, exactBn, rawA).distinct()
                val aRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                for ((idx, opt) in opts.withIndex()) {
                    if (idx > 0) aRow.addView(View(this).apply { setBackgroundColor(Color.parseColor(theme.keyBorder)); layoutParams = LinearLayout.LayoutParams(dp(1), dp(18)) })
                    aRow.addView(TextView(this).apply {
                        text = opt; textSize = 14f; paint.isFakeBoldText = idx == 1; gravity = Gravity.CENTER; isSingleLine = true
                        setTextColor(Color.parseColor(if (idx == 0) theme.accent else theme.keyText))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        setOnClickListener {
                            feedback()
                            currentInputConnection?.commitText(opt, 1)
                            avroBuffer.clear()
                            renderTopStrip(cachedTheme)
                        }
                    })
                }
                midWrap.addView(aRow)
            } else {
                val avroTv = TextView(this).apply {
                    text = primaryBn
                    textSize = 15f
                    typeface = FluxPrefs.getTypeface(this@FluxBoardImeService)
                    setTextColor(Color.parseColor(theme.keyText))
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setOnClickListener { flushAvro() }
                }
                midWrap.addView(avroTv)
            }
        } else if (showSuggestions) {
            val suggs = buildSuggestions(currentWord.toString())
            val sRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val stripFg = FluxPrefs.stripIconColor(theme)
            for ((idx, sg) in suggs.withIndex()) {
                if (idx > 0) {
                    sRow.addView(View(this).apply {
                        setBackgroundColor(FluxPrefs.withAlpha(if (FluxPrefs.isDarkBg(theme.shellBg)) "#FFFFFF" else "#000000", 36))
                        layoutParams = LinearLayout.LayoutParams(dp(1), dp(18))
                    })
                }
                sRow.addView(TextView(this).apply {
                    text = sg
                    textSize = 13.5f
                    paint.isFakeBoldText = idx == 1
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(if (idx == 1) Color.parseColor(theme.accent) else stripFg)
                    if (idx == 1) {
                        background = FluxPrefs.softRoundedBg(this@FluxBoardImeService, FluxPrefs.withAlpha(theme.accent, 24), 16f)
                    }
                    setPadding(dp(6), 0, dp(6), 0)
                    layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
                    setOnClickListener {
                        feedback()
                        applySuggestion(sg)
                    }
                })
            }
            midWrap.addView(sRow)
        } else if (showNextWords) {
            val rawNexts = nextWordMap[lastCommittedWord.lowercase()].orEmpty()
            val fallbackNexts = listOf("the", "to", "and", "is", "you")
            val nexts = (rawNexts + fallbackNexts).distinct().take(3)
            if (nexts.isNotEmpty()) {
                val nRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                for ((idx, nw) in nexts.take(3).withIndex()) {
                    if (idx > 0) nRow.addView(View(this).apply { setBackgroundColor(Color.parseColor(theme.keyBorder)); layoutParams = LinearLayout.LayoutParams(dp(1), dp(18)) })
                    nRow.addView(TextView(this).apply {
                        text = nw; textSize = 13.5f; gravity = Gravity.CENTER; maxLines = 1
                        setTextColor(FluxPrefs.stripIconColor(theme))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        setOnClickListener {
                            feedback()
                            currentInputConnection?.commitText("$nw ", 1)
                            lastCommittedWord = nw
                            renderTopStrip(FluxPrefs.getTheme(this@FluxBoardImeService))
                        }
                    })
                }
                midWrap.addView(nRow)
            }
        } else if (activePanel == "none" && cachedClipSugg && currentWord.isEmpty() && (
                (cachedScreenshotUri != null && (System.currentTimeMillis() - cachedScreenshotTimeMs < 60_000L)) ||
                (cachedRecentClipText.isNotEmpty() && (System.currentTimeMillis() - cachedClipShownTime < 60_000L))
            )) {
            val nowMs = System.currentTimeMillis()
            val ssFresh = cachedScreenshotUri != null && (nowMs - cachedScreenshotTimeMs < 60_000L)
            val clipFresh = cachedRecentClipText.isNotEmpty() && (nowMs - cachedClipShownTime < 60_000L)
            val showClipFirst = clipFresh && (!ssFresh || cachedClipShownTime >= cachedScreenshotTimeMs)
            if (showClipFirst) {
                val clipFull = cachedRecentClipText
                val preview = if (clipFull.length > 20) clipFull.take(18) + "…" else clipFull
                val cPill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 16f, theme.accent, 1.3f)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
                    setOnClickListener {
                        feedback()
                        flushAvro()
                        currentInputConnection?.commitText(clipFull, 1)
                        cachedRecentClipText = ""
                        cachedClipShownTime = 0L
                        renderTopStrip(cachedTheme)
                    }
                }
                cPill.addView(ImageView(this).apply {
                    setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "clipboard", Color.parseColor(theme.accent)))
                    layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) }
                })
                cPill.addView(TextView(this).apply {
                    text = preview.replace("\n", " ")
                    textSize = 12.5f
                    paint.isFakeBoldText = true
                    maxLines = 1
                    setTextColor(Color.parseColor(theme.keyText))
                })
                midWrap.gravity = Gravity.CENTER
                midWrap.addView(cPill)
            } else {
                val ssUri = cachedScreenshotUri!!
                val ssPill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 16f, theme.accent, 1.3f)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
                    setOnClickListener {
                        feedback()
                        commitScreenshot(ssUri)
                        cachedScreenshotUri = null
                        cachedScreenshotTimeMs = 0L
                        renderTopStrip(cachedTheme)
                    }
                }
                val thumb = cachedScreenshotThumb
                if (thumb != null) {
                    val iv = ImageView(this).apply {
                        setImageBitmap(thumb)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBorder, 99f)
                        clipToOutline = true
                        layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) }
                    }
                    ssPill.addView(iv)
                }
                ssPill.addView(TextView(this).apply {
                    text = "Screenshot"
                    textSize = 12.5f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(theme.keyText))
                })
                midWrap.gravity = Gravity.CENTER
                midWrap.addView(ssPill)
                if (lastDeletedForUndo.isNotEmpty()) {
                    midWrap.addView(makeUndoPill(theme))
                }
            }

        } else if (activePanel == "none" && cachedClipSugg && afterSentenceOrEmpty && cachedRecentClipText.isNotEmpty() && (System.currentTimeMillis() - cachedClipShownTime < 60_000L)) {
            val clipFull = cachedRecentClipText
            val preview = if (clipFull.length > 20) clipFull.take(18) + "…" else clipFull
            val cPill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 16f, theme.accent, 1.3f)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
                setOnClickListener {
                    feedback()
                    flushAvro()
                    currentInputConnection?.commitText(clipFull, 1)
                    cachedRecentClipText = ""
                    cachedClipShownTime = 0L
                    renderTopStrip(FluxPrefs.getTheme(this@FluxBoardImeService))
                }
            }
            cPill.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "clipboard", Color.parseColor(theme.accent)))
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) }
            })
            cPill.addView(TextView(this).apply {
                text = preview.replace("\n", " ")
                textSize = 12.5f
                paint.isFakeBoldText = true
                maxLines = 1
                setTextColor(Color.parseColor(theme.keyText))
            })
            midWrap.gravity = Gravity.CENTER
            midWrap.addView(cPill)
        } else if (activePanel == "none" && isChatInputField && FluxPrefs.isGifSugg(this) && currentWord.isEmpty()) {
            val hintPill = TextView(this).apply {
                text = "Sticker · Emoji"
                textSize = 12f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.accent))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 16f, theme.keyBorder)
                setPadding(dp(14), dp(5), dp(14), dp(5))
                setOnClickListener { feedback(); activePanel = "sticker"; renderAll() }
            }
            midWrap.gravity = Gravity.CENTER
            midWrap.addView(hintPill)
        } else {
            val iconHolder = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val eqSpace = pinned.size <= 6
            for (tid in pinned) {
                val b = lineBtn(theme, tid, activePanel == tid) {
                    if (!isEditing) runTool(tid)
                }
                if (isEditing) {
                    b.background = FluxPrefs.roundedBg(this, theme.keyBg, 19f, theme.accent, 1.4f)
                    var dStartX = 0f
                    var dStartY = 0f
                    var moved = false
                    b.setOnTouchListener { v, ev ->
                        when (ev.action) {
                            MotionEvent.ACTION_DOWN -> { dStartX = ev.rawX; dStartY = ev.rawY; moved = false; true }
                            MotionEvent.ACTION_MOVE -> {
                                val dx = ev.rawX - dStartX
                                val dy = ev.rawY - dStartY
                                if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                                v.translationX = dx * 0.45f
                                v.translationY = dy * 0.45f
                                v.alpha = 0.85f
                                true
                            }
                            MotionEvent.ACTION_UP -> {
                                val dx = ev.rawX - dStartX
                                val dy = ev.rawY - dStartY
                                v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(140).start()
                                val list = FluxPrefs.getPinnedTools(this)
                                val idx = list.indexOf(tid)
                                if (dy > dp(42) && list.size > 1) {
                                    list.remove(tid)
                                    FluxPrefs.setPinnedTools(this, list)
                                    feedback(); renderAll()
                                } else if (abs(dx) > dp(34) && idx >= 0) {
                                    val target = (idx + if (dx > 0) 1 else -1).coerceIn(0, list.size - 1)
                                    if (target != idx) {
                                        list.removeAt(idx); list.add(target, tid)
                                        FluxPrefs.setPinnedTools(this, list)
                                        feedback(); renderAll()
                                    }
                                } else if (!moved && list.size > 1) {
                                    list.remove(tid)
                                    FluxPrefs.setPinnedTools(this, list)
                                    feedback(); renderAll()
                                }
                                true
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                v.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(120).start()
                                true
                            }
                            else -> false
                        }
                    }
                }
                val lp = if (eqSpace) {
                    LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
                } else {
                    LinearLayout.LayoutParams(dp(38), dp(36)).apply { marginStart = dp(3); marginEnd = dp(3) }
                }
                b.layoutParams = lp
                iconHolder.addView(b)
            }
            if (eqSpace) {
                midWrap.addView(iconHolder)
            } else {
                val hs = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                hs.addView(iconHolder)
                midWrap.addView(hs)
            }
        }
        topStrip.addView(midWrap)

        if (FluxPrefs.isVoiceOn(this)) {
            topStrip.addView(lineBtn(theme, "mic", activePanel == "voice") {
                if (activePanel == "voice") {
                    stopVoiceTyping()
                } else {
                    startVoiceTyping()
                }
            })
        }
        // Down-arrow collapse button removed per user request
    }

    private fun runTool(tid: String) {
        when (tid) {
            "settings" -> startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra("open_tab", "settings")
            })
            "undo" -> {
                val ic = currentInputConnection ?: return
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z))
            }
            "onehanded" -> {
                val cur = FluxPrefs.getOneHanded(this)
                FluxPrefs.prefs(this).edit().putString(FluxPrefs.KEY_ONE_HANDED, if (cur == "none") "right" else "none").apply()
                activePanel = "none"
                renderAll()
            }
            "lang" -> {
                flushAvro()
                val order = FluxPrefs.getEnabledVariants(this)
                activeLang = order[(order.indexOf(activeLang) + 1) % order.size]
                FluxPrefs.setActiveLang(this, activeLang)
                activePanel = "none"
                renderAll()
            }
            "share" -> {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Check out Flux Board keyboard: https://github.com/saminmahmud05/Flux-Board")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(share, "Share Flux Board").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "floating" -> {
                val next = !FluxPrefs.isFloating(this)
                FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_FLOATING, next).apply()
                activePanel = "none"
                renderAll()
            }
            "autofill" -> {
                syncClipboardFromSystem()
                val clip = FluxPrefs.getClipHistory(this).firstOrNull()
                if (!clip.isNullOrBlank()) currentInputConnection?.commitText(clip, 1)
                activePanel = "none"
                renderAll()
            }
            "translate" -> {
                if (activePanel == "translate") activePanel = "none"
                else {
                    activePanel = "translate"
                    trFromLang = FluxPrefs.getTranslateFrom(this)
                    trToLang = FluxPrefs.getTranslateTo(this)
                    trDetectedLang = ""
                    trPickingSide = ""
                    trErrorMsg = ""
                    trLoading = false
                    trBuffer.clear()
                    trPreviewText = ""
                    trLastCommitted = ""
                }
                renderAll()
            }
            else -> {
                activePanel = if (activePanel == tid) "none" else tid
                renderAll()
            }
        }
    }

    private fun renderPanel(theme: FluxTheme) {
        panelContainer.removeAllViews()
        when (activePanel) {
            "tools" -> renderToolsPanel(theme)
            "emoji" -> renderEmojiPanel(theme)
            "sticker" -> renderStickerPanel(theme)
            "theme" -> renderThemePanel(theme)
            "translate" -> renderTranslatePanel(theme)
            "voice" -> renderVoicePanel(theme)
            "clipboard" -> renderClipboardPanel(theme)
            "textedit" -> renderTextEditPanel(theme)
            "gif" -> renderGifPanel(theme)
            "resize" -> renderResizePanel(theme)
            "numpad" -> renderNumpadPanel(theme)
            "langs" -> renderLanguagePanel(theme)
        }
    }

    private fun renderToolsPanel(theme: FluxTheme) {
        val pinned = FluxPrefs.getPinnedTools(this)
        val unpinned = FluxPrefs.ALL_TOOL_IDS.filter { it !in pinned }
        val perPage = 6
        val pageCount = ((unpinned.size + perPage - 1) / perPage).coerceAtLeast(1)
        if (toolsPage >= pageCount) toolsPage = pageCount - 1
        val pageItems = unpinned.drop(toolsPage * perPage).take(perPage)

        if (editToolsMode) {
            panelContainer.addView(TextView(this).apply {
                text = "Hold and drag to customize"
                textSize = 12f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keyText))
                setPadding(0, dp(4), 0, dp(6))
            })
        }

        if (editToolsMode) {
            val colsWrap = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(6), dp(2), dp(6), dp(4))
                alpha = 0f
                translationY = dp(6).toFloat()
            }
            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
            }
            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
            }
            val half = (unpinned.size + 1) / 2
            for ((idx, tid) in unpinned.withIndex()) {
                val pill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 22f, theme.accent, 1.25f)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(7)
                    }
                    setOnClickListener {
                        val next = FluxPrefs.getPinnedTools(this@FluxBoardImeService)
                        if (tid !in next) {
                            next.add(tid)
                            FluxPrefs.setPinnedTools(this@FluxBoardImeService, next)
                            feedback()
                            renderAll()
                        }
                    }
                }
                val icCol = Color.parseColor(theme.keyText)
                pill.addView(ImageView(this).apply {
                    setImageDrawable(FluxIcons.get(this@FluxBoardImeService, tid, icCol))
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
                })
                pill.addView(TextView(this).apply {
                    text = FluxPrefs.toolLabel(tid)
                    textSize = 13f
                    paint.isFakeBoldText = true
                    setTextColor(icCol)
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                pill.addView(TextView(this).apply {
                    text = "+"
                    textSize = 16f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(theme.accent))
                })
                // Fill top-to-bottom down Column 1, then top-to-bottom down Column 2!
                if (idx < half) leftCol.addView(pill) else rightCol.addView(pill)
            }
            colsWrap.addView(leftCol)
            colsWrap.addView(rightCol)
            val sv = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(164))
            }
            sv.addView(colsWrap)
            panelContainer.addView(sv)
            colsWrap.animate().alpha(1f).translationY(0f).setDuration(140L).start()

            // Footer with Done button
            val eFooter = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(4), dp(10), dp(6))
            }
            eFooter.addView(TextView(this).apply {
                text = "Tap + to add · Tap top icons to remove"
                textSize = 11f
                setTextColor(FluxPrefs.stripIconColor(theme))
                alpha = 0.72f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val doneBtn = TextView(this).apply {
                text = "Done"
                textSize = 12f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.accentText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 18f)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener { feedback(); editToolsMode = false; renderAll() }
            }
            eFooter.addView(doneBtn)
            panelContainer.addView(eFooter)
            return
        }

        val grid = GridLayout(this).apply {
            columnCount = 2
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        for (tid in pageItems) {
            val isAct = (tid == "onehanded" && FluxPrefs.getOneHanded(this) != "none") || (tid == "floating" && FluxPrefs.isFloating(this))
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, if (isAct) theme.accent else theme.keyBg, 22f, if (editToolsMode) theme.accent else theme.keyBorder, if (editToolsMode) 1.3f else 1f)
                setPadding(dp(12), dp(11), dp(12), dp(11))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
            }
            val icCol = Color.parseColor(if (isAct) theme.accentText else theme.keyText)
            pill.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@FluxBoardImeService, tid, icCol))
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
            })
            pill.addView(TextView(this).apply {
                text = FluxPrefs.toolLabel(tid)
                textSize = 13f
                paint.isFakeBoldText = true
                setTextColor(icCol)
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (tid in listOf("sticker", "gif", "emoji", "textedit", "clipboard", "theme")) {
                pill.addView(TextView(this).apply {
                    text = "›"
                    textSize = 15f
                    setTextColor(Color.parseColor(if (isAct) theme.accentText else theme.keySub))
                })
            }

            if (editToolsMode) {
                var sy = 0f
                var sx = 0f
                pill.setOnTouchListener { v, ev ->
                    when (ev.action) {
                        MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; true }
                        MotionEvent.ACTION_MOVE -> {
                            v.translationX = (ev.rawX - sx) * 0.55f
                            v.translationY = (ev.rawY - sy) * 0.55f
                            v.scaleX = 1.05f; v.scaleY = 1.05f
                            v.elevation = dp(8).toFloat()
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            val dy = ev.rawY - sy
                            val dx = ev.rawX - sx
                            v.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(150).start()
                            v.elevation = 0f
                            if (dy < -dp(38) || (abs(dx) < dp(12) && abs(dy) < dp(12))) {
                                val next = FluxPrefs.getPinnedTools(this@FluxBoardImeService)
                                if (tid !in next) {
                                    next.add(tid)
                                    FluxPrefs.setPinnedTools(this@FluxBoardImeService, next)
                                    feedback(); renderAll()
                                }
                            } else if (dx < -dp(45) && toolsPage < pageCount - 1) {
                                toolsPage++; renderAll()
                            } else if (dx > dp(45) && toolsPage > 0) {
                                toolsPage--; renderAll()
                            }
                            true
                        }
                        else -> false
                    }
                }
            } else {
                var tsx = 0f
                var tsy = 0f
                var swiped = false
                pill.setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            tsx = ev.rawX; tsy = ev.rawY; swiped = false
                            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(45).start()
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = ev.rawX - tsx
                            val dy = ev.rawY - tsy
                            if (abs(dx) > dp(24) && abs(dx) > abs(dy) * 1.2f) {
                                swiped = true
                                v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                            }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                            val dx = ev.rawX - tsx
                            if (swiped) {
                                if (dx < -dp(36) && toolsPage < pageCount - 1) {
                                    cursorTickHaptic(); toolsPage++; renderAll()
                                } else if (dx > dp(36) && toolsPage > 0) {
                                    cursorTickHaptic(); toolsPage--; renderAll()
                                }
                            } else {
                                feedback(); runTool(tid)
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                            true
                        }
                        else -> false
                    }
                }
            }
            grid.addView(pill)
        }
        var gsx = 0f
        grid.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { gsx = ev.rawX; true }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.rawX - gsx
                    if (dx < -dp(36) && toolsPage < pageCount - 1) { cursorTickHaptic(); toolsPage++; renderAll() }
                    else if (dx > dp(36) && toolsPage > 0) { cursorTickHaptic(); toolsPage--; renderAll() }
                    true
                }
                else -> false
            }
        }
        panelContainer.addView(grid)

        // Footer: centered pagination dots + bottom-right pencil Edit button
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        footer.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(44), 1) })
        val dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        for (pi in 0 until pageCount) {
            dots.addView(View(this).apply {
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, if (pi == toolsPage) theme.accent else theme.keySub, 99f)
                layoutParams = LinearLayout.LayoutParams(dp(if (pi == toolsPage) 14 else 6), dp(6)).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { feedback(); toolsPage = pi; renderAll() }
            })
        }
        footer.addView(dots)

        val editBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, if (editToolsMode) theme.accent else theme.keyBg, 18f, theme.keyBorder)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { feedback(); editToolsMode = !editToolsMode; renderAll() }
        }
        if (editToolsMode) {
            editBtn.addView(TextView(this).apply { text = "Done"; textSize = 12f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(theme.accentText)) })
        } else {
            editBtn.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "pencil", Color.parseColor(theme.keyText)))
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
            })
        }
        footer.addView(editBtn)
        panelContainer.addView(footer)
    }

    private fun renderGifPanel(theme: FluxTheme) {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(8)) }

        // Online GIFs section (loads live animated/preview frames from public CDN)
        col.addView(TextView(this).apply {
            text = "Online GIFs"
            textSize = 11.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(4), dp(2), 0, dp(6))
        })
        val onlineGifs = listOf(
            Triple("Funny", "https://media.giphy.com/media/l0MYt5jPR6QX5pnqM/giphy.gif", "😂 LOL"),
            Triple("Thumbs Up", "https://media.giphy.com/media/111ebonMs90YLu/giphy.gif", "👍 Awesome!"),
            Triple("Clap", "https://media.giphy.com/media/l3q2XhfQ8oCkm1Ts4/giphy.gif", "👏 Bravo!"),
            Triple("Love", "https://media.giphy.com/media/26BRv0ThflsHCqDrG/giphy.gif", "❤️ Love you!"),
            Triple("Party", "https://media.giphy.com/media/g9582DNuQppxC/giphy.gif", "🎉 Cheers!"),
            Triple("Fire", "https://media.giphy.com/media/l0HlHFRbmaZtBRhXG/giphy.gif", "🔥 Fire!")
        )
        val ogGrid = GridLayout(this).apply { columnCount = 3 }
        for ((label, gifUrl, fallbackTxt) in onlineGifs) {
            val card = android.widget.FrameLayout(this).apply {
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.accent, 1.2f)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = dp(68)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener {
                    feedback(); flushAvro()
                    currentInputConnection?.commitText("$fallbackTxt ", 1)
                }
            }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            loadOnlineImage(gifUrl, iv)
            val badge = TextView(this).apply {
                text = label; textSize = 10.5f; paint.isFakeBoldText = true
                setTextColor(Color.WHITE)
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, "#B3000000", 8f)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                    leftMargin = dp(4); bottomMargin = dp(4)
                }
            }
            card.addView(iv)
            card.addView(badge)
            ogGrid.addView(card)
        }
        col.addView(ogGrid)

        // Offline GIF reactions (always available offline!)
        col.addView(TextView(this).apply {
            text = "Offline Reactions"
            textSize = 11.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.keySub))
            setPadding(dp(4), dp(10), 0, dp(6))
        })
        val offGifs = listOf(
            "😄 LOL", "🔥 LIT", "❤️ LOVE", "👍 YES!", "🎉 PARTY", "😎 COOL",
            "😭 CRY", "👏 CLAP", "🤩 WOW", "🤣 HAHA", "🙏 THANKS", "😍 ADORE"
        )
        val grid = GridLayout(this).apply { columnCount = 3 }
        for (g in offGifs) {
            grid.addView(TextView(this).apply {
                text = g; textSize = 12.5f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keyText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.keyBorder)
                setPadding(dp(6), dp(13), dp(6), dp(13))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener { feedback(); flushAvro(); currentInputConnection?.commitText("$g ", 1) }
            })
        }
        col.addView(grid)
        scroll.addView(col)
        panelContainer.addView(scroll)
    }

    private fun renderResizePanel(theme: FluxTheme) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(14)) }
        val cur = FluxPrefs.getKeySizePct(this)
        col.addView(TextView(this).apply {
            text = "Keyboard Height · $cur%"
            textSize = 14f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.keyText)); setPadding(0, 0, 0, dp(10))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((lbl, delta) in listOf("− Smaller" to -5, "Reset 100%" to 0, "+ Taller" to 5)) {
            row.addView(TextView(this).apply {
                text = lbl; textSize = 13f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (delta == 0) theme.accentText else theme.keyText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, if (delta == 0) theme.accent else theme.keyBg, 16f, theme.keyBorder)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) }
                setOnClickListener {
                    feedback()
                    val next = if (delta == 0) 100 else (FluxPrefs.getKeySizePct(this@FluxBoardImeService) + delta).coerceIn(80, 130)
                    FluxPrefs.prefs(this@FluxBoardImeService).edit().putInt(FluxPrefs.KEY_SIZE, next).apply()
                    renderAll()
                }
            })
        }
        col.addView(row)
        panelContainer.addView(col)
    }

    private fun renderEmojiPanel(theme: FluxTheme) {
        val classic = FluxPrefs.getEmojiFont(this) == "classic"
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(2), dp(4), dp(2)) }

        // Top bar: Back | Search | Category icons
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        topBar.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "back", Color.parseColor(theme.keyText)))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { feedback(); activePanel = "none"; renderAll() }
        })
        val cats = listOf(
            "all" to "★", "recent" to "🕒", "smileys" to "😀",
            "people" to "👍", "hearts" to "❤️", "food" to "🍕", "kaomoji" to ":-)"
        )
        val catScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f)
        }
        val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for ((cid, clbl) in cats) {
            val sel = emojiCategory == cid
            catRow.addView(TextView(this).apply {
                text = clbl; textSize = if (cid == "kaomoji") 11.5f else 15.5f; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) theme.accentText else theme.keyText))
                if (sel) background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 16f)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)).apply { marginStart = dp(4) }
                setOnClickListener { feedback(); emojiCategory = cid; renderPanel(theme) }
            })
        }
        catScroll.addView(catRow)
        topBar.addView(catScroll)
        wrap.addView(topBar)

        // Scrollable Emoji content
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(196))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), 0, dp(4), dp(4)) }

        fun addEmSection(title: String, list: List<String>, cols: Int = 8) {
            if (list.isEmpty()) return
            content.addView(TextView(this).apply {
                text = title; textSize = 11.5f; paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.keySub))
                setPadding(dp(4), dp(6), 0, dp(4))
            })
            val g = GridLayout(this).apply { columnCount = cols }
            for (em in list) {
                g.addView(TextView(this).apply {
                    text = em
                    textSize = if (cols <= 4) 13.5f else (if (classic) 19f else 22.5f)
                    alpha = if (classic) 0.86f else 1f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(theme.keyText))
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0; height = dp(38)
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    }
                    setOnClickListener {
                        feedback(); flushAvro()
                        currentInputConnection?.commitText(em, 1)
                        if (cols > 4) FluxPrefs.pushRecentEmoji(this@FluxBoardImeService, em)
                    }
                })
            }
            content.addView(g)
        }

        val recents = FluxPrefs.getRecentEmojis(this)
        val smileys = emojis.take(80)
        val people = emojis.drop(80).take(44)
        val hearts = emojis.drop(124).take(16)
        val food = emojis.drop(140)
        val kaomojis = listOf(":-)", ":-D", ";-)", ":-P", ":-O", "T_T", "^_^", "¯\\_(ツ)_/¯", "(╯°□°)╯", "(♥‿♥)", "(づ｡◕‿‿◕｡)づ", "ಠ_ಠ", ":-(", "xD", "o_O", "<3")

        when (emojiCategory) {
            "recent" -> addEmSection("Recent Emoji", recents)
            "smileys" -> addEmSection("Smileys & Emotions", smileys)
            "people" -> addEmSection("Gestures & People", people)
            "hearts" -> addEmSection("Hearts & Symbols", hearts)
            "food" -> addEmSection("Food, Sports & Fun", food)
            "kaomoji" -> addEmSection("Emoticons", kaomojis, 4)
            else -> {
                addEmSection("Recent Emoji", recents)
                addEmSection("Smileys & Emotions", smileys)
                addEmSection("Gestures & People", people)
                addEmSection("Hearts & Symbols", hearts)
                addEmSection("Food, Sports & Fun", food)
            }
        }
        scroll.addView(content)
        wrap.addView(scroll)

        // Bottom bar: ABC | Emoji | GIF | Sticker | :-) | Backspace
        val bot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(4))
        }
        val bItems = listOf(
            "ABC" to { activePanel = "none"; renderAll() },
            "☺" to { emojiCategory = "all"; renderPanel(theme) },
            "GIF" to { activePanel = "gif"; renderAll() },
            "Sticker" to { activePanel = "sticker"; renderAll() },
            ":-)" to { emojiCategory = "kaomoji"; renderPanel(theme) }
        )
        for ((lbl, fn) in bItems) {
            val isAct = (lbl == "☺" && emojiCategory != "kaomoji") || (lbl == ":-)" && emojiCategory == "kaomoji")
            bot.addView(TextView(this).apply {
                text = lbl; textSize = if (lbl == "☺") 18f else 12f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (isAct) theme.accentText else theme.keyText))
                background = if (isAct) FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 18f) else null
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
                setOnClickListener { feedback(); fn() }
            })
        }
        bot.addView(TextView(this).apply {
            text = "⌫"; textSize = 18f; gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.keyText))
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.specialBg, 14f)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(36)).apply { marginStart = dp(4) }
            setOnClickListener { feedback(); performBackspace() }
        })
        wrap.addView(bot)

        panelContainer.addView(wrap)
    }

    private fun renderStickerPanel(theme: FluxTheme) {
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(224))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(8)) }

        // Online Stickers (loads crisp PNG images from Google Noto CDN — zero API key!)
        col.addView(TextView(this).apply {
            text = "Online Stickers"
            textSize = 11.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(4), dp(2), 0, dp(6))
        })
        val onlineStickers = listOf(
            "1f602" to "😂", "1f970" to "🥰", "1f525" to "🔥", "1f60e" to "😎",
            "1f44d" to "👍", "1f929" to "🤩", "1f62d" to "😭", "1f389" to "🎉",
            "2764" to "❤️", "1f64f" to "🙏", "1f60d" to "😍", "1f973" to "🥳",
            "1f914" to "🤔", "1f44f" to "👏", "1f4af" to "💯", "1f923" to "🤣",
            "1f618" to "😘", "1f60a" to "😊", "1f31f" to "🌟", "2615" to "☕"
        )
        val oGrid = GridLayout(this).apply { columnCount = 5 }
        for ((hex, fallbackEmoji) in onlineStickers) {
            val url = "https://raw.githubusercontent.com/googlefonts/noto-emoji/main/png/128/emoji_u$hex.png"
            val card = android.widget.FrameLayout(this).apply {
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.keyBorder)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; height = dp(56)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                setOnClickListener {
                    feedback(); flushAvro()
                    currentInputConnection?.commitText(fallbackEmoji, 1)
                }
            }
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            loadOnlineImage(url, iv)
            card.addView(iv)
            oGrid.addView(card)
        }
        col.addView(oGrid)

        // Offline Stickers (always works with zero internet!)
        col.addView(TextView(this).apply {
            text = "Offline Stickers"
            textSize = 11.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.keySub))
            setPadding(dp(4), dp(10), 0, dp(6))
        })
        val offStickers = listOf(
            "HELLO!" to "#F5C43D", "WOW!" to "#FF7043", "LOL" to "#42A5F5",
            "LOVE ♥" to "#EC407A", "OK ✓" to "#66BB6A", "GG!" to "#AB47BC",
            "NICE!" to "#29B6F6", "BRB" to "#8D6E63", "সাব্বাস!" to "#26A69A",
            "ধন্যবাদ!" to "#FFA726", "ভালোবাসা" to "#EF5350", "কেমন আছো?" to "#7E57C2"
        )
        val grid = GridLayout(this).apply { columnCount = 3 }
        for ((txt, colHex) in offStickers) {
            grid.addView(TextView(this).apply {
                text = txt; textSize = 13.5f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, colHex, 16f, "#FFFFFF", 1.5f)
                setPadding(dp(6), dp(14), dp(6), dp(14))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener { feedback(); flushAvro(); currentInputConnection?.commitText("$txt ", 1) }
            })
        }
        col.addView(grid)
        scroll.addView(col)
        panelContainer.addView(scroll)
    }

    private fun renderThemePanel(theme: FluxTheme) {
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(4), dp(6), dp(4), dp(8))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (t in FluxPrefs.THEMES) {
            val sel = t.id == theme.id
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, t.shellBg, 14f, if (sel) t.accent else "#555555", if (sel) 2.5f else 1f)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(110), dp(74)).apply { marginEnd = dp(8) }
                setOnClickListener {
                    feedback()
                    FluxPrefs.prefs(this@FluxBoardImeService).edit()
                        .putString(FluxPrefs.KEY_THEME, t.id)
                        .putInt(FluxPrefs.KEY_RADIUS, -1)
                        .apply()
                    renderAll()
                }
            }
            val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (sw in t.swatches) {
                dots.addView(View(this).apply {
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, sw, 99f)
                    layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(3) }
                })
            }
            card.addView(dots)
            card.addView(TextView(this).apply {
                text = (if (sel) "✓ " else "") + t.name
                textSize = 10f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(Color.parseColor(if (FluxPrefs.isDarkBg(t.shellBg)) "#FFFFFF" else "#1A1A1A"))
                setPadding(0, dp(6), 0, 0)
            })
            row.addView(card)
        }
        hs.addView(row)
        panelContainer.addView(hs)
    }

    private fun startVoiceTyping() {
        if (isPasswordField) return
        flushAvro()
        val hasMic = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            try {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("request_mic", true)
                })
            } catch (_: Throwable) {}
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            try {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.showInputMethodPicker()
            } catch (_: Throwable) {}
            return
        }
        try {
            speechRecognizer?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = sr
            val langTag = when (activeLang) {
                "avro", "probhat", "jatiyo" -> "bn-BD"
                "en_uk" -> "en-GB"
                else -> "en-US"
            }
            voicePartial = ""
            voiceStatus = "Listening (${if (langTag.startsWith("bn")) "বাংলা" else "English"})..."
            voiceListening = true
            activePanel = "voice"
            renderAll()

            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    voiceStatus = "Speak now..."
                    if (activePanel == "voice") renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    voiceStatus = "Processing..."
                    if (activePanel == "voice") renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                }
                override fun onError(error: Int) {
                    if (voiceListening && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                        voiceStatus = "Listening (${if (langTag.startsWith("bn")) "বাংলা" else "English"})..."
                        voicePartial = ""
                        if (activePanel == "voice") renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                        handler.postDelayed({
                            if (voiceListening && activePanel == "voice") {
                                try { speechRecognizer?.startListening(voiceIntentFor(langTag)) } catch (_: Throwable) {}
                            }
                        }, 180L)
                        return
                    }
                    voiceListening = false
                    voiceStatus = when (error) {
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network required for voice typing"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow Microphone permission in app"
                        else -> "Tap mic to try again"
                    }
                    if (activePanel == "voice") renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull()?.trim().orEmpty()
                    if (spoken.isNotEmpty()) {
                        currentInputConnection?.commitText("$spoken ", 1)
                        lastCommittedWord = spoken.substringAfterLast(' ')
                    }
                    voicePartial = ""
                    if (voiceListening && activePanel == "voice") {
                        voiceStatus = "Listening (${if (langTag.startsWith("bn")) "বাংলা" else "English"})..."
                        renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                        handler.postDelayed({
                            if (voiceListening && activePanel == "voice") {
                                try { speechRecognizer?.startListening(voiceIntentFor(langTag)) } catch (_: Throwable) {}
                            }
                        }, 160L)
                    } else {
                        stopVoiceTyping()
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val pText = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (pText.isNotEmpty()) {
                        voicePartial = pText
                        if (activePanel == "voice") renderVoicePanel(FluxPrefs.getTheme(this@FluxBoardImeService))
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            sr.startListening(voiceIntentFor(langTag))
        } catch (_: Throwable) {
            stopVoiceTyping()
        }
    }

    private fun voiceIntentFor(langTag: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
    }

    private fun stopVoiceTyping() {
        voiceListening = false
        try { speechRecognizer?.stopListening() } catch (_: Throwable) {}
        try { speechRecognizer?.destroy() } catch (_: Throwable) {}
        speechRecognizer = null
        if (activePanel == "voice") {
            activePanel = "none"
            renderAll()
        }
    }

    private fun renderVoicePanel(theme: FluxTheme) {
        panelContainer.removeAllViews()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 16f, theme.accent, 1.4f)
            setPadding(dp(12), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(6), dp(4), dp(6), dp(6))
            }
        }
        card.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "mic", Color.parseColor(theme.accentText)))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) }
            setOnClickListener {
                feedback()
                if (voiceListening) stopVoiceTyping() else startVoiceTyping()
            }
        })
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@FluxBoardImeService).apply {
                text = if (voicePartial.isNotEmpty()) voicePartial else voiceStatus
                textSize = 13.5f
                paint.isFakeBoldText = voicePartial.isNotEmpty()
                maxLines = 2
                setTextColor(Color.parseColor(if (voicePartial.isNotEmpty()) theme.keyText else theme.keySub))
            })
        })
        card.addView(TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Color.parseColor(theme.keySub))
            setPadding(dp(10), dp(6), dp(6), dp(6))
            setOnClickListener { feedback(); stopVoiceTyping() }
        })
        panelContainer.addView(card)
    }

    private fun renderTranslatePanel(theme: FluxTheme) {
        panelContainer.removeAllViews()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(6))
        }

        // Top row: [Source Lang ▾]  [⇄]  [Target Lang ▾]  [Close ✕]
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val fromLabel = if (trFromLang == "auto" && trDetectedLang.isNotEmpty()) {
            "Auto (${trDetectedLang.uppercase()}) ▾"
        } else {
            "${trLangLabel(trFromLang)} ▾"
        }
        val fromActive = trPickingSide == "from"
        val fromPill = TextView(this).apply {
            text = fromLabel
            textSize = 11.5f
            paint.isFakeBoldText = true
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(if (fromActive) theme.accentText else theme.keyText))
            background = FluxPrefs.roundedBg(
                this@FluxBoardImeService,
                if (fromActive) theme.accent else theme.specialBg,
                14f,
                if (fromActive) null else theme.keyBorder
            )
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                feedback()
                trPickingSide = if (trPickingSide == "from") "" else "from"
                renderTranslatePanel(theme)
            }
        }

        val swapBtn = TextView(this).apply {
            text = "⇄"
            textSize = 15f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(10), dp(3), dp(10), dp(3))
            setOnClickListener {
                feedback()
                if (trFromLang == "auto") {
                    val detected = if (trDetectedLang.isNotEmpty() && trDetectedLang != trToLang) trDetectedLang else "en"
                    trFromLang = trToLang
                    trToLang = detected
                } else {
                    val tmp = trFromLang
                    trFromLang = trToLang
                    trToLang = tmp
                }
                FluxPrefs.setTranslateFrom(this@FluxBoardImeService, trFromLang)
                FluxPrefs.setTranslateTo(this@FluxBoardImeService, trToLang)
                trDetectedLang = ""
                trPickingSide = ""
                trErrorMsg = ""
                if (trBuffer.isNotEmpty()) triggerTranslate() else { trPreviewText = ""; trLastCommitted = "" }
                renderTranslatePanel(theme)
            }
        }

        val toActive = trPickingSide == "to"
        val toPill = TextView(this).apply {
            text = "${trLangLabel(trToLang)} ▾"
            textSize = 11.5f
            paint.isFakeBoldText = true
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(if (toActive) theme.accentText else theme.keyText))
            background = FluxPrefs.roundedBg(
                this@FluxBoardImeService,
                if (toActive) theme.accent else theme.specialBg,
                14f,
                if (toActive) null else theme.keyBorder
            )
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                feedback()
                trPickingSide = if (trPickingSide == "to") "" else "to"
                renderTranslatePanel(theme)
            }
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 13f
            setTextColor(Color.parseColor(theme.keySub))
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                feedback()
                trPickingSide = ""
                activePanel = "none"
                renderAll()
            }
        }

        topRow.addView(fromPill)
        topRow.addView(swapBtn)
        topRow.addView(toPill)
        topRow.addView(closeBtn)
        bar.addView(topRow)

        // Optional inline scrollable language picker strip when user taps Source or Target pill
        if (trPickingSide.isNotEmpty()) {
            val hs = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(5), 0, dp(2))
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val currentCode = if (trPickingSide == "from") trFromLang else trToLang
            val candidates = if (trPickingSide == "to") translateLangs.filter { it.first != "auto" } else translateLangs
            for ((code, label) in candidates) {
                val sel = code == currentCode
                row.addView(TextView(this).apply {
                    text = label
                    textSize = 11.5f
                    paint.isFakeBoldText = sel
                    setTextColor(Color.parseColor(if (sel) theme.accentText else theme.keyText))
                    background = FluxPrefs.roundedBg(
                        this@FluxBoardImeService,
                        if (sel) theme.accent else theme.keyBg,
                        14f,
                        if (sel) null else theme.keyBorder
                    )
                    setPadding(dp(11), dp(5), dp(11), dp(5))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(5)
                    }
                    setOnClickListener {
                        feedback()
                        if (trPickingSide == "from") {
                            trFromLang = code
                            FluxPrefs.setTranslateFrom(this@FluxBoardImeService, code)
                            trDetectedLang = ""
                        } else {
                            trToLang = code
                            FluxPrefs.setTranslateTo(this@FluxBoardImeService, code)
                        }
                        trPickingSide = ""
                        trErrorMsg = ""
                        if (trBuffer.isNotEmpty()) {
                            triggerTranslate()
                        } else {
                            renderTranslatePanel(theme)
                        }
                    }
                })
            }
            hs.addView(row)
            bar.addView(hs)
        }

        // Google Translate live input bar
        val inputBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.accent, 1.5f)
            setPadding(dp(10), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) }
        }
        val gBadge = TextView(this).apply {
            text = "G"
            textSize = 11f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.accentText))
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 10f)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) }
        }
        val inputTv = TextView(this).apply {
            text = if (trBuffer.isEmpty()) "Type to translate (${trLangLabel(trFromLang)} → ${trLangLabel(trToLang)})..." else trBuffer.toString()
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            setTextColor(Color.parseColor(if (trBuffer.isEmpty()) theme.keySub else theme.keyText))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearTv = TextView(this).apply {
            text = if (trBuffer.isEmpty()) "" else "✕"
            textSize = 13.5f
            setTextColor(Color.parseColor(theme.keySub))
            setPadding(dp(8), 0, dp(4), 0)
            setOnClickListener {
                feedback()
                val ic = currentInputConnection
                if (trLastCommitted.isNotEmpty() && ic != null) ic.deleteSurroundingText(trLastCommitted.length, 0)
                trBuffer.clear()
                trPreviewText = ""
                trLastCommitted = ""
                trErrorMsg = ""
                trLoading = false
                renderTranslatePanel(theme)
            }
        }
        inputBox.addView(gBadge)
        inputBox.addView(inputTv)
        inputBox.addView(clearTv)
        bar.addView(inputBox)

        // Status / Live translation preview row
        if (trErrorMsg.isNotEmpty()) {
            bar.addView(TextView(this).apply {
                text = trErrorMsg
                textSize = 11.5f
                maxLines = 1
                setTextColor(Color.parseColor("#FF6B6B"))
                setPadding(dp(10), dp(3), dp(10), 0)
            })
        } else if (trPreviewText.isNotEmpty()) {
            bar.addView(TextView(this).apply {
                text = "→ $trPreviewText" + if (trLoading) "  …" else ""
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.parseColor(theme.accent))
                setPadding(dp(10), dp(3), dp(10), 0)
            })
        } else if (trLoading) {
            bar.addView(TextView(this).apply {
                text = "Translating..."
                textSize = 11.5f
                setTextColor(Color.parseColor(theme.keySub))
                setPadding(dp(10), dp(3), dp(10), 0)
            })
        }
        panelContainer.addView(bar)
    }

    private fun renderClipboardPanel(theme: FluxTheme) {
        syncClipboardFromSystem()
        val clips = FluxPrefs.getClipHistory(this)
        val hasFreshSs = cachedScreenshotUri != null && (System.currentTimeMillis() - cachedScreenshotTimeMs < 60_000L)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(6)) }
        if (hasFreshSs) {
            val ssUri = cachedScreenshotUri!!
            val ssRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.accent, 1.3f)
                setPadding(dp(10), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    feedback()
                    commitScreenshot(ssUri)
                    cachedScreenshotUri = null
                    cachedScreenshotTimeMs = 0L
                    cachedScreenshotThumb = null
                    activePanel = "none"
                    renderAll()
                }
            }
            val thumb = cachedScreenshotThumb
            if (thumb != null) {
                ssRow.addView(ImageView(this).apply {
                    setImageBitmap(thumb)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBorder, 10f)
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(10) }
                })
            }
            ssRow.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@FluxBoardImeService).apply {
                    text = "Screenshot"
                    textSize = 13.5f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(theme.keyText))
                })
                addView(TextView(this@FluxBoardImeService).apply {
                    text = "Recent screenshot · Tap to paste"
                    textSize = 11.5f
                    setTextColor(Color.parseColor(theme.keySub))
                })
            })
            col.addView(ssRow)
        }
        if (clips.isNotEmpty()) {
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), 0, dp(2), dp(6))
            }
            topRow.addView(TextView(this).apply {
                text = "Clipboard"
                textSize = 12f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.keySub))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            topRow.addView(TextView(this).apply {
                text = "Clear all"
                textSize = 11.5f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.accent))
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = FluxPrefs.softRoundedBg(this@FluxBoardImeService, FluxPrefs.withAlpha(theme.accent, 22), 12f)
                setOnClickListener {
                    feedback()
                    FluxPrefs.clearClips(this@FluxBoardImeService)
                    cachedRecentClipText = ""
                    cachedClipShownTime = 0L
                    renderClipboardPanel(theme)
                    renderTopStrip(theme)
                }
            })
            col.addView(topRow)
        }
        if (clips.isEmpty() && !hasFreshSs) {
            col.addView(TextView(this).apply {
                text = "Clipboard is empty"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keySub))
                setPadding(dp(12), dp(24), dp(12), dp(24))
            })
        } else {
            for (c in clips) {
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.keyBorder)
                    setPadding(dp(12), dp(8), dp(6), dp(8))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
                }
                itemRow.addView(TextView(this).apply {
                    text = c
                    textSize = 13f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Color.parseColor(theme.keyText))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                    setOnClickListener {
                        feedback()
                        currentInputConnection?.commitText(c, 1)
                        activePanel = "none"
                        renderAll()
                    }
                })
                itemRow.addView(ImageView(this).apply {
                    setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "trash", Color.parseColor(theme.keySub)))
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                    setOnClickListener {
                        feedback()
                        FluxPrefs.removeClip(this@FluxBoardImeService, c)
                        if (cachedRecentClipText == c.trim()) {
                            cachedRecentClipText = ""
                            cachedClipShownTime = 0L
                        }
                        renderClipboardPanel(theme)
                        renderTopStrip(theme)
                    }
                })
                col.addView(itemRow)
            }
        }
        scroll.addView(col)
        panelContainer.addView(scroll)
    }

    private fun renderNumpadPanel(theme: FluxTheme) {
        val borders = FluxPrefs.hasKeyBorders(this)
        val shadow = FluxPrefs.hasKeyShadow(this)
        val radius = FluxPrefs.getKeyRadiusDp(this)
        val scale = FluxPrefs.getKeySizePct(this) / 100f
        val tf = FluxPrefs.getTypefaceForLang(this, false)
        val digitH = dp((50f * scale).toInt()).coerceIn(dp(42), dp(64))
        val rowGap = dp(4)
        val totalUpperH = digitH * 3 + rowGap * 2
        val isCopper = theme.id == "copper-leather"

        fun makeNpKey(label: String, bg: String, fg: String, heightPx: Int, weight: Float, tSize: Float, bold: Boolean = false, onTap: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = tSize
                typeface = tf
                paint.isFakeBoldText = bold
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                background = if (borders) FluxPrefs.keycapBg(
                    this@FluxBoardImeService,
                    bg,
                    radius,
                    if (isCopper) theme.keyBorder else if (bg.equals(theme.keyBg, true)) theme.keyBorder else bg,
                    FluxPrefs.shadowForBg(theme, bg),
                    shadow,
                    if (isCopper) 1.3f else 0.9f
                ) else null
                layoutParams = LinearLayout.LayoutParams(
                    if (weight > 0f) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                    heightPx,
                    weight
                )
                setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.setTag(0x7F010002, v.background)
                            v.background = if (borders) FluxPrefs.keycapBg(this@FluxBoardImeService, theme.accent, radius, theme.accent, FluxPrefs.shadowForBg(theme, theme.accent), shadow, 0.9f)
                            else FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, radius)
                            setTextColor(Color.parseColor(theme.accentText))
                            v.animate().scaleX(0.955f).scaleY(0.955f).setDuration(28).start()
                            feedback()
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                            v.background = if (borders) (v.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                            setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                            v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                            onTap()
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            v.background = if (borders) (v.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                            setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                            v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                            true
                        }
                        else -> false
                    }
                }
            }
        }

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(6), dp(3), dp(6))
        }

        val upper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, totalUpperH).apply { bottomMargin = rowGap }
        }

        val leftRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f)
        }
        val leftOps = listOf("+", "-", "*", "/")
        for ((oi, op) in leftOps.withIndex()) {
            val k = makeNpKey(op, theme.specialBg, theme.specialText, 0, 1f, 18f, true) {
                currentInputConnection?.commitText(op, 1)
            }
            (k.layoutParams as LinearLayout.LayoutParams).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                if (oi < leftOps.lastIndex) bottomMargin = dp(2)
            }
            leftRail.addView(k)
        }
        upper.addView(leftRail)

        val digitGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3.85f).apply {
                marginStart = dp(2); marginEnd = dp(2)
            }
        }
        val dRows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
        for ((ri, r) in dRows.withIndex()) {
            val dr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    if (ri < 2) bottomMargin = rowGap
                }
            }
            for (d in r) {
                dr.addView(makeNpKey(d, theme.keyBg, theme.keyText, ViewGroup.LayoutParams.MATCH_PARENT, 1f, 22f, true) {
                    currentInputConnection?.commitText(d, 1)
                })
            }
            digitGrid.addView(dr)
        }
        upper.addView(digitGrid)

        val rightRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.95f)
        }
        val pctKey = makeNpKey("%", theme.specialBg, theme.specialText, 0, 1f, 16f, false) {
            currentInputConnection?.commitText("%", 1)
        }.apply { (layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.MATCH_PARENT; bottomMargin = rowGap } }
        val spKey = makeNpKey("␣", theme.specialBg, theme.specialText, 0, 1f, 18f, false) {
            currentInputConnection?.commitText(" ", 1)
        }.apply { (layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.MATCH_PARENT; bottomMargin = rowGap } }
        val delKey = makeNpKey("⌫", theme.accent, theme.accentText, 0, 1f, 18f, false) {
            performBackspace()
        }.apply { (layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.MATCH_PARENT } }
        rightRail.addView(pctKey)
        rightRail.addView(spKey)
        rightRail.addView(delKey)
        upper.addView(rightRail)
        wrap.addView(upper)

        val botRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, digitH)
        }
        botRow.addView(makeNpKey("ABC", theme.specialBg, theme.specialText, ViewGroup.LayoutParams.MATCH_PARENT, 0.95f, 12.5f, true) {
            activePanel = "none"; isSymbols = false; renderAll()
        })
        botRow.addView(makeNpKey(",", theme.specialBg, theme.specialText, ViewGroup.LayoutParams.MATCH_PARENT, 0.65f, 20f, false) {
            currentInputConnection?.commitText(",", 1)
        })
        botRow.addView(makeNpKey("!?#", theme.specialBg, theme.specialText, ViewGroup.LayoutParams.MATCH_PARENT, 0.85f, 12.5f, true) {
            activePanel = "none"; isSymbols = true; symbolPage = 1; renderAll()
        })
        botRow.addView(makeNpKey("0", theme.keyBg, theme.keyText, ViewGroup.LayoutParams.MATCH_PARENT, 1.55f, 22f, true) {
            currentInputConnection?.commitText("0", 1)
        })
        botRow.addView(makeNpKey("=", theme.specialBg, theme.specialText, ViewGroup.LayoutParams.MATCH_PARENT, 0.7f, 19f, false) {
            currentInputConnection?.commitText("=", 1)
        })
        botRow.addView(makeNpKey(".", theme.specialBg, theme.specialText, ViewGroup.LayoutParams.MATCH_PARENT, 0.65f, 22f, true) {
            currentInputConnection?.commitText(".", 1)
        })
        botRow.addView(makeNpKey("↵", theme.accent, theme.accentText, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f, 18f, false) {
            handleKey("ENTER")
        })
        wrap.addView(botRow)
        panelContainer.addView(wrap)
    }

    private fun renderTextEditPanel(theme: FluxTheme) {
        val grid = GridLayout(this).apply { columnCount = 4; setPadding(dp(6), dp(8), dp(6), dp(8)) }
        val btns = listOf(
            "←" to { sendNav(KeyEvent.KEYCODE_DPAD_LEFT) },
            "↑" to { sendNav(KeyEvent.KEYCODE_DPAD_UP) },
            "↓" to { sendNav(KeyEvent.KEYCODE_DPAD_DOWN) },
            "→" to { sendNav(KeyEvent.KEYCODE_DPAD_RIGHT) },
            "All" to { currentInputConnection?.performContextMenuAction(android.R.id.selectAll) },
            "Copy" to { currentInputConnection?.performContextMenuAction(android.R.id.copy) },
            "Cut" to { currentInputConnection?.performContextMenuAction(android.R.id.cut) },
            "Paste" to { currentInputConnection?.performContextMenuAction(android.R.id.paste) },
            "Home" to { sendNav(KeyEvent.KEYCODE_MOVE_HOME) },
            "End" to { sendNav(KeyEvent.KEYCODE_MOVE_END) },
            "Del" to { performBackspace() },
            "Keys" to { activePanel = "none"; renderAll() }
        )
        for ((lbl, fn) in btns) {
            grid.addView(TextView(this).apply {
                text = lbl
                textSize = 14f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.keyText))
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 14f, theme.keyBorder)
                setPadding(dp(6), dp(14), dp(6), dp(14))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                setOnClickListener { feedback(); fn() }
            })
        }
        panelContainer.addView(grid)
    }

    private fun renderLanguagePanel(theme: FluxTheme) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 24f, theme.keyBorder)
            setPadding(dp(16), dp(14), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(10), dp(6), dp(10), dp(8))
            }
        }

        wrap.addView(TextView(this).apply {
            text = "Change keyboard"
            textSize = 18f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.keyText))
            setPadding(0, 0, 0, dp(12))
        })

        val langs = FluxPrefs.getEnabledVariants(this)
        for (code in langs) {
            val active = activeLang == code
            val title = when (code) {
                "avro", "probhat", "jatiyo" -> "বাংলা (বাংলাদেশ)"
                "en_uk" -> "English (UK)"
                else -> "English (US)"
            }
            val sub = when (code) {
                "avro" -> "abc → বাংলা (Avro)"
                "probhat" -> "প্রভাত (Probhat)"
                "jatiyo" -> "জাতীয় (Jatiyo)"
                else -> "QWERTY"
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (active) FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 22f) else null
                setPadding(dp(16), dp(11), dp(16), dp(11))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
                setOnClickListener {
                    feedback()
                    flushAvro()
                    activeLang = code
                    FluxPrefs.setActiveLang(this@FluxBoardImeService, code)
                    activePanel = "none"
                    renderAll()
                }
            }
            row.addView(TextView(this).apply {
                text = if (active) "✓" else ""
                textSize = 16f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (active) theme.accentText else theme.keyText))
                layoutParams = LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
            })
            val tc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            tc.addView(TextView(this).apply { text = title; textSize = 14.5f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(if (active) theme.accentText else theme.keyText)) })
            tc.addView(TextView(this).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(if (active) theme.accentText else theme.keySub)) })
            row.addView(tc)
            wrap.addView(row)
        }

        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(10), dp(4), dp(2))
        }
        foot.addView(TextView(this).apply {
            text = "Other keyboards"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.keySub))
            setOnClickListener {
                activePanel = "none"
                renderAll()
                try {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.showInputMethodPicker()
                } catch (_: Throwable) {}
            }
        })
        foot.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        foot.addView(TextView(this).apply {
            text = "Language settings"
            textSize = 13f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setOnClickListener {
                startActivity(Intent(this@FluxBoardImeService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("open_tab", "langs")
                })
            }
        })
        wrap.addView(foot)
        panelContainer.addView(wrap)
    }

    private fun renderKeys(theme: FluxTheme) {
        rowsContainer.removeAllViews()
        if (activePanel in listOf("tools", "emoji", "sticker", "clipboard", "textedit", "numpad", "langs")) return

        val scale = FluxPrefs.getKeySizePct(this) / 100f
        val keyHeight = dp((49f * scale).toInt())
        val radius = FluxPrefs.getKeyRadiusDp(this)
        val borders = FluxPrefs.hasKeyBorders(this)
        val shadow = FluxPrefs.hasKeyShadow(this)
        val tf = FluxPrefs.getTypefaceForLang(this, activeLang in listOf("avro", "probhat", "jatiyo"))
        val gap = dp(2)

        if ((FluxPrefs.showNumberRow(this) || (isPasswordField && FluxPrefs.showNumRowPw(this))) && !isSymbols) {
            val numRow = makeRow(dp(4))
            val isBnLang = activeLang in listOf("avro", "probhat", "jatiyo")
            val numDigits = if (isBnLang) listOf("১","২","৩","৪","৫","৬","৭","৮","৯","০") else listOf("1","2","3","4","5","6","7","8","9","0")
            for ((ni, n) in numDigits.withIndex()) {
                val enDigit = listOf("1","2","3","4","5","6","7","8","9","0")[ni]
                val pal = theme.perKey[enDigit] ?: theme.perKey[n]
                val bg = pal?.first ?: theme.keyBg
                val fg = pal?.second ?: theme.keyText
                val btn = TextView(this).apply {
                    text = n
                    textSize = 14f
                    typeface = tf
                    gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                    background = if (borders) FluxPrefs.roundedBg(this@FluxBoardImeService, bg, radius, theme.keyBorder) else null
                    elevation = if (borders && shadow) dp(2).toFloat() else 0f
                    layoutParams = LinearLayout.LayoutParams(0, dp((31f * scale).toInt()), 1f).apply { setMargins(gap, 0, gap, 0) }
                    setOnClickListener { feedback(); showKeyPopup(this, n, theme); handleKey(n) }
                }
                numRow.addView(btn)
            }
            rowsContainer.addView(numRow)
        }

        val bnSymbolRows = listOf(
            listOf("১", "২", "৩", "৪", "৫", "৬", "৭", "৮", "৯", "০"),
            symbolRows[1],
            symbolRows[2]
        )
        val isBnNow = activeLang in listOf("avro", "probhat", "jatiyo")
        val baseRows = when {
            isSymbols && symbolPage == 2 -> symbolRows2
            isSymbols -> if (isBnNow) bnSymbolRows else symbolRows
            activeLang == "probhat" -> probhatRows
            activeLang == "jatiyo" -> jatiyoRows
            else -> enRows
        }

        for ((rIdx, keys) in baseRows.withIndex()) {
            val row = makeRow(dp(5))
            if (rIdx == 1 && !isSymbols) { val sp = dp(14); row.setPadding(sp, 0, sp, 0) }
            for ((cIdx, k) in keys.withIndex()) {
                val weight = if (k == "SHIFT" || k == "DEL" || k == "SYM1" || k == "SYM2") 1.45f else 1f
                val isSpecial = k == "SHIFT" || k == "DEL" || k == "SYM1" || k == "SYM2"
                val posKey = if (!isSymbols) enRows.getOrNull(rIdx)?.getOrNull(cIdx) else symbolRows.getOrNull(rIdx)?.getOrNull(cIdx)
                val pal = theme.perKey[k.lowercase()] ?: posKey?.let { theme.perKey[it.lowercase()] }
                val isCopperRing = theme.id == "copper-leather"
                val bgHex = when {
                    k == "DEL" -> theme.accent
                    k == "SHIFT" && (isShifted || isCapsLock) -> theme.accent
                    isSpecial -> theme.specialBg
                    pal != null -> pal.first
                    else -> theme.keyBg
                }
                val fgHex = when {
                    k == "DEL" -> theme.accentText
                    k == "SHIFT" && (isShifted || isCapsLock) -> theme.accentText
                    isSpecial -> theme.specialText
                    pal != null -> pal.second
                    else -> theme.keyText
                }
                val label = when (k) {
                    "SHIFT" -> if (isCapsLock) "⇪" else if (isShifted) "⬆" else "⇧"
                    "DEL" -> "⌫"
                    "SYM2" -> "=\\<"
                    "SYM1" -> "?123"
                    else -> if (!isSymbols && activeLang in listOf("en", "en_uk", "avro") && (isShifted || isCapsLock)) k.uppercase() else k
                }
                val btn = TextView(this).apply {
                    text = label
                    textSize = if (k == "SYM1" || k == "SYM2") 12.5f else if (isSpecial) (if (FluxPrefs.isLargeKeyText(this@FluxBoardImeService)) 18f else 16f) else (if (FluxPrefs.isLargeKeyText(this@FluxBoardImeService)) 22f else 18.5f)
                    typeface = tf
                    gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex))
                    background = if (borders) FluxPrefs.keycapBg(
                        this@FluxBoardImeService,
                        bgHex,
                        radius,
                        if (isCopperRing) theme.keyBorder else if (isSpecial || !bgHex.equals(theme.keyBg, true)) bgHex else theme.keyBorder,
                        FluxPrefs.shadowForBg(theme, bgHex),
                        shadow,
                        if (isCopperRing) 1.3f else 0.9f
                    ) else null
                    elevation = if (borders && shadow) dp(2).toFloat() else 0f
                    layoutParams = LinearLayout.LayoutParams(0, keyHeight, weight).apply { setMargins(0, 0, 0, 0) }
                    if (k == "DEL") {
                        setOnTouchListener { v, ev ->
                            when (ev.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                    delDownX = ev.rawX
                                    delLastStepX = ev.rawX
                                    delSelecting = false
                                    delAnchorAbs = -1
                                    delSelStartAbs = -1
                                    delHasTextSnapshot = ""
                                    delTextStartOffset = 0
                                    feedback()
                                    performBackspace()
                                    delRepeating = true
                                    handler.postDelayed(delRunnable, FluxPrefs.getLpDurationMs(this@FluxBoardImeService).toLong().coerceIn(220L, 600L))
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val dx = delDownX - ev.rawX
                                    if (!delSelecting && dx > dp(16)) {
                                        // Enter Gboard-style word-selection mode on ALL keyboards (EN, Avro, Probhat, Jatiyo, Symbols)!
                                        delRepeating = false
                                        handler.removeCallbacks(delRunnable)
                                        if (activeLang == "avro" && avroBuffer.isNotEmpty()) {
                                            flushAvro()
                                        }
                                        val ic = currentInputConnection
                                        if (ic != null) {
                                            val et = try {
                                                ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                                            } catch (_: Throwable) { null }
                                            if (et != null && et.text != null) {
                                                delSelecting = true
                                                delHasTextSnapshot = et.text.toString()
                                                delTextStartOffset = et.startOffset
                                                delAnchorAbs = (et.startOffset + et.selectionEnd).coerceIn(0, et.startOffset + delHasTextSnapshot.length)
                                                delSelStartAbs = delAnchorAbs
                                                delLastStepX = ev.rawX
                                                val localAnchor = (delAnchorAbs - delTextStartOffset).coerceIn(0, delHasTextSnapshot.length)
                                                val prev = findPrevWordStart(delHasTextSnapshot, localAnchor)
                                                delSelStartAbs = delTextStartOffset + prev
                                                try { ic.setSelection(delSelStartAbs, delAnchorAbs) } catch (_: Throwable) {}
                                                cursorTickHaptic()
                                            }
                                        }
                                    } else if (delSelecting) {
                                        val ic = currentInputConnection
                                        val stepPx = dp(20).toFloat()
                                        val delta = delLastStepX - ev.rawX
                                        if (ic != null && kotlin.math.abs(delta) >= stepPx) {
                                            val localAnchor = (delAnchorAbs - delTextStartOffset).coerceIn(0, delHasTextSnapshot.length)
                                            val curLocal = (delSelStartAbs - delTextStartOffset).coerceIn(0, localAnchor)
                                            val nextLocal = if (delta > 0) {
                                                findPrevWordStart(delHasTextSnapshot, curLocal)
                                            } else {
                                                findNextWordStart(delHasTextSnapshot, curLocal, localAnchor)
                                            }
                                            if (nextLocal != curLocal) {
                                                delSelStartAbs = delTextStartOffset + nextLocal
                                                delLastStepX = ev.rawX
                                                try { ic.setSelection(delSelStartAbs, delAnchorAbs) } catch (_: Throwable) {}
                                                cursorTickHaptic()
                                            } else {
                                                delLastStepX = ev.rawX
                                            }
                                        }
                                    }
                                    true
                                }
                                MotionEvent.ACTION_UP -> {
                                    delRepeating = false
                                    handler.removeCallbacks(delRunnable)
                                    if (delSelecting) {
                                        val ic = currentInputConnection
                                        if (ic != null && delSelStartAbs >= 0 && delSelStartAbs < delAnchorAbs) {
                                            try {
                                                val sLocal = (delSelStartAbs - delTextStartOffset).coerceIn(0, delHasTextSnapshot.length)
                                                val eLocal = (delAnchorAbs - delTextStartOffset).coerceIn(sLocal, delHasTextSnapshot.length)
                                                val removed = delHasTextSnapshot.substring(sLocal, eLocal)
                                                ic.setSelection(delSelStartAbs, delAnchorAbs)
                                                ic.commitText("", 1)
                                                if (removed.isNotEmpty()) {
                                                    lastDeletedForUndo = removed
                                                }
                                            } catch (_: Throwable) {}
                                            feedback()
                                            renderTopStrip(cachedTheme)
                                        }
                                        delSelecting = false
                                        delAnchorAbs = -1
                                        delSelStartAbs = -1
                                        delHasTextSnapshot = ""
                                    }
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                                    true
                                }
                                MotionEvent.ACTION_CANCEL -> {
                                    delRepeating = false
                                    handler.removeCallbacks(delRunnable)
                                    if (delSelecting) {
                                        val ic = currentInputConnection
                                        if (ic != null && delAnchorAbs >= 0) {
                                            try { ic.setSelection(delAnchorAbs, delAnchorAbs) } catch (_: Throwable) {}
                                        }
                                        delSelecting = false
                                        delAnchorAbs = -1
                                        delSelStartAbs = -1
                                        delHasTextSnapshot = ""
                                    }
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                                    true
                                }
                                else -> false
                            }
                        }
                    } else {
                        val hintSym = if (!isSymbols && activeLang in listOf("en", "en_uk", "avro")) keySymbolHints[k.lowercase()] else null
                        if (hintSym != null) {
                            var startY = 0f
                            var triggered = false
                            var accentOpened = false
                            var accPop: PopupWindow? = null
                            val accItems = mutableListOf<Pair<TextView, String>>()
                            var accIdx = -1
                            val accList = if (!isSymbols && activeLang in listOf("en", "en_uk")) accentMap[k.lowercase()] else null

                            fun setAccHighlight(newIdx: Int) {
                                if (newIdx == accIdx) return
                                if (accIdx in accItems.indices) {
                                    val (pv, _) = accItems[accIdx]
                                    pv.background = null
                                    pv.setTextColor(Color.parseColor(theme.keyText))
                                    pv.paint.isFakeBoldText = false
                                }
                                accIdx = newIdx
                                if (accIdx in accItems.indices) {
                                    val (nv, _) = accItems[accIdx]
                                    nv.background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
                                    nv.setTextColor(Color.parseColor(theme.accentText))
                                    nv.paint.isFakeBoldText = true
                                    cursorTickHaptic()
                                }
                            }

                            val lpHold = Runnable {
                                if (!triggered) {
                                    if (FluxPrefs.isAccentsOn(this@FluxBoardImeService) && accList != null) {
                                        triggered = true
                                        accentOpened = true
                                        this.parent?.requestDisallowInterceptTouchEvent(true)
                                        dismissKeyPopup()
                                        accItems.clear()
                                        accIdx = -1
                                        val row = LinearLayout(this@FluxBoardImeService).apply {
                                            orientation = LinearLayout.HORIZONTAL
                                            gravity = Gravity.CENTER
                                            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 24f, theme.keyBorder)
                                            setPadding(dp(8), dp(6), dp(8), dp(6))
                                            elevation = dp(10).toFloat()
                                        }
                                        val upper = isShifted || isCapsLock
                                        for (ch in accList) {
                                            val disp = if (upper) ch.uppercase() else ch
                                            val tv = TextView(this@FluxBoardImeService).apply {
                                                text = disp
                                                textSize = 17f
                                                gravity = Gravity.CENTER
                                                setTextColor(Color.parseColor(theme.keyText))
                                                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(dp(2), 0, dp(2), 0) }
                                            }
                                            accItems.add(tv to disp)
                                            row.addView(tv)
                                        }
                                        val p = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
                                            isTouchable = false
                                            isOutsideTouchable = false
                                        }
                                        accPop = p
                                        try {
                                            val estW = accList.size * dp(40) + dp(16)
                                            p.showAsDropDown(this, (this.width - estW) / 2, -(this.height + dp(56)))
                                            keyPopup = p
                                            setAccHighlight(0)
                                        } catch (_: Throwable) {}
                                    } else if (FluxPrefs.isTouchHoldSym(this@FluxBoardImeService)) {
                                        triggered = true
                                        feedback()
                                        showKeyPopup(this, hintSym, theme)
                                        handleKey(hintSym)
                                    }
                                }
                            }
                            setOnTouchListener { v, ev ->
                                when (ev.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> {
                                        startY = ev.rawY
                                        triggered = false
                                        accentOpened = false
                                        val origBg = v.background
                                        v.setTag(0x7F010001, origBg)
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.setTag(0x7F010002, target.background)
                                        target.background = if (borders) {
                                            FluxPrefs.keycapBg(this@FluxBoardImeService, theme.accent, radius, theme.accent, FluxPrefs.shadowForBg(theme, theme.accent), shadow, 0.9f)
                                        } else {
                                            FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, radius)
                                        }
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(Color.parseColor(theme.accentText))
                                        }
                                        this.setTextColor(Color.parseColor(theme.accentText))
                                        v.animate().scaleX(0.955f).scaleY(0.955f).translationY(dp(1).toFloat()).setDuration(28).start()
                                        feedback()
                                        showKeyPopup(this, label, theme)
                                        if (FluxPrefs.isTouchHoldSym(this@FluxBoardImeService) || (FluxPrefs.isAccentsOn(this@FluxBoardImeService) && accList != null)) {
                                            handler.postDelayed(lpHold, FluxPrefs.getLpDurationMs(this@FluxBoardImeService).toLong().coerceIn(220L, 650L))
                                        }
                                        true
                                    }
                                    MotionEvent.ACTION_MOVE -> {
                                        if (accentOpened && accItems.isNotEmpty()) {
                                            val rx = ev.rawX
                                            val ry = ev.rawY
                                            val loc = IntArray(2)
                                            var bestIdx = -1
                                            var bestDist = Float.MAX_VALUE
                                            for ((idx, pair) in accItems.withIndex()) {
                                                val tv = pair.first
                                                tv.getLocationOnScreen(loc)
                                                val pad = dp(6)
                                                if (rx >= loc[0] - pad && rx <= loc[0] + tv.width + pad &&
                                                    ry >= loc[1] - pad && ry <= loc[1] + tv.height + pad) {
                                                    bestIdx = idx
                                                    break
                                                }
                                                val cx = loc[0] + tv.width / 2f
                                                val cy = loc[1] + tv.height / 2f
                                                val d = Math.hypot((rx - cx).toDouble(), (ry - cy).toDouble()).toFloat()
                                                if (d < bestDist) { bestDist = d; bestIdx = idx }
                                            }
                                            if (bestIdx >= 0) setAccHighlight(bestIdx)
                                            return@setOnTouchListener true
                                        }
                                        if (!triggered && FluxPrefs.isFlickSym(this@FluxBoardImeService)) {
                                            val sensDp = when (FluxPrefs.getFlickSens(this@FluxBoardImeService)) {
                                                "low" -> 48
                                                "high" -> 20
                                                else -> 32
                                            }
                                            if (ev.rawY - startY > dp(sensDp)) {
                                                handler.removeCallbacks(lpHold)
                                                triggered = true
                                                feedback()
                                                showKeyPopup(this, hintSym, theme)
                                                handleKey(hintSym)
                                            }
                                        }
                                        true
                                    }
                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                        handler.removeCallbacks(lpHold)
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.background = if (borders) (target.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                                        val restoreCol = if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex)
                                        this.setTextColor(restoreCol)
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(restoreCol)
                                        }
                                        v.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(45).start()
                                        v.parent?.requestDisallowInterceptTouchEvent(false)
                                        if (accentOpened) {
                                            val chosen = accItems.getOrNull(accIdx)?.second
                                            try { accPop?.dismiss() } catch (_: Throwable) {}
                                            accPop = null
                                            accentOpened = false
                                            if (chosen != null) {
                                                feedback()
                                                flushAvro()
                                                lastDeletedForUndo = ""; currentInputConnection?.commitText(chosen, 1)
                                                currentWord.append(chosen)
                                                if (isShifted && !isCapsLock) { isShifted = false; renderKeys(FluxPrefs.getTheme(this@FluxBoardImeService)) }
                                            }
                                        } else if (!triggered) {
                                            handleKey(k)
                                        }
                                        true
                                    }
                                    MotionEvent.ACTION_CANCEL -> {
                                        handler.removeCallbacks(lpHold)
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.background = if (borders) (target.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                                        val restoreCol = if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex)
                                        this.setTextColor(restoreCol)
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(restoreCol)
                                        }
                                        v.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(45).start()
                                        v.parent?.requestDisallowInterceptTouchEvent(false)
                                        if (accentOpened) {
                                            try { accPop?.dismiss() } catch (_: Throwable) {}
                                            accPop = null
                                            accentOpened = false
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        } else {
                            setOnTouchListener { v, ev ->
                                when (ev.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> {
                                        v.setTag(0x7F010001, v.background)
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.setTag(0x7F010002, target.background)
                                        target.background = if (borders) {
                                            FluxPrefs.keycapBg(this@FluxBoardImeService, theme.accent, radius, theme.accent, FluxPrefs.shadowForBg(theme, theme.accent), shadow, 0.9f)
                                        } else {
                                            FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, radius)
                                        }
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(Color.parseColor(theme.accentText))
                                        }
                                        this.setTextColor(Color.parseColor(theme.accentText))
                                        v.animate().scaleX(0.955f).scaleY(0.955f).translationY(dp(1).toFloat()).setDuration(28).start()
                                        feedback()
                                        if (!isSpecial) showKeyPopup(this, label, theme)
                                        true
                                    }
                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.background = if (borders) (target.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                                        val restoreCol = if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex)
                                        this.setTextColor(restoreCol)
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(restoreCol)
                                        }
                                        v.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(45).start()
                                        handleKey(k)
                                        true
                                    }
                                    MotionEvent.ACTION_CANCEL -> {
                                        val target = if (v.parent is android.widget.FrameLayout) v.parent as View else v
                                        target.background = if (borders) (target.getTag(0x7F010002) as? android.graphics.drawable.Drawable) else null
                                        val restoreCol = if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex)
                                        this.setTextColor(restoreCol)
                                        (target as? android.widget.FrameLayout)?.getChildAt(1)?.let { h ->
                                            (h as? TextView)?.setTextColor(restoreCol)
                                        }
                                        v.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(45).start()
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                    }
                }
                val showHint = !isSpecial && !isSymbols && activeLang in listOf("en", "en_uk", "avro") && FluxPrefs.showLpSymbols(this)
                val symHint = if (showHint) keySymbolHints[k.lowercase()] else null
                if (symHint != null) {
                    val wrap = android.widget.FrameLayout(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, keyHeight, weight).apply { setMargins(0, 0, 0, 0) }
                        background = btn.background
                        elevation = btn.elevation
                    }
                    btn.background = null
                    btn.elevation = 0f
                    btn.layoutParams = android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    val hintTv = TextView(this).apply {
                        text = symHint
                        textSize = 9f
                        paint.isFakeBoldText = true
                        alpha = 0.72f
                        setTextColor(if (borders) Color.parseColor(fgHex) else FluxPrefs.borderlessTextColor(theme, bgHex))
                        layoutParams = android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.END
                        ).apply { topMargin = dp(2); rightMargin = dp(4) }
                    }
                    wrap.addView(btn)
                    wrap.addView(hintTv)
                    row.addView(wrap)
                } else {
                    row.addView(btn)
                }
            }
            rowsContainer.addView(row)
        }

        val bot = makeRow(dp(5))
        val useGlobe = FluxPrefs.showGlobeKey(this)

        fun addBottom(label: String, weight: Float, bg: String, fg: String, onClick: () -> Unit, onLong: (() -> Unit)? = null): TextView {
            val tv = TextView(this).apply {
                text = label
                textSize = if (label.length > 2) 13f else 16f
                typeface = tf
                gravity = Gravity.CENTER
                setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                val isCopper = theme.id == "copper-leather"
                background = if (borders) FluxPrefs.keycapBg(
                    this@FluxBoardImeService,
                    bg,
                    radius,
                    if (isCopper) theme.keyBorder else bg,
                    FluxPrefs.shadowForBg(theme, bg),
                    shadow,
                    if (isCopper) 1.3f else 0.9f
                ) else null
                elevation = if (borders && shadow) dp(2).toFloat() else 0f
                layoutParams = LinearLayout.LayoutParams(0, keyHeight, weight).apply { setMargins(0, 0, 0, 0) }
                setOnClickListener { feedback(); onClick() }
                if (onLong != null) setOnLongClickListener { feedback(); onLong(); true }
            }
            bot.addView(tv)
            return tv
        }

        val symToggleLbl = if (isSymbols) (if (isBnNow) "অকখ" else "ABC") else (if (isBnNow) "?১২৩" else "?123")
        addBottom(symToggleLbl, 1.35f, theme.specialBg, theme.specialText, {
            flushAvro(); isSymbols = !isSymbols; symbolPage = 1; symbolTypedInSymMode = false; renderAll()
        })
        if (isSymbols) {
            val leftSymChar = if (symbolPage == 2) "<" else ","
            val rightSymChar = if (symbolPage == 2) ">" else "."
            addBottom(leftSymChar, 0.9f, theme.specialBg, theme.specialText, { handleKey(leftSymChar) })
            val numpadBtn = addBottom("12\n34", 0.95f, theme.specialBg, theme.specialText, {
                flushAvro(); activePanel = "numpad"; renderAll()
            })
            numpadBtn.textSize = 11f
            numpadBtn.setLineSpacing(0f, 0.85f)
            numpadBtn.includeFontPadding = false
            val symSpace = TextView(this).apply {
                text = FluxPrefs.langLabel(activeLang)
                textSize = 13f
                typeface = tf
                gravity = Gravity.CENTER
                setTextColor(if (borders) Color.parseColor(theme.spaceText) else FluxPrefs.borderlessTextColor(theme, theme.spaceBg))
                background = if (borders) FluxPrefs.keycapBg(
                    this@FluxBoardImeService,
                    theme.spaceBg,
                    radius,
                    if (theme.id == "copper-leather") theme.keyBorder else theme.spaceBg,
                    FluxPrefs.shadowForBg(theme, theme.spaceBg),
                    shadow,
                    if (theme.id == "copper-leather") 1.3f else 0.9f
                ) else null
                elevation = if (borders && shadow) dp(2).toFloat() else 0f
                layoutParams = LinearLayout.LayoutParams(0, keyHeight, 3.4f).apply { setMargins(0, 0, 0, 0) }
                setOnClickListener { feedback(); handleKey("SPACE") }
            }
            bot.addView(symSpace)
            addBottom(rightSymChar, 0.9f, theme.specialBg, theme.specialText, { handleKey(rightSymChar) })
            addBottom("↵", 1.35f, theme.accent, theme.accentText, { handleKey("ENTER") })
            rowsContainer.addView(bot)
            return
        }
        val leftBtn = ImageView(this).apply {
            setImageDrawable(FluxIcons.get(
                this@FluxBoardImeService,
                if (useGlobe) "globe" else "emoji",
                if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg)
            ))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = if (borders) FluxPrefs.keycapBg(
                this@FluxBoardImeService,
                theme.specialBg,
                radius,
                if (theme.id == "copper-leather") theme.keyBorder else theme.specialBg,
                FluxPrefs.shadowForBg(theme, theme.specialBg),
                shadow,
                if (theme.id == "copper-leather") 1.3f else 0.9f
            ) else null
            elevation = if (borders && shadow) dp(2).toFloat() else 0f
            layoutParams = LinearLayout.LayoutParams(0, keyHeight, 1.0f).apply { setMargins(0, 0, 0, 0) }
            setOnClickListener {
                feedback(); flushAvro()
                if (useGlobe) {
                    val order = FluxPrefs.getEnabledLangs(this@FluxBoardImeService)
                    activeLang = order[(order.indexOf(activeLang) + 1) % order.size]
                    FluxPrefs.setActiveLang(this@FluxBoardImeService, activeLang)
                    renderAll()
                } else {
                    activePanel = if (activePanel == "emoji") "none" else "emoji"
                    renderAll()
                }
            }
            setOnLongClickListener { feedback(); activePanel = if (useGlobe) "langs" else "emoji"; renderAll(); true }
        }
        bot.addView(leftBtn)
        val commaChar = ","
        val commaView: View = if (useGlobe) {
            val isCopper = theme.id == "copper-leather"
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (borders) FluxPrefs.keycapBg(
                    this@FluxBoardImeService,
                    theme.specialBg,
                    radius,
                    if (isCopper) theme.keyBorder else theme.specialBg,
                    FluxPrefs.shadowForBg(theme, theme.specialBg),
                    shadow,
                    if (isCopper) 1.3f else 0.9f
                ) else null
                elevation = if (borders && shadow) dp(2).toFloat() else 0f
                layoutParams = LinearLayout.LayoutParams(0, keyHeight, 0.9f).apply { setMargins(0, 0, 0, 0) }
                addView(TextView(this@FluxBoardImeService).apply {
                    text = commaChar
                    textSize = 20f
                    paint.isFakeBoldText = true
                    includeFontPadding = false
                    gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
                    setPadding(0, 0, 0, dp(1))
                })
                addView(ImageView(this@FluxBoardImeService).apply {
                    setImageDrawable(FluxIcons.get(this@FluxBoardImeService, "emoji", if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg)))
                    alpha = 0.72f
                    layoutParams = LinearLayout.LayoutParams(dp(11), dp(11)).apply { bottomMargin = dp(2) }
                })
                bot.addView(this)
            }
        } else {
            val cv = addBottom(commaChar, 0.9f, theme.specialBg, theme.specialText, { handleKey(commaChar) })
            cv.textSize = 24f
            cv.paint.isFakeBoldText = true
            cv.includeFontPadding = false
            cv.setPadding(0, 0, 0, dp(4))
            cv
        }
        attachCommaDragPopup(commaView, commaChar, theme)

        // Spacebar: tap = space, hold 260ms + slide = cursor control, hold 680ms without moving = language popup
        val spaceTv = TextView(this).apply {
            text = FluxPrefs.langLabel(activeLang)
            textSize = 13f
            typeface = tf
            gravity = Gravity.CENTER
            setTextColor(if (borders) Color.parseColor(theme.spaceText) else FluxPrefs.borderlessTextColor(theme, theme.spaceBg))
            background = if (borders) FluxPrefs.keycapBg(
                this@FluxBoardImeService,
                theme.spaceBg,
                radius,
                if (theme.id == "copper-leather") theme.keyBorder else theme.spaceBg,
                FluxPrefs.shadowForBg(theme, theme.spaceBg),
                shadow,
                if (theme.id == "copper-leather") 1.3f else 0.9f
            ) else null
            elevation = if (borders && shadow) dp(2).toFloat() else 0f
            layoutParams = LinearLayout.LayoutParams(0, keyHeight, 3.4f).apply { setMargins(0, 0, 0, 0) }
            setOnTouchListener { v, ev ->
                val stepPx = dp(9).toFloat().coerceAtLeast(12f)
                val deadZonePx = dp(10).toFloat()
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        spaceDownX = ev.rawX
                        spaceCursorMode = false
                        spaceLangShown = false
                        handler.removeCallbacks(spaceCursorRunnable)
                        handler.removeCallbacks(spaceLangRunnable)
                        handler.postDelayed(spaceLangRunnable, 680)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - spaceDownX
                        if (!spaceCursorMode && abs(dx) > deadZonePx && !spaceLangShown) {
                            handler.removeCallbacks(spaceLangRunnable)
                            spaceCursorMode = true
                            spaceDownX = ev.rawX
                            cursorTickHaptic()
                        } else if (spaceCursorMode) {
                            val steps = (dx / stepPx).toInt()
                            if (steps != 0) {
                                spaceDownX += steps * stepPx
                                flushAvro()
                                currentWord.clear()
                                moveCursorBy(steps)
                                cursorTickHaptic()
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        handler.removeCallbacks(spaceCursorRunnable)
                        handler.removeCallbacks(spaceLangRunnable)
                        if (!spaceCursorMode && !spaceLangShown && ev.action == MotionEvent.ACTION_UP) {
                            feedback()
                            handleKey("SPACE")
                        }
                        spaceCursorMode = false
                        spaceLangShown = false
                        true
                    }
                    else -> false
                }
            }
        }
        bot.addView(spaceTv)

        val dotChar = if (activeLang == "en" || activeLang == "en_uk" || isSymbols) "." else "।"
        val dotView = addBottom(dotChar, 0.9f, theme.specialBg, theme.specialText, { handleKey(dotChar) })
        attachPunctDragPopup(dotView, dotChar, theme)
        addBottom("↵", 1.4f, theme.accent, theme.accentText, { handleKey("ENTER") }, if (FluxPrefs.isEmojiOnEnter(this) && isChatInputField) { { activePanel = "emoji"; renderAll() } } else null)

        rowsContainer.addView(bot)

        if (FluxPrefs.showArrowKeys(this)) {
            val aRow = makeRow(dp(4))
            val arrows = listOf(
                "←" to KeyEvent.KEYCODE_DPAD_LEFT,
                "↑" to KeyEvent.KEYCODE_DPAD_UP,
                "↓" to KeyEvent.KEYCODE_DPAD_DOWN,
                "→" to KeyEvent.KEYCODE_DPAD_RIGHT
            )
            for ((lbl, code) in arrows) {
                aRow.addView(TextView(this).apply {
                    text = lbl
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(if (borders) theme.keyText else theme.keyBg))
                    background = if (borders) FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, radius, theme.keyBorder) else null
                    layoutParams = LinearLayout.LayoutParams(0, dp(30), 1f).apply { setMargins(gap, 0, gap, 0) }
                    setOnClickListener { feedback(); sendNav(code) }
                })
            }
            rowsContainer.addView(aRow)
        }
    }

    private val popDismissRunnable = Runnable { dismissKeyPopup() }

    private fun showKeyPopup(anchor: View, label: String, theme: FluxTheme) {
        if (!cachedPopupOn || isPasswordField) return
        if (!anchor.isAttachedToWindow || anchor.windowToken == null || anchor.width <= 0 || anchor.height <= 0) return
        handler.removeCallbacks(popDismissRunnable)
        val style = cachedPopupStyle
        val rad = when (style) {
            "square" -> 5f
            "fluid" -> 18f
            "burst" -> 32f
            else -> 32f
        }
        val isBn = activeLang == "avro" || activeLang == "probhat" || activeLang == "jatiyo"
        val wrap = popupWrap ?: FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            popupWrap = this
        }
        val ring = popupBurstRing ?: View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER)
            popupBurstRing = this
            wrap.addView(this)
        }
        val tv = popupTv ?: TextView(this).apply {
            textSize = 22f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER)
            popupTv = this
            wrap.addView(this)
        }
        tv.animate().cancel()
        ring.animate().cancel()
        tv.text = label
        tv.typeface = if (isBn) cachedTfBn else cachedTfEn
        tv.setTextColor(Color.parseColor(theme.accentText))
        tv.background = FluxPrefs.roundedBg(this, theme.accent, rad)
        tv.pivotX = dp(23).toFloat()
        tv.pivotY = dp(46).toFloat()
        tv.translationY = 0f
        tv.alpha = 1f
        tv.scaleX = 1f
        tv.scaleY = 1f
        ring.visibility = View.GONE

        val boxPx = dp(68)
        val pop = keyPopup ?: PopupWindow(wrap, boxPx, boxPx, false).apply {
            isTouchable = false
            keyPopup = this
        }
        try {
            if (pop.isShowing) pop.dismiss()
            pop.showAsDropDown(anchor, (anchor.width - boxPx) / 2, -(anchor.height + boxPx - dp(4)))
            when (style) {
                "square" -> {
                    tv.scaleX = 0.88f; tv.scaleY = 0.88f; tv.translationY = dp(4).toFloat(); tv.alpha = 0.8f
                    tv.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setDuration(70L).start()
                }
                "fluid" -> {
                    tv.scaleX = 0.52f; tv.scaleY = 1.24f; tv.translationY = dp(14).toFloat()
                    tv.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(190L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
                }
                "burst" -> {
                    ring.visibility = View.VISIBLE
                    ring.background = FluxPrefs.roundedBg(this, "#00000000", 34f, theme.accent, 2.5f)
                    ring.scaleX = 0.72f; ring.scaleY = 0.72f; ring.alpha = 0.92f
                    ring.animate().scaleX(1.38f).scaleY(1.38f).alpha(0f).setDuration(220L).start()
                    tv.scaleX = 0.58f; tv.scaleY = 0.58f; tv.alpha = 0.75f
                    tv.animate().scaleX(1.16f).scaleY(1.16f).alpha(1f).setDuration(85L)
                        .withEndAction {
                            try {
                                if (tv.isAttachedToWindow) tv.animate().scaleX(1f).scaleY(1f).setDuration(75L).start()
                            } catch (_: Throwable) {}
                        }.start()
                }
                else -> {
                    tv.scaleX = 0.74f; tv.scaleY = 0.74f; tv.translationY = dp(8).toFloat()
                    tv.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(105L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
            handler.postDelayed(popDismissRunnable, if (style == "fluid" || style == "burst") 230L else 145L)
        } catch (_: Throwable) {}
    }

    private fun attachPunctDragPopup(anchor: View, tapChar: String, theme: FluxTheme) {
        val rows = listOf(
            listOf("&", "%", "+", "\"", "-", ":", "'", "@"),
            listOf(";", "/", "(", ")", "#", "!", ",", "?")
        )
        var opened = false
        var pop: PopupWindow? = null
        val itemViews = mutableListOf<Pair<TextView, String>>()
        var activeIdx = -1

        fun setHighlight(newIdx: Int) {
            if (newIdx == activeIdx) return
            if (activeIdx in itemViews.indices) {
                val (pv, _) = itemViews[activeIdx]
                pv.background = null
                pv.setTextColor(Color.parseColor(theme.keyText))
                pv.paint.isFakeBoldText = false
            }
            activeIdx = newIdx
            if (activeIdx in itemViews.indices) {
                val (nv, _) = itemViews[activeIdx]
                nv.background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
                nv.setTextColor(Color.parseColor(theme.accentText))
                nv.paint.isFakeBoldText = true
                cursorTickHaptic()
            }
        }

        val openRun = Runnable {
            opened = true
            dismissKeyPopup()
            itemViews.clear()
            activeIdx = -1
            val box = LinearLayout(this@FluxBoardImeService).apply {
                orientation = LinearLayout.VERTICAL
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 22f, theme.keyBorder)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                elevation = dp(10).toFloat()
            }
            for (r in rows) {
                val rl = LinearLayout(this@FluxBoardImeService).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                }
                for (sym in r) {
                    val tv = TextView(this@FluxBoardImeService).apply {
                        text = sym
                        textSize = 16.5f
                        gravity = Gravity.CENTER
                        setTextColor(Color.parseColor(theme.keyText))
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                    }
                    itemViews.add(tv to sym)
                    rl.addView(tv)
                }
                box.addView(rl)
            }
            val p = PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
                isTouchable = false
                isOutsideTouchable = false
            }
            pop = p
            try {
                p.showAsDropDown(anchor, -dp(240), -(anchor.height + dp(96)))
                keyPopup = p
                val commaIdx = itemViews.indexOfFirst { it.second == "," }
                if (commaIdx >= 0) setHighlight(commaIdx)
            } catch (_: Throwable) {}
        }

        anchor.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    opened = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(28).start()
                    feedback()
                    handler.postDelayed(openRun, FluxPrefs.getLpDurationMs(this@FluxBoardImeService).toLong().coerceIn(220L, 480L))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (opened && itemViews.isNotEmpty()) {
                        val rx = ev.rawX
                        val ry = ev.rawY
                        val loc = IntArray(2)
                        var bestIdx = -1
                        var bestDist = Float.MAX_VALUE
                        for ((idx, pair) in itemViews.withIndex()) {
                            val tv = pair.first
                            tv.getLocationOnScreen(loc)
                            val pad = dp(6)
                            if (rx >= loc[0] - pad && rx <= loc[0] + tv.width + pad &&
                                ry >= loc[1] - pad && ry <= loc[1] + tv.height + pad) {
                                bestIdx = idx
                                break
                            }
                            val cx = loc[0] + tv.width / 2f
                            val cy = loc[1] + tv.height / 2f
                            val d = Math.hypot((rx - cx).toDouble(), (ry - cy).toDouble()).toFloat()
                            if (d < bestDist) { bestDist = d; bestIdx = idx }
                        }
                        if (bestIdx >= 0) setHighlight(bestIdx)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(openRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (opened) {
                        val chosen = itemViews.getOrNull(activeIdx)?.second
                        try { pop?.dismiss() } catch (_: Throwable) {}
                        pop = null
                        opened = false
                        if (chosen != null) {
                            feedback()
                            flushAvro()
                            currentInputConnection?.commitText(chosen, 1)
                            if (cachedAutoSpace && chosen in listOf(",", ";", ":", "!", "?")) {
                                currentInputConnection?.commitText(" ", 1)
                            }
                        }
                    } else {
                        handleKey(tapChar)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(openRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (opened) {
                        try { pop?.dismiss() } catch (_: Throwable) {}
                        pop = null
                        opened = false
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun attachCommaDragPopup(anchor: View, tapChar: String, theme: FluxTheme) {
        var opened = false
        var pop: PopupWindow? = null
        val itemViews = mutableListOf<Triple<ImageView, String, () -> Unit>>()
        var activeIdx = -1

        fun setHighlight(newIdx: Int) {
            if (newIdx == activeIdx) return
            if (activeIdx in itemViews.indices) {
                val (pv, ico, _) = itemViews[activeIdx]
                pv.background = null
                pv.setImageDrawable(FluxIcons.get(this@FluxBoardImeService, ico, Color.parseColor(theme.keyText)))
            }
            activeIdx = newIdx
            if (activeIdx in itemViews.indices) {
                val (nv, ico, _) = itemViews[activeIdx]
                nv.background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
                nv.setImageDrawable(FluxIcons.get(this@FluxBoardImeService, ico, Color.parseColor(theme.accentText)))
                cursorTickHaptic()
            }
        }

        val openRun = Runnable {
            opened = true
            dismissKeyPopup()
            itemViews.clear()
            activeIdx = -1
            val row = LinearLayout(this@FluxBoardImeService).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 26f, theme.keyBorder)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                elevation = dp(10).toFloat()
            }
            val actions = listOf(
                "onehanded" to {
                    val cur = FluxPrefs.getOneHanded(this@FluxBoardImeService)
                    FluxPrefs.prefs(this@FluxBoardImeService).edit().putString(FluxPrefs.KEY_ONE_HANDED, if (cur == "none") "right" else "none").apply()
                    renderAll()
                },
                "emoji" to { activePanel = "emoji"; renderAll() },
                "settings" to {
                    startActivity(Intent(this@FluxBoardImeService, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                }
            )
            for ((ico, act) in actions) {
                val iv = ImageView(this@FluxBoardImeService).apply {
                    setImageDrawable(FluxIcons.get(this@FluxBoardImeService, ico, Color.parseColor(theme.keyText)))
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4); marginEnd = dp(4) }
                }
                itemViews.add(Triple(iv, ico, act))
                row.addView(iv)
            }
            val p = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
                isTouchable = false
                isOutsideTouchable = false
            }
            pop = p
            try {
                p.showAsDropDown(anchor, -dp(24), -(anchor.height + dp(60)))
                keyPopup = p
                setHighlight(1) // Default highlight: Emoji (middle icon)
            } catch (_: Throwable) {}
        }

        anchor.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    opened = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(28).start()
                    feedback()
                    handler.postDelayed(openRun, FluxPrefs.getLpDurationMs(this@FluxBoardImeService).toLong().coerceIn(220L, 480L))
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (opened && itemViews.isNotEmpty()) {
                        val rx = ev.rawX
                        val ry = ev.rawY
                        val loc = IntArray(2)
                        var bestIdx = -1
                        var bestDist = Float.MAX_VALUE
                        for ((idx, t) in itemViews.withIndex()) {
                            val iv = t.first
                            iv.getLocationOnScreen(loc)
                            val pad = dp(8)
                            if (rx >= loc[0] - pad && rx <= loc[0] + iv.width + pad &&
                                ry >= loc[1] - pad && ry <= loc[1] + iv.height + pad) {
                                bestIdx = idx
                                break
                            }
                            val cx = loc[0] + iv.width / 2f
                            val cy = loc[1] + iv.height / 2f
                            val d = Math.hypot((rx - cx).toDouble(), (ry - cy).toDouble()).toFloat()
                            if (d < bestDist) { bestDist = d; bestIdx = idx }
                        }
                        if (bestIdx >= 0) setHighlight(bestIdx)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(openRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (opened) {
                        val chosenAct = itemViews.getOrNull(activeIdx)?.third
                        try { pop?.dismiss() } catch (_: Throwable) {}
                        pop = null
                        opened = false
                        if (chosenAct != null) { feedback(); chosenAct() }
                    } else {
                        handleKey(tapChar)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(openRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(45).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (opened) {
                        try { pop?.dismiss() } catch (_: Throwable) {}
                        pop = null
                        opened = false
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun showPunctPopup(anchor: View, theme: FluxTheme) {
        dismissKeyPopup()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 22f, theme.keyBorder)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val pop = PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
        }
        val rows = listOf(
            listOf("&", "%", "+", "\"", "-", ":", "'", "@"),
            listOf(";", "/", "(", ")", "#", "!", ",", "?")
        )
        for (r in rows) {
            val rl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (sym in r) {
                val isComma = sym == ","
                rl.addView(TextView(this).apply {
                    text = sym
                    textSize = 16.5f
                    paint.isFakeBoldText = isComma
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(if (isComma) theme.accentText else theme.keyText))
                    if (isComma) background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                    setOnClickListener {
                        feedback()
                        flushAvro()
                        currentInputConnection?.commitText(sym, 1)
                        if (cachedAutoSpace && sym in listOf(",", ";", ":", "!", "?")) currentInputConnection?.commitText(" ", 1)
                        pop.dismiss()
                    }
                })
            }
            box.addView(rl)
        }
        try {
            pop.showAsDropDown(anchor, -dp(240), -(anchor.height + dp(96)))
            keyPopup = pop
        } catch (_: Throwable) {}
    }

    private fun showCommaActionPopup(anchor: View, theme: FluxTheme) {
        dismissKeyPopup()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.keyBg, 26f, theme.keyBorder)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val pop = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
        }
        val actions = listOf(
            Triple("onehanded", false) {
                val cur = FluxPrefs.getOneHanded(this)
                FluxPrefs.prefs(this).edit().putString(FluxPrefs.KEY_ONE_HANDED, if (cur == "none") "right" else "none").apply()
                renderAll()
            },
            Triple("emoji", true) { activePanel = "emoji"; renderAll() },
            Triple("settings", false) {
                startActivity(Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
        )
        for ((ico, highlight, act) in actions) {
            row.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@FluxBoardImeService, ico, Color.parseColor(if (highlight) theme.accentText else theme.keyText)))
                setPadding(dp(9), dp(9), dp(9), dp(9))
                if (highlight) background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 99f)
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4); marginEnd = dp(4) }
                setOnClickListener { feedback(); pop.dismiss(); act() }
            })
        }
        try {
            pop.showAsDropDown(anchor, -dp(24), -(anchor.height + dp(60)))
            keyPopup = pop
        } catch (_: Throwable) {}
    }

    private fun showAccentPopup(anchor: View, accents: List<String>, theme: FluxTheme) {
        dismissKeyPopup()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@FluxBoardImeService, theme.accent, 14f)
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val pop = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, dp(46), true).apply {
            isOutsideTouchable = true
        }
        for (ch in accents) {
            row.addView(TextView(this).apply {
                text = ch
                textSize = 20f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(theme.accentText))
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener {
                    feedback()
                    val out = if (isShifted || isCapsLock) ch.uppercase() else ch
                    currentInputConnection?.commitText(out, 1)
                    if (isShifted && !isCapsLock) { isShifted = false; renderKeys(FluxPrefs.getTheme(this@FluxBoardImeService)) }
                    pop.dismiss()
                }
            })
        }
        try {
            pop.showAsDropDown(anchor, 0, -(anchor.height + dp(52)))
            keyPopup = pop
        } catch (_: Throwable) {}
    }

    private fun dismissKeyPopup() {
        try { keyPopup?.dismiss() } catch (_: Throwable) {}
        keyPopup = null
    }

    private fun handleKey(k: String) {
        val ic = currentInputConnection ?: return
        if (lastDeletedForUndo.isNotEmpty() && k != "SHIFT") {
            lastDeletedForUndo = ""
        }
        when (k) {
            "SYM2" -> {
                symbolPage = 2
                renderAll()
                return
            }
            "SYM1" -> {
                symbolPage = 1
                renderAll()
                return
            }
            "SHIFT" -> {
                val now = System.currentTimeMillis()
                if (now - lastShiftTime < 320 && !isCapsLock) {
                    isCapsLock = true
                    isShifted = false
                } else if (isCapsLock) {
                    isCapsLock = false
                    isShifted = false
                } else {
                    isShifted = !isShifted
                }
                lastShiftTime = now
                renderKeys(FluxPrefs.getTheme(this))
            }
            "SPACE" -> {
                if (activePanel == "translate") {
                    trBuffer.append(" ")
                    renderTranslatePanel(FluxPrefs.getTheme(this))
                    triggerTranslate()
                    return
                }
                flushAvro()
                val typed = currentWord.toString().lowercase()
                val scHit = if (typed.isNotEmpty()) FluxPrefs.getShortcuts(this).firstOrNull { it.first.lowercase() == typed } else null
                if (scHit != null) {
                    ic.deleteSurroundingText(currentWord.length, 0)
                    ic.commitText(scHit.second + " ", 1)
                    currentWord.clear()
                    renderTopStrip(cachedTheme)
                    lastSpaceTime = System.currentTimeMillis()
                    return
                }
                if (typed.isNotEmpty()) {
                    val rawWord = currentWord.toString()
                    var finalWord = rawWord
                    var replaced = false
                    if (!isPasswordField && FluxPrefs.isAutoCorrect(this) && activeLang in listOf("en", "en_uk")) {
                        val pool = (FluxPrefs.getPersonalDict(this) + baseWords).distinct()
                        val isRealWord = pool.any { it.equals(typed, true) }
                        val fix = autoCorrectMap[typed] ?: if (!isRealWord && typed.length >= 3) findBestSpatialFix(typed, pool) else null
                        if (fix != null && !fix.equals(rawWord, true)) {
                            val casedFix = if (rawWord.firstOrNull()?.isUpperCase() == true && fix.firstOrNull()?.isLowerCase() == true) {
                                fix.replaceFirstChar { it.uppercase() }
                            } else {
                                fix
                            }
                            ic.deleteSurroundingText(rawWord.length, 0)
                            ic.commitText(casedFix, 1)
                            lastAutoCorrectedFrom = rawWord
                            lastAutoCorrectedTo = casedFix
                            finalWord = casedFix
                            replaced = true
                        } else {
                            lastAutoCorrectedFrom = ""; lastAutoCorrectedTo = ""
                        }
                    }
                    if (!isPasswordField && activeLang in listOf("en", "en_uk")) {
                        FluxPrefs.recordWordUsage(this, finalWord)
                    }
                    if (!isPasswordField && !replaced && FluxPrefs.isGrammarCheck(this) && activeLang in listOf("en", "en_uk")) {
                        if (typed == "i") {
                            ic.deleteSurroundingText(1, 0)
                            ic.commitText("I", 1)
                            finalWord = "I"
                        } else if (typed == "im") {
                            ic.deleteSurroundingText(2, 0)
                            ic.commitText("I'm", 1)
                            finalWord = "I'm"
                        } else if (typed == "ive") {
                            ic.deleteSurroundingText(3, 0)
                            ic.commitText("I've", 1)
                            finalWord = "I've"
                        } else if (typed == "id" && lastCommittedWord.lowercase() in listOf("yes", "no", "well", "and", "but", "think")) {
                            ic.deleteSurroundingText(2, 0)
                            ic.commitText("I'd", 1)
                            finalWord = "I'd"
                        }
                    }
                    lastCommittedWord = finalWord
                }
                currentWord.clear()
                renderTopStrip(FluxPrefs.getTheme(this))
                val now = System.currentTimeMillis()
                if (FluxPrefs.isDoubleSpacePeriod(this) && now - lastSpaceTime < 340) {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(". ", 1)
                    lastSpaceTime = 0L
                    if (FluxPrefs.isAutoCap(this) && activeLang in listOf("en", "en_uk") && !isCapsLock) {
                        isShifted = true
                        renderKeys(FluxPrefs.getTheme(this))
                    }
                } else {
                    ic.commitText(" ", 1)
                    lastSpaceTime = now
                    // Re-check sentence boundary (e.g., after "." or "!" or "?")
                    if (FluxPrefs.isAutoCap(this) && activeLang in listOf("en", "en_uk") && !isCapsLock && shouldAutoCapNow(ic)) {
                        isShifted = true
                        renderKeys(FluxPrefs.getTheme(this))
                    }
                }
                if (isSymbols && symbolTypedInSymMode) {
                    isSymbols = false
                    symbolTypedInSymMode = false
                    renderAll()
                }
            }
            "ENTER" -> {
                flushAvro()
                if (activePanel == "translate") { activePanel = "none"; renderAll(); return }
                val info = currentInputEditorInfo
                val imeOpts = info?.imeOptions ?: 0
                val action = imeOpts and EditorInfo.IME_MASK_ACTION
                val isMultiLine = ((info?.inputType ?: 0) and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                val noEnterAction = (imeOpts and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
                val shouldInsertNewLine = isMultiLine || noEnterAction ||
                    action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
                if (shouldInsertNewLine) {
                    ic.commitText("\n", 1)
                    currentWord.clear()
                    lastCommittedWord = ""
                    if (FluxPrefs.isAutoCap(this) && activeLang in listOf("en", "en_uk") && !isCapsLock) {
                        isShifted = true
                        renderKeys(FluxPrefs.getTheme(this))
                    }
                    renderTopStrip(cachedTheme)
                } else {
                    ic.performEditorAction(action)
                }
            }
            else -> {
                lastAutoCorrectedFrom = ""; lastAutoCorrectedTo = ""
                val upper = !isSymbols && activeLang in listOf("en", "en_uk", "avro") && (isShifted || isCapsLock)
                val out = if (upper) k.uppercase() else k
                if (activePanel == "translate") {
                    trBuffer.append(out)
                    renderTranslatePanel(FluxPrefs.getTheme(this))
                    triggerTranslate()
                    return
                }
                if (activeLang == "avro" && !isSymbols && k.length == 1 && k[0].isLetter()) {
                    avroBuffer.append(out)
                    ic.setComposingText(safeAvro(avroBuffer.toString()), 1)
                    renderTopStrip(cachedTheme)
                } else {
                    flushAvro()
                    val isSentEnd = out in listOf(".", "!", "?")
                    ic.commitText(out, 1)
                    if (FluxPrefs.isAutoSpacePunct(this) && out in listOf(",", ".", "!", "?", ";", ":", "।")) ic.commitText(" ", 1)
                    if (isSymbols) {
                        symbolTypedInSymMode = true
                        if (out == "'" && FluxPrefs.isAutoApostrophe(this)) { isSymbols = false; symbolTypedInSymMode = false; renderAll() }
                    }
                    if (activeLang in listOf("en", "en_uk") && !isSymbols && k.length == 1 && k[0].isLetter()) {
                        currentWord.append(out)
                    } else {
                        currentWord.clear()
                    }
                    renderTopStrip(cachedTheme)
                    if (isSentEnd && FluxPrefs.isAutoCap(this) && activeLang in listOf("en", "en_uk") && !isCapsLock) {
                        isShifted = true
                        renderKeys(FluxPrefs.getTheme(this))
                        return
                    }
                }
                if (isShifted && !isCapsLock && k.length == 1 && k[0].isLetter()) {
                    isShifted = false
                    renderKeys(FluxPrefs.getTheme(this))
                }
            }
        }
    }

    private fun syncCurrentWordFromText(before: String) {
        if (before.isEmpty() || !(before.last().isLetter() || before.last() == '\'')) {
            currentWord.clear()
            if (before.endsWith(" ")) {
                val prev = before.trimEnd(' ').takeLastWhile { it.isLetter() || it == '\'' }
                if (prev.isNotEmpty()) lastCommittedWord = prev
            }
            return
        }
        val tail = before.takeLastWhile { it.isLetter() || it == '\'' }
        currentWord.clear()
        currentWord.append(tail)
    }

    private fun isAtStartOrAfterSentenceEndFromText(before: String): Boolean {
        if (before.isBlank()) return true
        val trimmed = before.trimEnd(' ', '\t')
        if (trimmed.isEmpty()) return true
        val last = trimmed.last()
        return last == '.' || last == '।' || last == '!' || last == '?' || last == '\n'
    }

    private fun syncCurrentWordFromEditor() {
        val ic = currentInputConnection ?: return
        val before = try { ic.getTextBeforeCursor(40, 0)?.toString() ?: "" } catch (_: Throwable) { return }
        if (before.isEmpty() || !(before.last().isLetter() || before.last() == '\'')) {
            currentWord.clear()
            // Grab previous word for next-word suggestions when right after a space
            if (before.endsWith(" ")) {
                val prev = before.trimEnd(' ').takeLastWhile { it.isLetter() || it == '\'' }
                if (prev.isNotEmpty()) lastCommittedWord = prev
            }
            return
        }
        val tail = before.takeLastWhile { it.isLetter() || it == '\'' }
        currentWord.clear()
        currentWord.append(tail)
    }

    private fun isAtStartOrAfterSentenceEnd(): Boolean {
        val ic = currentInputConnection ?: return true
        val before = try { ic.getTextBeforeCursor(40, 0)?.toString() ?: "" } catch (_: Throwable) { return true }
        if (before.isBlank()) return true
        val trimmed = before.trimEnd(' ', '\t')
        if (trimmed.isEmpty()) return true
        val last = trimmed.last()
        return last == '.' || last == '।' || last == '!' || last == '?' || last == '\n'
    }

    private fun shouldAutoCapNow(ic: android.view.inputmethod.InputConnection): Boolean {
        val before = try { ic.getTextBeforeCursor(40, 0)?.toString() ?: "" } catch (_: Throwable) { return false }
        if (before.isEmpty()) return true
        val trimmed = before.trimEnd(' ', '\t')
        if (trimmed.isEmpty()) return true
        val last = trimmed.last()
        return last == '.' || last == '!' || last == '?' || last == '\n'
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        if (lastDeletedForUndo.isNotEmpty()) lastDeletedForUndo = ""
        // Gboard-style: pressing Backspace right after an auto-correct reverts it back!
        if (lastAutoCorrectedFrom.isNotEmpty() && lastAutoCorrectedTo.isNotEmpty() && activeLang in listOf("en", "en_uk")) {
            val before = try { ic.getTextBeforeCursor(lastAutoCorrectedTo.length + 2, 0)?.toString().orEmpty() } catch (_: Throwable) { "" }
            val expected = "$lastAutoCorrectedTo "
            if (before.endsWith(expected)) {
                val orig = lastAutoCorrectedFrom
                ic.deleteSurroundingText(expected.length, 0)
                ic.commitText(orig, 1)
                currentWord.clear()
                currentWord.append(orig)
                lastAutoCorrectedFrom = ""
                lastAutoCorrectedTo = ""
                renderTopStrip(cachedTheme)
                return
            }
            lastAutoCorrectedFrom = ""
            lastAutoCorrectedTo = ""
        }
        if (activePanel == "translate") {
            if (trBuffer.isNotEmpty()) {
                trBuffer.deleteCharAt(trBuffer.length - 1)
                renderTranslatePanel(FluxPrefs.getTheme(this))
                triggerTranslate()
            } else {
                ic.deleteSurroundingText(1, 0)
            }
            return
        }
        if (activeLang == "avro" && avroBuffer.isNotEmpty()) {
            avroBuffer.deleteCharAt(avroBuffer.length - 1)
            if (avroBuffer.isEmpty()) ic.commitText("", 1)
            else ic.setComposingText(safeAvro(avroBuffer.toString()), 1)
            renderTopStrip(FluxPrefs.getTheme(this))
        } else {
            ic.deleteSurroundingText(1, 0)
            if (currentWord.isNotEmpty()) currentWord.deleteCharAt(currentWord.length - 1)
            renderTopStrip(FluxPrefs.getTheme(this))
        }
    }

    private fun deleteLastWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: return
        val trimmed = before.trimEnd()
        val idx = trimmed.lastIndexOf(' ')
        val count = if (idx < 0) before.length else (before.length - idx - 1).coerceAtLeast(1)
        ic.deleteSurroundingText(count, 0)
    }

    private fun triggerTranslate() {
        handler.removeCallbacks(trRunnable)
        val q = trBuffer.toString().trim()
        if (q.isEmpty()) {
            trReqSeq++
            val ic = currentInputConnection
            if (trLastCommitted.isNotEmpty() && ic != null) {
                ic.deleteSurroundingText(trLastCommitted.length, 0)
            }
            trLastCommitted = ""
            trPreviewText = ""
            trDetectedLang = ""
            trErrorMsg = ""
            trLoading = false
            if (activePanel == "translate") renderTranslatePanel(FluxPrefs.getTheme(this))
            return
        }
        trLoading = true
        trErrorMsg = ""
        if (activePanel == "translate") renderTranslatePanel(FluxPrefs.getTheme(this))
        handler.postDelayed(trRunnable, 220)
    }

    private fun performTranslateRequest() {
        val raw = trBuffer.toString().trim()
        if (raw.isEmpty()) return
        val reqId = ++trReqSeq
        val q = if (trFromLang == "bn" && activeLang == "avro") safeAvro(raw) else raw
        val sl = trFromLang
        val tl = trToLang
        netExec.execute {
            try {
                val u = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$tl&dt=t&q=${URLEncoder.encode(q, "UTF-8")}"
                val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw RuntimeException("HTTP $code")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONArray(body)
                val arr = root.getJSONArray(0)
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val seg = arr.optJSONArray(i)
                    if (seg != null && !seg.isNull(0)) sb.append(seg.getString(0))
                }
                val out = sb.toString()
                val detected = if (sl == "auto") root.optString(2, "") else ""
                handler.post {
                    if (reqId != trReqSeq || activePanel != "translate") return@post
                    trLoading = false
                    trErrorMsg = ""
                    trDetectedLang = detected
                    trPreviewText = out
                    val ic = currentInputConnection
                    if (ic != null) {
                        if (trLastCommitted.isNotEmpty()) ic.deleteSurroundingText(trLastCommitted.length, 0)
                        trLastCommitted = out
                        ic.commitText(out, 1)
                    }
                    renderTranslatePanel(FluxPrefs.getTheme(this))
                }
            } catch (_: Throwable) {
                handler.post {
                    if (reqId != trReqSeq || activePanel != "translate") return@post
                    trLoading = false
                    trErrorMsg = "Google Translate needs internet — check connection"
                    renderTranslatePanel(FluxPrefs.getTheme(this))
                }
            }
        }
    }

    private fun moveCursorBy(delta: Int) {
        val ic = currentInputConnection ?: return
        if (delta == 0) return
        try {
            val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
            if (et != null && et.text != null) {
                val len = et.text.length
                val base = et.startOffset + et.selectionEnd
                val next = (base + delta).coerceIn(et.startOffset, et.startOffset + len)
                ic.setSelection(next, next)
                return
            }
        } catch (_: Throwable) {}
        val code = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val count = abs(delta).coerceAtMost(8)
        for (i in 0 until count) sendNav(code)
    }

    private fun sendNav(code: Int) {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun findBestSpatialFix(typedRaw: String, pool: List<String>): String? {
        val t = typedRaw.lowercase()
        val len = t.length
        if (len < 3) return null
        var bestWord: String? = null
        var bestScore = Int.MIN_VALUE
        for (candRaw in pool) {
            val c = candRaw.lowercase()
            if (c == t || kotlin.math.abs(c.length - len) > 1) continue
            if (c.first() != t.first() && !(qwertyNeighbors[t.first()]?.contains(c.first()) == true)) continue
            val isFix = when {
                // Single adjacent transposition (e.g. "thnig" -> "thing", "wrok" -> "work")
                c.length == len -> {
                    val diffs = (0 until len).filter { t[it] != c[it] }
                    when {
                        diffs.size == 2 && diffs[1] == diffs[0] + 1 &&
                            t[diffs[0]] == c[diffs[1]] && t[diffs[1]] == c[diffs[0]] -> 100
                        diffs.size == 1 && (qwertyNeighbors[t[diffs[0]]]?.contains(c[diffs[0]]) == true) -> 90
                        diffs.size == 1 -> 60
                        else -> 0
                    }
                }
                // Missing 1 letter (e.g. "helo" -> "hello", "frien" -> "friend")
                c.length == len + 1 -> {
                    var i = 0; var j = 0; var skipped = 0
                    while (i < len && j < c.length && skipped <= 1) {
                        if (t[i] == c[j]) { i++; j++ } else { j++; skipped++ }
                    }
                    if (skipped <= 1) 75 else 0
                }
                // Extra 1 accidental letter (e.g. "helllo" -> "hello")
                c.length == len - 1 -> {
                    var i = 0; var j = 0; var skipped = 0
                    while (i < len && j < c.length && skipped <= 1) {
                        if (t[i] == c[j]) { i++; j++ } else { i++; skipped++ }
                    }
                    if (skipped <= 1) 70 else 0
                }
                else -> 0
            }
            if (isFix > 0) {
                val score = isFix + (cachedWordFreq[c] ?: 0) * 5
                if (score > bestScore) { bestScore = score; bestWord = candRaw }
            }
        }
        return bestWord
    }

    private fun buildSuggestions(prefixRaw: String): List<String> {
        val p = prefixRaw.lowercase()
        val dict = FluxPrefs.getPersonalDict(this)
        val pool = (dict + baseWords).distinct()
        val isExactValidWord = pool.any { it.equals(p, true) }

        val scMatch = FluxPrefs.getShortcuts(this).firstOrNull { it.first.lowercase() == p }?.second
        val autoFix = if (FluxPrefs.isAutoCorrect(this)) autoCorrectMap[p] else null
        val grammarFix = if (FluxPrefs.isGrammarCheck(this) && p == "i") "I" else null

        val prefixMatches = pool.filter { it.lowercase().startsWith(p) && !it.equals(p, true) }
            .sortedByDescending { cachedWordFreq[it.lowercase()] ?: 0 }
            .toMutableList()
        if (FluxPrefs.isFilterOffensive(this)) {
            prefixMatches.removeAll { it.lowercase() in offensiveFilter }
        }
        val spatialFix = if (!isExactValidWord && p.length >= 3 && autoFix == null) findBestSpatialFix(p, pool) else null

        fun matchCase(word: String): String {
            return if (prefixRaw.firstOrNull()?.isUpperCase() == true && word.firstOrNull()?.isLowerCase() == true) {
                word.replaceFirstChar { it.uppercase() }
            } else word
        }

        // If user typed a real word (e.g. "the", "to") and there's no typo/shortcut/grammar fix,
        // keep their exact word in the highlighted middle slot so Space won't replace it.
        val middle = when {
            scMatch != null -> scMatch
            autoFix != null -> matchCase(autoFix)
            grammarFix != null -> grammarFix
            isExactValidWord -> prefixRaw
            spatialFix != null -> matchCase(spatialFix)
            prefixMatches.isNotEmpty() -> matchCase(prefixMatches.first())
            else -> prefixRaw
        }

        val left = if (!middle.equals(prefixRaw, true)) {
            prefixRaw
        } else {
            prefixMatches.firstOrNull { !it.equals(middle, true) }?.let { matchCase(it) } ?: ""
        }

        val sideApos = sideApostropheMap[p]?.let { matchCase(it) }
        val right = when {
            sideApos != null && !sideApos.equals(middle, true) -> sideApos
            FluxPrefs.isEmojiPred(this) && emojiHints.containsKey(p) -> emojiHints[p]!!
            else -> prefixMatches.firstOrNull { !it.equals(middle, true) && !it.equals(left, true) }?.let { matchCase(it) } ?: ""
        }
        // ALWAYS return 3 tabs: [left, HIGHLIGHTED BEST (middle), right]
        return listOf(left, middle, right)
    }
    private fun applySuggestion(chosen: String) {
        val ic = currentInputConnection ?: return
        if (currentWord.isNotEmpty()) {
            ic.deleteSurroundingText(currentWord.length, 0)
            currentWord.clear()
        }
        ic.commitText("$chosen ", 1)
        renderTopStrip(FluxPrefs.getTheme(this))
    }

    private fun commitGlideWord(seqRaw: String) {
        val seq = seqRaw.lowercase()
        if (seq.length < 2) return
        val first = seq.first()
        val last = seq.last()
        val pool = (FluxPrefs.getPersonalDict(this) + baseWords).distinct()
        fun score(wordRaw: String): Int {
            val w = wordRaw.lowercase()
            if (w.isEmpty()) return -999
            var s = 0
            if (w.first() == first) s += 30
            if (w.last() == last) s += 30
            var idx = 0
            for (ch in w) {
                val found = seq.indexOf(ch, idx)
                if (found >= 0) { s += 6; idx = found }
            }
            s -= abs(w.length - seq.length) * 2
            return s
        }
        val best = pool.maxByOrNull { score(it) } ?: seq
        val ic = currentInputConnection ?: return
        val outWord = if (isShifted && best.isNotEmpty()) best.replaceFirstChar { it.uppercase() } else best
        feedback()
        ic.commitText("$outWord ", 1)
        lastCommittedWord = outWord
        currentWord.clear()
        if (isShifted && !isCapsLock) { isShifted = false; renderKeys(FluxPrefs.getTheme(this)) }
        renderTopStrip(FluxPrefs.getTheme(this))
    }

    private fun flushAvro() {
        val ic = currentInputConnection
        if (avroBuffer.isNotEmpty() && ic != null) {
            ic.commitText(safeAvro(avroBuffer.toString()), 1)
            avroBuffer.clear()
        }
    }

    private val smartBanglaDict = mapOf(
        "ami" to "আমি", "tumi" to "তুমি", "apni" to "আপনি", "se" to "সে", "tini" to "তিনি",
        "amar" to "আমার", "tomar" to "তোমার", "apnar" to "আপনার", "tar" to "তার", "amader" to "আমাদের",
        "tomader" to "তোমাদের", "tader" to "তাদের", "kemon" to "কেমন", "acho" to "আছো", "achen" to "আছেন",
        "achi" to "আছি", "valo" to "ভালো", "bhalo" to "ভালো", "kharap" to "খারাপ", "bhalobashi" to "ভালোবাসি",
        "valobashi" to "ভালোবাসি", "bangla" to "বাংলা", "bangladesh" to "বাংলাদেশ", "dhaka" to "ঢাকা",
        "rajshahi" to "রাজশাহী", "ki" to "কি", "keno" to "কেন", "kothay" to "কোথায়", "kokhon" to "কখন",
        "ekhon" to "এখন", "ajke" to "আজকে", "aj" to "আজ", "kalke" to "কালকে", "kal" to "কাল",
        "koro" to "করো", "korcho" to "করছো", "korchi" to "করছি", "kori" to "করি", "korbo" to "করবো",
        "khabo" to "খাবো", "khacchi" to "খাচ্ছি", "jabo" to "যাবো", "jacchi" to "যাচ্ছি", "ashbo" to "আসবো",
        "ashi" to "আসি", "barite" to "বাড়িতে", "bari" to "বাড়ি", "bondhu" to "বন্ধু", "kotha" to "কথা",
        "mon" to "মন", "somoy" to "সময়", "shomoy" to "সময়", "sundor" to "সুন্দর", "shundor" to "সুন্দর",
        "onek" to "অনেক", "beshi" to "বেশি", "ektu" to "একটু", "aktu" to "একটু", "na" to "না",
        "hae" to "হ্যাঁ", "hyan" to "হ্যাঁ", "ji" to "জি", "bhai" to "ভাই", "vai" to "ভাই", "apu" to "আপু",
        "maa" to "মা", "baba" to "বাবা", "dada" to "দাদা", "dhonnobad" to "ধন্যবাদ", "salam" to "সালাম",
        "assalamu" to "আসসালামু", "alaikum" to "আলাইকুম", "allah" to "আল্লাহ", "hafez" to "হাফেজ",
        "thik" to "ঠিক", "ache" to "আছে", "nai" to "নাই", "nei" to "নেই", "hobe" to "হবে", "hoy" to "হয়",
        "kintu" to "কিন্তু", "ebong" to "এবং", "ar" to "আর", "ba" to "বা", "jodi" to "যদি", "tahole" to "তাহলে"
    )

    private fun smartAvroConvert(raw: String): String {
        val low = raw.lowercase()
        smartBanglaDict[low]?.let { return it }
        // Natural Gboard-style normalization before passing to C++17 Avro engine
        val norm = low
            .replace("v", "bh")
            .replace("w", "o")
            .replace("ee", "i")
            .replace("oo", "u")
        return try { NativeEngine.processAvro(norm) } catch (_: Throwable) { raw }
    }

    private fun safeAvro(raw: String): String {
        return if (cachedAvroMode == "smart") {
            smartAvroConvert(raw)
        } else {
            try { NativeEngine.processAvro(raw) } catch (_: Throwable) { raw }
        }
    }

    private fun findPrevWordStart(text: String, pos: Int): Int {
        var i = pos.coerceIn(0, text.length)
        if (i == 0) return 0
        while (i > 0 && text[i - 1].isWhitespace()) i--
        if (i == 0) return 0
        if (isWordBreakChar(text[i - 1])) {
            while (i > 0 && isWordBreakChar(text[i - 1]) && !text[i - 1].isWhitespace()) i--
            return i
        }
        while (i > 0 && !isWordBreakChar(text[i - 1])) i--
        return i
    }

    private fun findNextWordStart(text: String, pos: Int, maxPos: Int): Int {
        val limit = maxPos.coerceIn(0, text.length)
        var i = pos.coerceIn(0, limit)
        if (i >= limit) return limit
        if (isWordBreakChar(text[i]) && !text[i].isWhitespace()) {
            while (i < limit && isWordBreakChar(text[i]) && !text[i].isWhitespace()) i++
        } else {
            while (i < limit && !isWordBreakChar(text[i])) i++
        }
        while (i < limit && text[i].isWhitespace()) i++
        return i
    }

    private fun isWordBreakChar(ch: Char): Boolean {
        return ch.isWhitespace() || ch in charArrayOf('।', '.', ',', ';', ':', '?', '!', '-', '_', '/', '(', ')', '[', ']', '{', '}', '"', '\'', '@', '#')
    }

    private fun isXiaomiFamily(): Boolean {
        val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")
    }

    private fun triggerSystemHaptic(isTick: Boolean): Boolean {
        return try {
            val code = if (isTick) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.TEXT_HANDLE_MOVE
                else HapticFeedbackConstants.CLOCK_TICK
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
            if (::rootLayout.isInitialized) {
                rootLayout.performHapticFeedback(code, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun vibrateWithImeAttributes(vib: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
            vib.vibrate(effect, attrs)
        } else {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            vib.vibrate(effect, attrs)
        }
    }

    private fun cursorTickHaptic() {
        if (!cachedVibOn) return
        // Xiaomi/HyperOS/MIUI China ROMs route IME haptics reliably through performHapticFeedback
        if (isXiaomiFamily() && triggerSystemHaptic(isTick = true)) return
        val vib = cachedVibrator
        if (vib == null || !vib.hasVibrator()) {
            triggerSystemHaptic(isTick = true)
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrateWithImeAttributes(vib, VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrateWithImeAttributes(vib, VibrationEffect.createOneShot(8L, 140))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(8L)
            }
        } catch (_: Throwable) {
            triggerSystemHaptic(isTick = true)
        }
    }

    private fun feedback() {
        if (cachedVibOn) {
            val ms = cachedVibMs.coerceIn(5L, 80L)
            val vib = cachedVibrator
            if (isXiaomiFamily() && ms <= 15L && triggerSystemHaptic(isTick = false)) {
                // Crisp system linear-motor tap on Xiaomi/HyperOS for short durations
            } else if (vib == null || !vib.hasVibrator()) {
                triggerSystemHaptic(isTick = false)
            } else {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // Scale amplitude proportionally so dragging the duration slider feels noticeably different!
                        val amp = ((ms / 50f).coerceIn(0.28f, 1f) * 255f).toInt().coerceIn(70, 255)
                        vibrateWithImeAttributes(vib, VibrationEffect.createOneShot(ms, amp))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(ms)
                    }
                } catch (_: Throwable) {
                    triggerSystemHaptic(isTick = false)
                }
            }
        }
        if (cachedSoundOn) {
            val am = cachedAudioManager
            // STRICT silent/vibrate check: never play key sound when phone is in Silent or Vibrate mode
            if (am != null && am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                val fx = when (cachedSoundStyle) {
                    "pop" -> AudioManager.FX_KEYPRESS_SPACEBAR
                    "typewriter" -> AudioManager.FX_KEYPRESS_RETURN
                    "soft" -> AudioManager.FX_KEYPRESS_STANDARD
                    else -> AudioManager.FX_KEY_CLICK
                }
                am.playSoundEffect(fx, cachedSoundVol)
            }
        }
    }

    private fun makeRow(topMarginPx: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = topMarginPx }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}


class GlideHostLayout(
    context: Context,
    private val onGlideWord: (String) -> Unit,
    private val onShiftSlideChar: (String) -> Unit,
    private val onSlideLeft: () -> Unit,
    private val onSlideRight: () -> Unit,
    private val isGestureActive: () -> Boolean,
    private val isSlideLeftActive: () -> Boolean,
    private val isSlideRightActive: () -> Boolean,
    private val trailColorProvider: () -> Int
) : android.widget.FrameLayout(context) {

    private val trailPath = android.graphics.Path()
    private val trailPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeWidth = 10f
    }
    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
    }
    private var dragging = false
    private var shiftSlideActive = false
    private var lastHitKey: String? = null
    private val sweptKeys = mutableListOf<String>()
    private val slop = (42 * context.resources.displayMetrics.density)
    private val swipeThreshold = (38 * context.resources.displayMetrics.density)

    init { setWillNotDraw(false) }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x; startY = ev.y; curX = ev.x; curY = ev.y
                dragging = false
                shiftSlideActive = isShiftKeyAt(ev.x, ev.y)
                lastHitKey = null
                sweptKeys.clear()
                trailPath.reset()
                trailPath.moveTo(ev.x, ev.y)
                if (!shiftSlideActive) hitKeyAt(ev.x, ev.y)?.let { sweptKeys.add(it) }
            }
            MotionEvent.ACTION_MOVE -> {
                // Multi-touch fast two-thumb typing: NEVER intercept or cancel either thumb's keypress!
                if (ev.pointerCount > 1) return false
                val dx = ev.x - startX
                val dy = ev.y - startY
                val dist = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (shiftSlideActive && dist > slop * 0.75f) {
                    dragging = true
                    return true
                }
                if (isGestureActive() && dist > slop) {
                    dragging = true
                    return true
                }
                // Crisp horizontal dominance check for reliable slide-left backspace & slide-right space across ALL languages
                if (!isGestureActive() && (isSlideLeftActive() || isSlideRightActive())) {
                    if (Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy) * 1.15f) {
                        dragging = true
                        return true
                    }
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.action) {
            MotionEvent.ACTION_MOVE -> {
                curX = ev.x
                curY = ev.y
                if (shiftSlideActive) {
                    // Straight taut rubber band anchored at Shift key (distinct from curvy Gesture Typing trail!)
                    lastHitKey = hitKeyAt(ev.x, ev.y)
                    invalidate()
                    return true
                }
                if (isGestureActive()) {
                    trailPath.lineTo(ev.x, ev.y)
                    hitKeyAt(ev.x, ev.y)?.let { k ->
                        if (sweptKeys.lastOrNull() != k) sweptKeys.add(k)
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val isUp = ev.actionMasked == MotionEvent.ACTION_UP
                val dx = ev.x - startX
                val dy = ev.y - startY
                if (isUp) {
                    if (shiftSlideActive) {
                        val target = hitKeyAt(ev.x, ev.y) ?: lastHitKey
                        if (target != null) {
                            onShiftSlideChar(target.uppercase())
                        }
                    } else if (isGestureActive() && sweptKeys.size >= 2) {
                        onGlideWord(sweptKeys.joinToString(""))
                    } else if (!isGestureActive() && dragging && Math.abs(dx) >= Math.abs(dy)) {
                        if (dx < -swipeThreshold && isSlideLeftActive()) onSlideLeft()
                        else if (dx > swipeThreshold && isSlideRightActive()) onSlideRight()
                    }
                }
                trailPath.reset()
                sweptKeys.clear()
                dragging = false
                shiftSlideActive = false
                lastHitKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        if (dragging && shiftSlideActive) {
            // Taut straight rubber-band line + glowing fingertip dot from Shift to current finger
            val col = trailColorProvider()
            trailPaint.color = col
            trailPaint.alpha = 215
            trailPaint.strokeWidth = 7f * context.resources.displayMetrics.density
            canvas.drawLine(startX, startY, curX, curY, trailPaint)
            dotPaint.color = col
            dotPaint.alpha = 235
            canvas.drawCircle(curX, curY, 7.5f * context.resources.displayMetrics.density, dotPaint)
            // Subtle capital letter bubble right above finger while pulling rubber band
            val hovered = lastHitKey?.uppercase()
            if (!hovered.isNullOrEmpty() && hovered.length == 1 && hovered[0].isLetter()) {
                val r = 22f * context.resources.displayMetrics.density
                val by = (curY - r * 2.1f).coerceAtLeast(r + 4f)
                dotPaint.color = col
                dotPaint.alpha = 240
                canvas.drawCircle(curX, by, r, dotPaint)
                val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 20f * context.resources.displayMetrics.density
                    isFakeBoldText = true
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                val fm = tp.fontMetrics
                canvas.drawText(hovered, curX, by - (fm.ascent + fm.descent) / 2f, tp)
            }
        } else if (dragging && isGestureActive()) {
            // Smooth curvy fading Gesture Typing trail
            trailPaint.color = trailColorProvider()
            trailPaint.alpha = 180
            trailPaint.strokeWidth = 9f * context.resources.displayMetrics.density
            canvas.drawPath(trailPath, trailPaint)
        }
    }

    private fun isShiftKeyAt(x: Float, y: Float): Boolean {
        val rc = getChildAt(0) as? ViewGroup ?: return false
        for (i in 0 until rc.childCount) {
            val row = rc.getChildAt(i) as? ViewGroup ?: continue
            val ry = y - row.top
            if (ry < 0 || ry > row.height) continue
            for (j in 0 until row.childCount) {
                val child = row.getChildAt(j)
                val rx = x - (row.left + child.left)
                if (rx >= 0 && rx <= child.width) {
                    val tv = child as? TextView ?: return false
                    val t = tv.text?.toString()?.trim() ?: return false
                    return t == "⇧" || t == "⬆" || t == "⇪"
                }
            }
        }
        return false
    }

    private fun hitKeyAt(x: Float, y: Float): String? {
        val rc = getChildAt(0) as? ViewGroup ?: return null
        for (i in 0 until rc.childCount) {
            val row = rc.getChildAt(i) as? ViewGroup ?: continue
            val ry = y - row.top
            if (ry < 0 || ry > row.height) continue
            for (j in 0 until row.childCount) {
                val child = row.getChildAt(j)
                val rx = x - (row.left + child.left)
                if (rx >= 0 && rx <= child.width) {
                    val kView = when (child) {
                        is TextView -> child
                        is ViewGroup -> (0 until child.childCount).map { child.getChildAt(it) }.filterIsInstance<TextView>().firstOrNull()
                        else -> null
                    } ?: continue
                    val t = kView.text?.toString()?.lowercase()?.trim() ?: return null
                    if (t.length == 1 && t[0].isLetter()) return t
                    return null
                }
            }
        }
        return null
    }
}
