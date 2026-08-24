package com.andreabozzali.scrollbreak

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Detects when the user is on Reels, Stories or the main Feed inside the
 * official Instagram app — each category can be switched on independently —
 * and reacts accordingly:
 *  - Reels: goes back to Instagram's Home tab.
 *  - Stories: closes the viewer with "back".
 *  - Feed: not blocked outright. Downward scrolling is tracked and, past a
 *    threshold, the list is returned to the top in small programmatic steps,
 *    stopping as soon as it reaches the top so Instagram's pull-to-refresh
 *    is never triggered.
 *
 * Instagram exposes no public API for this, so detection relies on the
 * accessibility tree, using resource ids confirmed against real dumps of the
 * interface (see the comments in [BlockerState]).
 *
 * NOTE: the service must declare flagReportViewIds in its XML config,
 * otherwise Android does not populate viewIdResourceName and every
 * id-based check silently stops working.
 *
 * Instagram renames its resource ids fairly often across app updates, so the
 * keywords are configurable from the UI (see [BlockerState]) and the
 * in-app detection log shows recent matches, making it possible to adjust
 * them without rebuilding.
 */
class ScrollBreakAccessibilityService : AccessibilityService() {

    private enum class Category(val state: BlockerState.Category) {
        REELS(BlockerState.Category.REELS),
        STORIES(BlockerState.Category.STORIES),
        ;

        fun label(service: AccessibilityService): String = service.getString(state.labelRes)
    }

    private data class Match(val category: Category, val matchType: String, val matchValue: String)

    companion object {
        private const val TAG = "ScrollBreak"
        private const val INSTAGRAM_PACKAGE = "com.instagram.android"
        private const val BLOCK_COOLDOWN_MS = 400L
        private const val SCAN_INTERVAL_MS = 200L
        private const val BLIND_SCANS_BEFORE_WARNING = 25
        private const val INSTAGRAM_ID_PREFIX = "com.instagram.android:id/"
        private const val MAX_TREE_DEPTH = 40
        private const val HOME_TAB_RESOURCE_ID = "com.instagram.android:id/feed_tab"

        private const val FEED_SCROLL_RESET_THRESHOLD_PX = 1200
        private const val FEED_FIRST_ITEM_LIMIT = 2
        private const val FEED_SCROLL_MAX_STEPS = 30
        private const val FEED_SCROLL_STEP_DELAY_MS = 30L
        private const val FEED_RESET_COOLDOWN_MS = 1200L
    }

    private val handler = Handler(Looper.getMainLooper())

    private var lastBlockAtMs = 0L
    private var lastScanAtMs = 0L
    private var scanSawInstagramId = false
    private var consecutiveBlindScans = 0
    private var feedScrollAccumulator = 0
    private var lastFeedResetAtMs = 0L
    private var screenBounds: Rect? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        BlockerState.ensureLoaded(applicationContext)
        val metrics = resources.displayMetrics
        screenBounds = Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        Log.i(TAG, "Service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != INSTAGRAM_PACKAGE) return
        BlockerState.ensureLoaded(applicationContext)

        val diagnosis = currentDiagnosis()
        val diagnosing = diagnosis != null

        // During a guided check a switched-off category is watched too: the
        // whole point is to find out whether it would recognise the screen.
        val reelsEnabled = BlockerState.enabled.value || diagnosis == BlockerState.Category.REELS
        val storiesEnabled = BlockerState.storiesEnabled.value || diagnosis == BlockerState.Category.STORIES
        val feedEnabled = BlockerState.feedEnabled.value || diagnosis == BlockerState.Category.FEED
        if (!reelsEnabled && !storiesEnabled && !feedEnabled) return

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (feedEnabled) handleFeedScroll(event)
            return
        }

        if (!reelsEnabled && !storiesEnabled && !diagnosing) return

        val now = System.currentTimeMillis()
        if (now - lastBlockAtMs < BLOCK_COOLDOWN_MS) return
        // Rate-limit tree scans. Instagram emits content events constantly
        // (video playback, loading, animations) and without this brake every
        // one of them would cost a full scan, because the cooldown above only
        // kicks in once a match has actually been found. This is the app's
        // main CPU and battery cost.
        if (now - lastScanAtMs < SCAN_INTERVAL_MS) return
        lastScanAtMs = now

