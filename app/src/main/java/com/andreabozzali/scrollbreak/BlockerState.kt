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
 * State shared in-process between the accessibility service and the UI.
 * The accessibility service runs in the same process as the app (no
 * android:process is declared), so an in-memory singleton is enough;
 * counters and preferences are still persisted so they survive the process
 * being restarted.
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

    // Unconditional match: ids of views that exist in the tree ONLY while
    // Reels are actually on screen (the player and its content).
    // NOTE: "reel_viewer*" does NOT belong here — those are the ids used by
    // the STORIES viewer (Instagram shares the word "reel" between the two
    // features), which is why they live in the Stories category below.
    val DEFAULT_RESOURCE_KEYWORDS = listOf(
        "clips_viewer",
        "clips_swipe_refresh_container",
        "clips_progress_bar",
    )

    // Navigation-bar tab labels, compared EXACTLY (not "contains") against
    // the description of the selected node. A substring comparison was wrong
    // here: Reels shared into the feed carry descriptions like "Reel by
    // someone" and fired the block while merely scrolling Home.
    val DEFAULT_TEXT_KEYWORDS = listOf(
        "reel",
        "reels",
    )

    // Ids of the full-screen Stories viewer (confirmed against a real dump
    // of the interface: reel_viewer_root, reel_viewer_content_layout, etc.).
    val DEFAULT_STORIES_RESOURCE_KEYWORDS = listOf(
        "reel_viewer_root",
        "reel_viewer_content_layout",
        "reel_viewer_media_container",
        "reel_viewer_progress_bar",
    )

    // Resource id of the RecyclerView holding the main feed (confirmed
    // against a real dump of the interface). The feed block keys off this
    // list's scroll events, not off the individual posts.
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
     * Simulation mode is a diagnostic tool. Left within easy reach it invites
     * being switched on "just for a moment", which effectively disables every
     * block without feeling like it. It therefore sits behind developer mode.
     */
    private val _developerMode = MutableStateFlow(false)
    val developerMode: StateFlow<Boolean> = _developerMode.asStateFlow()

    const val DEFAULT_UNLOCK_DELAY_SECONDS = 30
    val UNLOCK_DELAY_OPTIONS = listOf(5, 10, 30, 60, 120, 300)

    /** How long to wait before a shortening of the timer actually takes effect. */
    private const val WEAKENING_GRACE_MS = 30 * 60 * 1000L

    data class PendingUnlockDelay(val seconds: Int, val effectiveAtMs: Long)

    /** The unlock countdown duration currently in force. */
    private val _unlockDelaySeconds = MutableStateFlow(DEFAULT_UNLOCK_DELAY_SECONDS)
    val unlockDelaySeconds: StateFlow<Int> = _unlockDelaySeconds.asStateFlow()

    /**
     * A shortening that is scheduled but not yet in force.
     *
     * Lengthening the timer applies immediately: it only strengthens the
     * block. Shortening waits half an hour, because it is precisely in the
     * moment of temptation that it would be done — and at that point the
     * timer would no longer protect against anything.
     */
    private val _pendingUnlockDelay = MutableStateFlow<PendingUnlockDelay?>(null)
    val pendingUnlockDelay: StateFlow<PendingUnlockDelay?> = _pendingUnlockDelay.asStateFlow()

    /**
     * A block category, used to track which blocks have been confirmed
     * working against which version of Instagram.
     */
    enum class Category(@StringRes val labelRes: Int) {
        REELS(R.string.category_reels),
        STORIES(R.string.category_stories),
        FEED(R.string.category_feed),
    }

    /**
     * For each category, the last Instagram version on which that block
     * actually worked — meaning it produced a real detection. Once Instagram
     * is updated the stored value no longer matches the installed version and
     * the block must be treated as "needs checking". It is the honest way to
     * notice that the internal identifiers may have changed, instead of
     * pretending everything is fine.
     */
    private val _verifiedVersions = MutableStateFlow<Map<Category, String>>(emptyMap())
    val verifiedVersions: StateFlow<Map<Category, String>> = _verifiedVersions.asStateFlow()

    /**
     * State of the guided check. Deliberately volatile: it is a diagnostic
     * session, not a preference.
     *
     * [idCounts] records how many scans each identifier appeared in. That is
     * what separates the elements belonging to the screen being looked for
     * from the ones present everywhere (navigation bar, headers), which are
     * useless as recognisers.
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
         * Plausible identifiers for the screen being looked for: the ones
         * present in nearly every scan are discarded (the chrome common to
         * all screens) and those whose name evokes the category are ranked
         * first.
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
     * False if the service, while running on Instagram, cannot read a single
     * identifier: detection is blind (permission revoked, or Instagram has
     * stopped exposing them).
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
     * Records that [category] worked against the currently installed version
     * of Instagram.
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
     * Adds identifiers to a category's recognisers without removing the
     * existing ones: if Instagram renames one, the others may still hold on
     * other versions or other devices.
     */
    fun addRecognizers(context: Context, category: Category, ids: List<String>) {
        ensureLoaded(context)
        val cleaned = ids.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return
        when (category) {
            Category.REELS -> setResourceKeywords(context, (resourceKeywords.value + cleaned).distinct())
            Category.STORIES -> setStoriesResourceKeywords(context, (storiesResourceKeywords.value + cleaned).distinct())
            // The Feed uses a single id rather than a list: the scrollable list.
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
     * Reads the saved language without going through [ensureLoaded]: needed
     * in attachBaseContext, before the rest of the app is initialised.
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
     * Applies a scheduled shortening once its waiting time has elapsed.
     * Must be called before reading the effective duration.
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
     * Sets the unlock countdown duration. A value equal to or greater than
     * the current one takes effect immediately; a smaller one is only
     * scheduled.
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
            // Every new shortening restarts the wait from scratch —
            // otherwise stepping down gradually would sidestep it.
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
        // Leaving developer mode must switch simulation off: otherwise it
        // would stay on with no visible toggle, and the blocks would look
        // active while doing nothing.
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
