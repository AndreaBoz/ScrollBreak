package com.andreabozzali.scrollbreak

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stato condiviso in-process tra il servizio di accessibilità e la UI.
 * Il servizio di accessibilità gira nello stesso processo dell'app (nessun
 * android:process dichiarato), quindi un singleton in memoria è sufficiente;
 * i contatori e le preferenze vengono comunque persistiti per sopravvivere
 * al riavvio del processo.
 */
object BlockerState {

    data class LogEntry(
        val timestamp: Long,
        val matchType: String,
        val matchValue: String,
    )

    private const val PREFS_NAME = "scroll_break_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STORIES_ENABLED = "stories_enabled"
    private const val KEY_FEED_ENABLED = "feed_enabled"
    private const val KEY_TOTAL_BLOCKED = "total_blocked"
    private const val KEY_TODAY_BLOCKED = "today_blocked"
    private const val KEY_TODAY_DATE = "today_date"
    private const val KEY_RESOURCE_KEYWORDS = "resource_keywords"
    private const val KEY_TEXT_KEYWORDS = "text_keywords"
    private const val KEY_STORIES_RESOURCE_KEYWORDS = "stories_resource_keywords"
    private const val KEY_FEED_LIST_RESOURCE_ID = "feed_list_resource_id"
    private const val KEY_DRY_RUN = "dry_run"
    private const val KEY_VERIFIED_VERSION_PREFIX = "verified_ig_version_"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_DEVELOPER_MODE = "developer_mode"
    private const val KEY_UNLOCK_DELAY = "unlock_delay_seconds"
    private const val KEY_PENDING_UNLOCK_DELAY = "pending_unlock_delay_seconds"
    private const val KEY_PENDING_UNLOCK_DELAY_AT = "pending_unlock_delay_at"
    private const val KEY_IDS_READABLE = "ids_readable"

    // Corrispondenza incondizionata: id di viste che esistono nell'albero
    // SOLO quando i Reel sono realmente visualizzati (player/contenuto).
    // NB: "reel_viewer*" NON va qui: sono gli id usati dal visualizzatore
    // delle STORIE (Instagram condivide il nome "reel" tra le due feature),
    // per questo sono nella categoria Storie qui sotto.
    val DEFAULT_RESOURCE_KEYWORDS = listOf(
        "clips_viewer",
        "clips_swipe_refresh_container",
        "clips_progress_bar",
    )

    // Etichette del tab della barra di navigazione, confrontate in modo
    // ESATTO (non "contiene") con la descrizione del nodo selezionato.
    // Il confronto per sottostringa qui era sbagliato: i Reel condivisi nel
    // feed hanno descrizioni tipo "Reel di tizio" e facevano scattare il
    // blocco mentre si scorreva la Home.
    val DEFAULT_TEXT_KEYWORDS = listOf(
        "reel",
        "reels",
    )

    // Id del visualizzatore Storie a schermo intero (confermati da un dump
    // reale della UI: reel_viewer_root, reel_viewer_content_layout, ecc.).
    val DEFAULT_STORIES_RESOURCE_KEYWORDS = listOf(
        "reel_viewer_root",
        "reel_viewer_content_layout",
        "reel_viewer_media_container",
        "reel_viewer_progress_bar",
    )

    // Resource-id della RecyclerView che contiene il feed principale
    // (confermato da un dump reale della UI). Il blocco del feed si basa
    // sugli eventi di scroll di questa lista, non sui singoli post.
    const val DEFAULT_FEED_LIST_RESOURCE_ID = "android:id/list"

    private const val MAX_LOG_ENTRIES = 30

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _storiesEnabled = MutableStateFlow(false)
    val storiesEnabled: StateFlow<Boolean> = _storiesEnabled.asStateFlow()

    private val _feedEnabled = MutableStateFlow(false)
    val feedEnabled: StateFlow<Boolean> = _feedEnabled.asStateFlow()

    private val _totalBlocked = MutableStateFlow(0)
    val totalBlocked: StateFlow<Int> = _totalBlocked.asStateFlow()

    private val _todayBlocked = MutableStateFlow(0)
    val todayBlocked: StateFlow<Int> = _todayBlocked.asStateFlow()