        val root = rootInActiveWindow ?: return
        try {
            if (diagnosing) {
                val ids = mutableSetOf<String>()
                collectVisibleInstagramIds(root, ids)
                BlockerState.recordDiagnosisSnapshot(ids)
            }

            scanSawInstagramId = false
            val match = findMatch(root, reelsEnabled, storiesEnabled)
            updateIdsReadableHealth(matched = match != null)
            if (match == null) return

            val blockerCategory = match.category.state
            val label = match.category.label(this)

            lastBlockAtMs = now
            BlockerState.markVerified(
                applicationContext,
                blockerCategory,
                Instagram.installedVersion(applicationContext),
            )
            BlockerState.recordBlock(applicationContext, "$label (${match.matchType})", match.matchValue)

            // A guided check never acts: the user has to be able to stay on
            // the screen, otherwise they would be bounced away before seeing
            // the outcome.
            if (diagnosing) {
                if (diagnosis == blockerCategory) BlockerState.markDiagnosisMatched()
                Log.i(TAG, "[CHECK] recognised $label (${match.matchValue})")
                return
            }

            if (BlockerState.dryRun.value) {
                Log.i(TAG, "[SIMULATION] would have blocked $label (${match.matchType}: ${match.matchValue})")
                return
            }

            Log.i(TAG, "$label detected (${match.matchType}: ${match.matchValue})")
            when (match.category) {
                Category.REELS -> goToHomeTab(root)
                Category.STORIES -> performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } finally {
            root.recycle()
        }
    }

    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * The category currently under guided check, or null. Closes the session
     * itself once the time is up.
     */
    private fun currentDiagnosis(): BlockerState.Category? {
        val state = BlockerState.diagnosis.value
        if (!state.running) return null
        if (System.currentTimeMillis() > state.endsAtMs) {
            BlockerState.finishDiagnosis()
            return null
        }
        return state.category
    }

