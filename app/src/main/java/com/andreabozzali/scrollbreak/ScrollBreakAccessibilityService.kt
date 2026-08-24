package com.andreabozzali.scrollbreak

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Rileva quando, dentro l'app ufficiale di Instagram, l'utente si trova su
 * Reel, Storie o Feed principale (categorie attivabili singolarmente) e
 * reagisce di conseguenza:
 *  - Reel: torna al tab Home di Instagram.
 *  - Storie: chiude il visualizzatore con "indietro".
 *  - Feed: NON viene bloccato subito. Si accumula lo scroll verso il basso
 *    e, superata una soglia, la lista torna in cima a piccoli passi
 *    programmatici, fermandosi appena la lista è in cima per non far
 *    scattare il pull-to-refresh di Instagram.
 *
 * Instagram non espone un'API pubblica per questo, quindi la rilevazione si
 * basa sull'albero di accessibilità della UI, con resource-id confermati da
 * dump reali della UI (vedi i commenti in [BlockerState]).
 *
 * NB: il servizio deve dichiarare flagReportViewIds nel suo config XML,
 * altrimenti Android non popola viewIdResourceName e tutta la rilevazione
 * basata sugli id resta silenziosamente inattiva.
 *
 * Instagram cambia frequentemente i resource-id con gli aggiornamenti
 * dell'app: le parole chiave sono perciò configurabili dalla UI (vedi
 * [BlockerState]) e la schermata di debug nell'app mostra gli ultimi match
 * per permettere di aggiustarle senza ricompilare.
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
        Log.i(TAG, "Servizio connesso")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != INSTAGRAM_PACKAGE) return
        BlockerState.ensureLoaded(applicationContext)

        val diagnosis = currentDiagnosis()
        val diagnosing = diagnosis != null

        // Durante la verifica guidata si osserva anche una categoria
        // disattivata: serve proprio a capire se saprebbe riconoscerla.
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
        // Limita la frequenza delle scansioni dell'albero: Instagram emette
        // eventi di contenuto in continuazione (video, caricamenti,
        // animazioni) e senza questo freno si farebbe una scansione completa
        // per ognuno, visto che il cooldown sopra scatta solo quando un
        // match viene trovato davvero. È la voce di costo principale
        // dell'app in termini di CPU/batteria.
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

            // Durante la verifica non si interviene: l'utente deve poter
            // restare sulla schermata, altrimenti verrebbe sbalzato via
            // prima di poter vedere l'esito.
            if (diagnosing) {
                if (diagnosis == blockerCategory) BlockerState.markDiagnosisMatched()
                Log.i(TAG, "[VERIFICA] riconosciuto $label (${match.matchValue})")
                return
            }

            if (BlockerState.dryRun.value) {
                Log.i(TAG, "[SIMULAZIONE] avrei bloccato $label (${match.matchType}: ${match.matchValue})")
                return
            }

            Log.i(TAG, "$label rilevato (${match.matchType}: ${match.matchValue})")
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
     * Categoria attualmente sotto verifica guidata, o null. Chiude da sé la
     * sessione quando il tempo è scaduto.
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

    /** Raccoglie gli id di Instagram visibili sullo schermo in questa scansione. */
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
     * Se scansione dopo scansione non si riesce a leggere nemmeno un
     * identificatore di Instagram, il rilevamento è di fatto cieco: meglio
     * dirlo all'utente che lasciargli credere che i blocchi siano attivi.
     * Serve una serie di scansioni consecutive per evitare falsi allarmi su
     * schermate transitorie (splash, dialog di sistema).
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
     * Decide se lo scroll del feed è "significativo" e in tal caso riporta
     * la lista in cima. Vengono considerati solo gli eventi la cui sorgente
     * è la RecyclerView del feed, altrimenti caroselli e liste annidate
     * falserebbero il conteggio.
     *
     * Il segnale principale è l'indice del primo elemento visibile
     * (fromIndex): è immediato e affidabile. L'accumulo dei pixel scorsi
     * resta come segnale secondario, ma da solo era lento perché il sistema
     * accorpa gli eventi ravvicinati e i delta scartati non vengono sommati.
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
            Log.i(TAG, "[VERIFICA] riconosciuto scroll del Feed ($reason)")
            return
        }

        if (BlockerState.dryRun.value) {
            Log.i(TAG, "[SIMULAZIONE] Feed: scroll significativo ($reason), avrei riportato in cima")
            return
        }

        Log.i(TAG, "Feed: scroll significativo ($reason) -> torno in cima")
        if (!jumpFeedToTop()) scrollFeedToTop(0)
    }

    /**
     * Tentativo veloce: chiede alla RecyclerView di saltare direttamente
     * alla posizione 0. È istantaneo e non passa dalla cima "spingendo",
     * quindi non innesca il pull-to-refresh. Non tutte le liste supportano
     * l'azione, da cui il ripiego sullo scroll a passi.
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
     * Riporta la lista del feed in cima un passo alla volta, verificando
     * ogni volta che l'azione di scroll all'indietro sia ancora disponibile.
     * Fermarsi appena la lista è in cima è essenziale: continuare a
     * scorrere all'indietro oltre la cima fa scattare il pull-to-refresh di
     * Instagram (la lista sta dentro un refreshable_container), che
     * ricaricherebbe il feed vanificando il blocco.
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
     * Esce dai Reel restando dentro Instagram: clicca il tab "Home" della
     * barra di navigazione invece di premere "indietro". Premere "indietro"
     * dalla scheda Reel chiude l'intera app (Instagram non ha un back-stack
     * tra i tab principali), e siccome Instagram riapre l'ultima scheda
     * vista, questo causava un loop di chiusure continue. Se il tab Home
     * non viene trovato, il back resta come ripiego.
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
     * Ricerca in profondità nell'albero di accessibilità un nodo che
     * corrisponda a uno degli indicatori configurati per Reel o Storie.
     * Ritorna il primo match trovato oppure null.
     */
    private fun findMatch(
        node: AccessibilityNodeInfo,
        reelsEnabled: Boolean,
        storiesEnabled: Boolean,
        depth: Int = 0,
    ): Match? {
        if (depth > MAX_TREE_DEPTH) return null

        val resourceId = node.viewIdResourceName

        // Il nodo deve essere davvero visibile: Instagram tiene la pagina
        // Reel viva fuori schermo dentro il ViewPager, quindi
        // clips_viewer_view_pager resta nell'albero anche dopo il ritorno
        // alla Home. Senza questo controllo il match si ripeteva all'infinito
        // e ogni volta rimandava alla Home, aggiornandola in continuazione.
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
            // Confronto ESATTO su descrizione/testo, non "contiene": i post
            // del feed che sono Reel condivisi hanno descrizioni tipo
            // "Reel di tizio", e con un match per sottostringa facevano
            // scattare il blocco mentre si scorreva la Home.
            val label = (node.contentDescription ?: node.text)?.toString()?.trim()
            if (!label.isNullOrEmpty()) {
                val hit = BlockerState.textKeywords.value.any { it.equals(label, ignoreCase = true) }
                if (hit) return Match(Category.REELS, "tab-selezionato", label)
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
     * Vero solo se il nodo è effettivamente mostrato sullo schermo: oltre a
     * isVisibleToUser si controlla che i bounds abbiano area e ricadano
     * nello schermo, perché le pagine fuori schermo di un ViewPager possono
     * comunque risultare "visibili" pur essendo traslate via.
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