    private val _debugLog = MutableStateFlow<List<LogEntry>>(emptyList())
    val debugLog: StateFlow<List<LogEntry>> = _debugLog.asStateFlow()

    private val _resourceKeywords = MutableStateFlow(DEFAULT_RESOURCE_KEYWORDS)
    val resourceKeywords: StateFlow<List<String>> = _resourceKeywords.asStateFlow()

    private val _textKeywords = MutableStateFlow(DEFAULT_TEXT_KEYWORDS)
    val textKeywords: StateFlow<List<String>> = _textKeywords.asStateFlow()

    private val _storiesResourceKeywords = MutableStateFlow(DEFAULT_STORIES_RESOURCE_KEYWORDS)
    val storiesResourceKeywords: StateFlow<List<String>> = _storiesResourceKeywords.asStateFlow()

    private val _feedListResourceId = MutableStateFlow(DEFAULT_FEED_LIST_RESOURCE_ID)
    val feedListResourceId: StateFlow<String> = _feedListResourceId.asStateFlow()

    private val _dryRun = MutableStateFlow(false)
    val dryRun: StateFlow<Boolean> = _dryRun.asStateFlow()

    private val _language = MutableStateFlow(AppLanguage.SYSTEM)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    /**
     * La modalità simulazione è uno strumento diagnostico: lasciata a portata
     * di mano si presta a essere accesa "per un attimo", disattivando di fatto
     * tutti i blocchi senza che sembri di averlo fatto. Sta quindi dietro alla
     * modalità sviluppatore.
     */
    private val _developerMode = MutableStateFlow(false)
    val developerMode: StateFlow<Boolean> = _developerMode.asStateFlow()

    const val DEFAULT_UNLOCK_DELAY_SECONDS = 30
    val UNLOCK_DELAY_OPTIONS = listOf(5, 10, 30, 60, 120, 300)

    /** Quanto si aspetta prima che un accorciamento del timer diventi reale. */
    private const val WEAKENING_GRACE_MS = 30 * 60 * 1000L

    data class PendingUnlockDelay(val seconds: Int, val effectiveAtMs: Long)

    /** Durata del countdown di sblocco attualmente in vigore. */
    private val _unlockDelaySeconds = MutableStateFlow(DEFAULT_UNLOCK_DELAY_SECONDS)
    val unlockDelaySeconds: StateFlow<Int> = _unlockDelaySeconds.asStateFlow()

    /**
     * Accorciamento programmato ma non ancora in vigore.
     *
     * Allungare il timer vale subito: è una scelta che rafforza il blocco.
     * Accorciarlo aspetta mezz'ora, perché è proprio nel momento di
     * tentazione che verrebbe fatto — e a quel punto il timer non
     * proteggerebbe più da nulla.
     */
    private val _pendingUnlockDelay = MutableStateFlow<PendingUnlockDelay?>(null)
    val pendingUnlockDelay: StateFlow<PendingUnlockDelay?> = _pendingUnlockDelay.asStateFlow()

    /**
     * Categoria di blocco, usata per tenere traccia di quali blocchi sono
     * stati confermati funzionanti su quale versione di Instagram.
     */
    enum class Category(@StringRes val labelRes: Int) {
        REELS(R.string.category_reels),
        STORIES(R.string.category_stories),
        FEED(R.string.category_feed),
    }

    /**
     * Per ogni categoria, l'ultima versione di Instagram su cui quel blocco
     * ha effettivamente funzionato (cioè ha prodotto un rilevamento reale).
     * Se Instagram viene aggiornato, il valore non corrisponde più alla
     * versione installata e il blocco va considerato "da riverificare":
     * è il modo onesto per accorgersi che gli identificatori interni
     * potrebbero essere cambiati, senza far finta che vada tutto bene.
     */
    private val _verifiedVersions = MutableStateFlow<Map<Category, String>>(emptyMap())
    val verifiedVersions: StateFlow<Map<Category, String>> = _verifiedVersions.asStateFlow()