    /** Collects the Instagram ids visible on screen during this scan. */
    private fun collectVisibleInstagramIds(
        node: AccessibilityNodeInfo,
        into: MutableSet<String>,
        depth: Int = 0,
    ) {
        if (depth > MAX_TREE_DEPTH) return
        val resourceId = node.viewIdResourceName
        if (!resourceId.isNullOrEmpty() &&
            resourceId.startsWith(INSTAGRAM_ID_PREFIX) &&
            isReallyVisible(node)
        ) {
            into.add(resourceId.removePrefix(INSTAGRAM_ID_PREFIX))
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                collectVisibleInstagramIds(child, into, depth + 1)
            } finally {
                child.recycle()
            }
        }
    }

    /**
     * If scan after scan not a single Instagram identifier can be read, the
     * detection is effectively blind: better to say so than to let the user
     * believe the blocks are live. Several consecutive scans are required to
     * avoid false alarms on transient screens (splash, system dialogs).
     */
    private fun updateIdsReadableHealth(matched: Boolean) {
        if (matched || scanSawInstagramId) {
            consecutiveBlindScans = 0
            BlockerState.setIdsReadable(applicationContext, true)
            return
        }
        consecutiveBlindScans++
        if (consecutiveBlindScans >= BLIND_SCANS_BEFORE_WARNING) {
            BlockerState.setIdsReadable(applicationContext, false)
        }
    }

    /**
     * Decides whether feed scrolling counts as "significant" and, if so,
     * returns the list to the top. Only events whose source is the feed's
     * RecyclerView are considered — carousels and nested lists would
     * otherwise skew the count.
     *
     * The primary signal is the index of the first visible item (fromIndex):
     * immediate and reliable. Accumulated scrolled pixels remain as a
     * secondary signal, but on their own they were slow, because the system
     * coalesces closely spaced events and the discarded deltas are never
     * added up.
     */
    private fun handleFeedScroll(event: AccessibilityEvent) {
        val source = event.source ?: return
        val isFeedList = try {
            source.viewIdResourceName == BlockerState.feedListResourceId.value
        } finally {
            source.recycle()
        }
        if (!isFeedList) return

        val deltaY = event.scrollDeltaY
        if (deltaY != 0) {
            feedScrollAccumulator = (feedScrollAccumulator + deltaY).coerceAtLeast(0)
        }

        val firstVisibleItem = event.fromIndex
        val reason = when {
            firstVisibleItem >= FEED_FIRST_ITEM_LIMIT ->
                getString(R.string.log_reason_first_item, firstVisibleItem)
            feedScrollAccumulator >= FEED_SCROLL_RESET_THRESHOLD_PX ->
                getString(R.string.log_reason_pixels, FEED_SCROLL_RESET_THRESHOLD_PX)
            else -> null
        }
        if (reason == null) return

        val now = System.currentTimeMillis()
        if (now - lastFeedResetAtMs < FEED_RESET_COOLDOWN_MS) return
        lastFeedResetAtMs = now
        feedScrollAccumulator = 0

        BlockerState.markVerified(
            applicationContext,
            BlockerState.Category.FEED,
            Instagram.installedVersion(applicationContext),
        )
        BlockerState.recordBlock(applicationContext, getString(R.string.log_reason_scroll), reason)

        if (currentDiagnosis() != null) {
            if (currentDiagnosis() == BlockerState.Category.FEED) BlockerState.markDiagnosisMatched()
            Log.i(TAG, "[CHECK] recognised feed scrolling ($reason)")
            return
        }

        if (BlockerState.dryRun.value) {
            Log.i(TAG, "[SIMULATION] Feed: significant scrolling ($reason), would have returned to top")
            return
        }

        Log.i(TAG, "Feed: significant scrolling ($reason) -> returning to top")
        if (!jumpFeedToTop()) scrollFeedToTop(0)
    }

    /**
     * Fast path: ask the RecyclerView to jump straight to position 0. It is
     * instant and never pushes past the top, so it cannot trigger
     * pull-to-refresh. Not every list supports the action, hence the
     * step-by-step fallback.
     */
    private fun jumpFeedToTop(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val list = root.findAccessibilityNodeInfosByViewId(BlockerState.feedListResourceId.value).firstOrNull()
                ?: return false
            try {
                val supported = list.actionList.any {
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.id
                }
                if (!supported) return false
                val args = android.os.Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, 0)
                }
                list.performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.id,
                    args,
                )
            } finally {
                list.recycle()
            }
        } finally {
            root.recycle()
        }
    }

    /**
     * Returns the feed list to the top one step at a time, checking each time
     * that the backward scroll action is still available. Stopping the moment
     * the list reaches the top is essential: scrolling backward past the top
     * triggers Instagram's pull-to-refresh (the list sits inside a
     * refreshable_container), which would reload the feed and defeat the
     * block entirely.
     */
    private fun scrollFeedToTop(step: Int) {
        if (step >= FEED_SCROLL_MAX_STEPS) return

        val root = rootInActiveWindow ?: return
        val scrolled = try {
            val list = root.findAccessibilityNodeInfosByViewId(BlockerState.feedListResourceId.value).firstOrNull()
            if (list == null) {
                false
            } else {
                try {
                    val canScrollBack = list.actionList.any {
                        it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    }
                    canScrollBack && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                } finally {
                    list.recycle()
                }
            }
        } finally {
            root.recycle()
        }

        if (scrolled) {
            handler.postDelayed({ scrollFeedToTop(step + 1) }, FEED_SCROLL_STEP_DELAY_MS)
        }
    }

    /**
     * Leaves Reels while staying inside Instagram: clicks the "Home" tab in
     * the navigation bar rather than pressing "back". Pressing back from the
     * Reels tab closes the whole app — Instagram keeps no back stack between
     * its main tabs — and since Instagram reopens on the last tab visited,
     * that produced an endless loop of the app closing itself. If the Home
     * tab cannot be found, back remains as a fallback.
     */
    private fun goToHomeTab(root: AccessibilityNodeInfo) {
        val homeTab = root.findAccessibilityNodeInfosByViewId(HOME_TAB_RESOURCE_ID).firstOrNull()
        if (homeTab != null) {
            homeTab.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            homeTab.recycle()
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    /**
     * Depth-first search through the accessibility tree for a node matching
     * one of the configured indicators for Reels or Stories. Returns the
     * first match found, or null.
     */
    private fun findMatch(
        node: AccessibilityNodeInfo,
        reelsEnabled: Boolean,
        storiesEnabled: Boolean,
        depth: Int = 0,
    ): Match? {
        if (depth > MAX_TREE_DEPTH) return null

        val resourceId = node.viewIdResourceName

        // The node has to be genuinely visible: Instagram keeps the Reels
        // page alive off-screen inside its ViewPager, so
        // clips_viewer_view_pager stays in the tree even after returning to
        // Home. Without this check the match repeated endlessly, sending the
        // user Home over and over and refreshing it every time.
        if (!isReallyVisible(node)) {
            return findMatchInChildren(node, reelsEnabled, storiesEnabled, depth)
        }

        if (!resourceId.isNullOrEmpty()) {
            if (resourceId.startsWith(INSTAGRAM_ID_PREFIX)) scanSawInstagramId = true
            if (storiesEnabled) {
                val hit = BlockerState.storiesResourceKeywords.value.any { resourceId.contains(it, ignoreCase = true) }
                if (hit) return Match(Category.STORIES, "resource-id", resourceId)
            }
            if (reelsEnabled) {
                val hit = BlockerState.resourceKeywords.value.any { resourceId.contains(it, ignoreCase = true) }
                if (hit) return Match(Category.REELS, "resource-id", resourceId)
            }
        }

        if (reelsEnabled && (node.isSelected || node.isChecked)) {
            // EXACT comparison on description/text, not "contains": feed
            // posts that are shared Reels carry descriptions like "Reel by
            // someone", and a substring match fired the block while simply
            // scrolling the Home feed.
            val label = (node.contentDescription ?: node.text)?.toString()?.trim()
            if (!label.isNullOrEmpty()) {
                val hit = BlockerState.textKeywords.value.any { it.equals(label, ignoreCase = true) }
                if (hit) return Match(Category.REELS, "selected-tab", label)
            }
        }

        return findMatchInChildren(node, reelsEnabled, storiesEnabled, depth)
    }

    private fun findMatchInChildren(
        node: AccessibilityNodeInfo,
        reelsEnabled: Boolean,
        storiesEnabled: Boolean,
        depth: Int,
    ): Match? {
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                val result = findMatch(child, reelsEnabled, storiesEnabled, depth + 1)
                if (result != null) return result
            } finally {
                child.recycle()
            }
        }
        return null
    }

    /**
     * True only if the node is actually shown on screen. Beyond
     * isVisibleToUser it checks that the bounds have area and fall within the
     * display, because a ViewPager's off-screen pages can still report
     * themselves as "visible" while being translated away.
     */
    private fun isReallyVisible(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return false
        val screen = screenBounds ?: return true
        return Rect.intersects(bounds, screen)
    }
}