    /**
     * Stato della verifica guidata. Volatile per scelta: è una sessione
     * diagnostica, non una preferenza.
     *
     * [idCounts] conta in quante scansioni è comparso ogni identificatore:
     * serve a distinguere gli elementi propri della schermata cercata da
     * quelli sempre presenti (barra di navigazione, intestazioni), che sono
     * inutili come riconoscitori.
     */
    data class DiagnosisState(
        val category: Category? = null,
        val running: Boolean = false,
        val endsAtMs: Long = 0L,
        val matched: Boolean = false,
        val snapshots: Int = 0,
        val idCounts: Map<String, Int> = emptyMap(),
        val finished: Boolean = false,
    ) {
        /**
         * Identificatori plausibili per la schermata cercata: si scartano
         * quelli presenti in quasi tutte le scansioni (la "cornice" comune a
         * ogni schermata) e si mettono in cima quelli il cui nome richiama la
         * categoria.
         */
        fun candidates(): List<String> {
            if (snapshots == 0 || category == null) return emptyList()
            val ubiquityLimit = maxOf(1, (snapshots * 0.7).toInt())
            val affinityWords = when (category) {
                Category.REELS -> listOf("clip", "reel", "video")
                Category.STORIES -> listOf("reel_viewer", "story", "stories")
                Category.FEED -> listOf("feed", "list", "recycler")
            }
            return idCounts.entries
                .filter { it.value <= ubiquityLimit }
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { entry ->
                        affinityWords.count { entry.key.contains(it, ignoreCase = true) }
                    }.thenBy { it.value },
                )
                .map { it.key }
                .take(12)
        }
    }

    private val _diagnosis = MutableStateFlow(DiagnosisState())
    val diagnosis: StateFlow<DiagnosisState> = _diagnosis.asStateFlow()

    fun startDiagnosis(category: Category, durationMs: Long) {
        _diagnosis.value = DiagnosisState(
            category = category,
            running = true,
            endsAtMs = System.currentTimeMillis() + durationMs,
        )
    }

    fun recordDiagnosisSnapshot(ids: Set<String>) {
        val current = _diagnosis.value
        if (!current.running) return
        val counts = current.idCounts.toMutableMap()
        ids.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        _diagnosis.value = current.copy(snapshots = current.snapshots + 1, idCounts = counts)
    }

    fun markDiagnosisMatched() {
        val current = _diagnosis.value
        if (!current.running || current.matched) return
        _diagnosis.value = current.copy(matched = true)
    }

    fun finishDiagnosis() {
        val current = _diagnosis.value
        if (!current.running) return
        _diagnosis.value = current.copy(running = false, finished = true)
    }

    fun clearDiagnosis() {
        _diagnosis.value = DiagnosisState()
    }

    /**
     * Falso se il servizio, pur girando su Instagram, non riesce a leggere
     * nessun identificatore: significa che il rilevamento è cieco (permesso
     * revocato, o Instagram ha smesso di esporli).
     */
    private val _idsReadable = MutableStateFlow(true)
    val idsReadable: StateFlow<Boolean> = _idsReadable.asStateFlow()

    @Volatile
    private var loaded = false

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        _enabled.value = prefs.getBoolean(KEY_ENABLED, true)
        _storiesEnabled.value = prefs.getBoolean(KEY_STORIES_ENABLED, false)
        _feedEnabled.value = prefs.getBoolean(KEY_FEED_ENABLED, false)
        _totalBlocked.value = prefs.getInt(KEY_TOTAL_BLOCKED, 0)

        val storedDate = prefs.getString(KEY_TODAY_DATE, null)
        _todayBlocked.value = if (storedDate == todayKey()) prefs.getInt(KEY_TODAY_BLOCKED, 0) else 0

        prefs.getString(KEY_RESOURCE_KEYWORDS, null)?.let { raw ->
            _resourceKeywords.value = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        prefs.getString(KEY_TEXT_KEYWORDS, null)?.let { raw ->
            _textKeywords.value = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        prefs.getString(KEY_STORIES_RESOURCE_KEYWORDS, null)?.let { raw ->
            _storiesResourceKeywords.value = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        prefs.getString(KEY_FEED_LIST_RESOURCE_ID, null)?.takeIf { it.isNotBlank() }?.let { raw ->
            _feedListResourceId.value = raw.trim()
        }
        _dryRun.value = prefs.getBoolean(KEY_DRY_RUN, false)
        _language.value = AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, null))
        _developerMode.value = prefs.getBoolean(KEY_DEVELOPER_MODE, false)
        _unlockDelaySeconds.value = prefs.getInt(KEY_UNLOCK_DELAY, DEFAULT_UNLOCK_DELAY_SECONDS)
        val pendingSeconds = prefs.getInt(KEY_PENDING_UNLOCK_DELAY, 0)
        val pendingAt = prefs.getLong(KEY_PENDING_UNLOCK_DELAY_AT, 0L)
        _pendingUnlockDelay.value =
            if (pendingSeconds > 0 && pendingAt > 0L) PendingUnlockDelay(pendingSeconds, pendingAt) else null
        _idsReadable.value = prefs.getBoolean(KEY_IDS_READABLE, true)
        _verifiedVersions.value = Category.entries.mapNotNull { category ->
            prefs.getString(KEY_VERIFIED_VERSION_PREFIX + category.name, null)
                ?.takeIf { it.isNotBlank() }
                ?.let { category to it }
        }.toMap()

        loaded = true
    }

    /**
     * Registra che [category] ha funzionato sulla versione di Instagram
     * attualmente installata.
     */
    fun markVerified(context: Context, category: Category, instagramVersion: String?) {
        if (instagramVersion.isNullOrBlank()) return
        ensureLoaded(context)
        if (_verifiedVersions.value[category] == instagramVersion) return
        _verifiedVersions.value = _verifiedVersions.value + (category to instagramVersion)
        prefs(context).edit()
            .putString(KEY_VERIFIED_VERSION_PREFIX + category.name, instagramVersion)
            .apply()
    }

    /**
     * Aggiunge identificatori ai riconoscitori di una categoria, senza
     * rimuovere quelli esistenti: se Instagram ne rinomina uno, gli altri
     * possono comunque restare validi su altre versioni o altri dispositivi.
     */
    fun addRecognizers(context: Context, category: Category, ids: List<String>) {
        ensureLoaded(context)
        val cleaned = ids.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return
        when (category) {
            Category.REELS -> setResourceKeywords(context, (resourceKeywords.value + cleaned).distinct())
            Category.STORIES -> setStoriesResourceKeywords(context, (storiesResourceKeywords.value + cleaned).distinct())
            // Il Feed non usa una lista ma un singolo id: la lista scorrevole.
            Category.FEED -> setFeedListResourceId(context, cleaned.first())
        }
    }

    fun setIdsReadable(context: Context, value: Boolean) {
        ensureLoaded(context)
        if (_idsReadable.value == value) return
        _idsReadable.value = value
        prefs(context).edit().putBoolean(KEY_IDS_READABLE, value).apply()
    }

    fun setEnabled(context: Context, value: Boolean) {
        ensureLoaded(context)
        _enabled.value = value
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun setStoriesEnabled(context: Context, value: Boolean) {
        ensureLoaded(context)
        _storiesEnabled.value = value
        prefs(context).edit().putBoolean(KEY_STORIES_ENABLED, value).apply()
    }

    fun setFeedEnabled(context: Context, value: Boolean) {
        ensureLoaded(context)
        _feedEnabled.value = value
        prefs(context).edit().putBoolean(KEY_FEED_ENABLED, value).apply()
    }

    /**
     * Legge la lingua salvata senza passare da [ensureLoaded]: serve in
     * attachBaseContext, prima che il resto dell'app sia inizializzato.
     */
    fun savedLanguage(context: Context): AppLanguage = AppLanguage.fromTag(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null),
    )

    fun setLanguage(context: Context, language: AppLanguage) {
        ensureLoaded(context)
        _language.value = language
        prefs(context).edit().putString(KEY_LANGUAGE, language.tag).apply()
    }

    /**
     * Applica un accorciamento programmato se il tempo di attesa è scaduto.
     * Va chiamata prima di leggere la durata effettiva.
     */
    fun promotePendingUnlockDelay(context: Context) {
        val pending = _pendingUnlockDelay.value ?: return
        if (System.currentTimeMillis() < pending.effectiveAtMs) return
        _unlockDelaySeconds.value = pending.seconds
        _pendingUnlockDelay.value = null
        prefs(context).edit()
            .putInt(KEY_UNLOCK_DELAY, pending.seconds)
            .remove(KEY_PENDING_UNLOCK_DELAY)
            .remove(KEY_PENDING_UNLOCK_DELAY_AT)
            .apply()
    }

    fun effectiveUnlockDelaySeconds(context: Context): Int {
        ensureLoaded(context)
        promotePendingUnlockDelay(context)
        return _unlockDelaySeconds.value
    }

    /**
     * Imposta la durata del countdown di sblocco. Un valore uguale o
     * maggiore entra in vigore subito; uno minore viene solo programmato.
     */
    fun setUnlockDelay(context: Context, seconds: Int) {
        ensureLoaded(context)
        promotePendingUnlockDelay(context)
        val editor = prefs(context).edit()
        if (seconds >= _unlockDelaySeconds.value) {
            _unlockDelaySeconds.value = seconds
            _pendingUnlockDelay.value = null
            editor.putInt(KEY_UNLOCK_DELAY, seconds)
                .remove(KEY_PENDING_UNLOCK_DELAY)
                .remove(KEY_PENDING_UNLOCK_DELAY_AT)
        } else {
            // Ogni nuovo accorciamento fa ripartire l'attesa da capo,
            // altrimenti basterebbe accorciare a tappe per aggirarla.
            val effectiveAt = System.currentTimeMillis() + WEAKENING_GRACE_MS
            _pendingUnlockDelay.value = PendingUnlockDelay(seconds, effectiveAt)
            editor.putInt(KEY_PENDING_UNLOCK_DELAY, seconds)
                .putLong(KEY_PENDING_UNLOCK_DELAY_AT, effectiveAt)
        }
        editor.apply()
    }

    fun setDeveloperMode(context: Context, value: Boolean) {
        ensureLoaded(context)
        _developerMode.value = value
        prefs(context).edit().putBoolean(KEY_DEVELOPER_MODE, value).apply()
        // Uscendo dalla modalità sviluppatore la simulazione va spenta:
        // altrimenti resterebbe attiva ma senza interruttore visibile, e i
        // blocchi sembrerebbero attivi pur non facendo nulla.
        if (!value) setDryRun(context, false)
    }

    fun setDryRun(context: Context, value: Boolean) {
        ensureLoaded(context)
        _dryRun.value = value
        prefs(context).edit().putBoolean(KEY_DRY_RUN, value).apply()
    }

    fun setResourceKeywords(context: Context, keywords: List<String>) {
        ensureLoaded(context)
        _resourceKeywords.value = keywords
        prefs(context).edit().putString(KEY_RESOURCE_KEYWORDS, keywords.joinToString(",")).apply()
    }

    fun setTextKeywords(context: Context, keywords: List<String>) {
        ensureLoaded(context)
        _textKeywords.value = keywords
        prefs(context).edit().putString(KEY_TEXT_KEYWORDS, keywords.joinToString(",")).apply()
    }

    fun setStoriesResourceKeywords(context: Context, keywords: List<String>) {
        ensureLoaded(context)
        _storiesResourceKeywords.value = keywords
        prefs(context).edit().putString(KEY_STORIES_RESOURCE_KEYWORDS, keywords.joinToString(",")).apply()
    }

    fun setFeedListResourceId(context: Context, resourceId: String) {
        ensureLoaded(context)
        val value = resourceId.trim().ifEmpty { DEFAULT_FEED_LIST_RESOURCE_ID }
        _feedListResourceId.value = value
        prefs(context).edit().putString(KEY_FEED_LIST_RESOURCE_ID, value).apply()
    }

    fun recordBlock(context: Context, matchType: String, matchValue: String) {
        ensureLoaded(context)
        val today = todayKey()
        val prefs = prefs(context)
        val storedDate = prefs.getString(KEY_TODAY_DATE, null)
        val newToday = if (storedDate == today) _todayBlocked.value + 1 else 1
        val newTotal = _totalBlocked.value + 1

        _todayBlocked.value = newToday
        _totalBlocked.value = newTotal

        prefs.edit()
            .putInt(KEY_TODAY_BLOCKED, newToday)
            .putString(KEY_TODAY_DATE, today)
            .putInt(KEY_TOTAL_BLOCKED, newTotal)
            .apply()

        val entry = LogEntry(System.currentTimeMillis(), matchType, matchValue)
        _debugLog.value = (listOf(entry) + _debugLog.value).take(MAX_LOG_ENTRIES)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
