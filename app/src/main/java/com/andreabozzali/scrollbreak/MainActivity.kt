package com.andreabozzali.scrollbreak

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andreabozzali.scrollbreak.ui.theme.ScrollBreakTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DIAGNOSIS_SECONDS = 40
private const val DEVELOPER_MODE_TAPS = 7

private enum class Section(val titleRes: Int, val icon: ImageVector, val developerOnly: Boolean = false) {
    BLOCKS(R.string.section_blocks, Icons.Outlined.Block),
    VERIFY(R.string.section_verify, Icons.Outlined.HealthAndSafety),
    // Editing identifiers by hand can break the blocks without it looking
    // like anything happened. Ordinary use has the guided check, which
    // repairs them on its own, so this stays behind developer mode.
    ADVANCED(R.string.section_advanced, Icons.Outlined.Tune, developerOnly = true),
    LOG(R.string.section_log, Icons.Outlined.History),
}

class MainActivity : ComponentActivity() {

    /**
     * Applies the chosen language before the activity creates its resources.
     * With the "System" language nothing is touched, so Android's own
     * per-app language picker keeps working.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase, BlockerState.savedLanguage(newBase)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BlockerState.ensureLoaded(applicationContext)

        setContent {
            ScrollBreakTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ScrollBreakApp()
                }
            }
        }
    }
}

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expectedComponent = ComponentName(context, ScrollBreakAccessibilityService::class.java)
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false

    return enabledServices.split(':').any { entry ->
        ComponentName.unflattenFromString(entry) == expectedComponent
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScrollBreakApp() {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val developerMode by BlockerState.developerMode.collectAsStateWithLifecycle()
    var section by remember { mutableStateOf(Section.BLOCKS) }

    // If developer mode is switched off while a restricted section is open,
    // fall back to one that is always available.
    LaunchedEffect(developerMode) {
        if (!developerMode && section.developerOnly) section = Section.BLOCKS
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                DrawerHeader()
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))
                Section.entries.filter { !it.developerOnly || developerMode }.forEach { item ->
                    NavigationDrawerItem(
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(stringResource(item.titleRes)) },
                        selected = item == section,
                        onClick = {
                            section = item
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                LanguageDrawerItem()
                UnlockDelayDrawerItem()
                DeveloperTools()
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(section.titleRes)) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.menu_open))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (section) {
                    Section.BLOCKS -> BlocksSection()
                    Section.VERIFY -> VerifySection()
                    Section.ADVANCED -> AdvancedSection()
                    Section.LOG -> LogSection()
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/**
 * The header hides the way into developer mode: seven taps, as in Android's
 * own settings. It is not a security barrier — it simply keeps a tool out of
 * everyday sight that, left in plain view, would be used to turn the blocks
 * off "just for a second".
 */
@Composable
private fun DrawerHeader() {
    val context = LocalContext.current
    val developerMode by BlockerState.developerMode.collectAsStateWithLifecycle()
    var taps by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (developerMode) return@clickable
                taps++
                val remaining = DEVELOPER_MODE_TAPS - taps
                when {
                    remaining <= 0 -> {
                        taps = 0
                        BlockerState.setDeveloperMode(context, true)
                        Toast.makeText(context, R.string.developer_mode_on, Toast.LENGTH_SHORT).show()
                    }
                    remaining <= 3 -> Toast.makeText(
                        context,
                        context.getString(R.string.developer_mode_countdown, remaining),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .padding(16.dp),
    ) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(stringResource(R.string.drawer_tagline), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LanguageDrawerItem() {
    val context = LocalContext.current
    val language by BlockerState.language.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    NavigationDrawerItem(
        icon = { Icon(Icons.Outlined.Language, contentDescription = null) },
        label = {
            Column {
                Text(stringResource(R.string.language_title))
                Text(stringResource(language.labelRes), style = MaterialTheme.typography.bodySmall)
            }
        },
        selected = false,
        onClick = { showDialog = true },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.language_title)) },
            text = {
                Column {
                    AppLanguage.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = option == language,
                                    onClick = {
                                        showDialog = false
                                        if (option != language) {
                                            BlockerState.setLanguage(context, option)
                                            // Strings are re-read when the
                                            // activity is created.
                                            (context as? Activity)?.recreate()
                                        }
                                    },
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == language, onClick = null)
                            Spacer(modifier = Modifier.height(0.dp))
                            Text(
                                stringResource(option.labelRes),
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

/** Readable label for a duration: seconds below a minute, minutes above. */
@Composable
private fun durationLabel(seconds: Int): String =
    if (seconds < 60) stringResource(R.string.duration_seconds, seconds)
    else stringResource(R.string.duration_minutes, seconds / 60)

/**
 * Picker for the unlock countdown duration. Both the value in force and any
 * scheduled one are shown, so it is always clear what applies now and what
 * will apply later.
 */
@Composable
private fun UnlockDelayDrawerItem() {
    val context = LocalContext.current
    val current by BlockerState.unlockDelaySeconds.collectAsStateWithLifecycle()
    val pending by BlockerState.pendingUnlockDelay.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // While a shortening is pending, keep the countdown fresh and let it
    // mature as soon as it is due, without needing to reopen the app.
    LaunchedEffect(pending) {
        while (pending != null) {
            delay(15_000)
            BlockerState.promotePendingUnlockDelay(context)
            now = System.currentTimeMillis()
        }
    }

    val currentLabel = durationLabel(current)
    val pendingLabel = pending?.let { durationLabel(it.seconds) }
    // The device's own time format, so it respects the 12/24-hour setting.
    val timeFormat = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val effectiveAt = pending?.let { timeFormat.format(java.util.Date(it.effectiveAtMs)) }

    NavigationDrawerItem(
        icon = { Icon(Icons.Outlined.Timer, contentDescription = null) },
        label = {
            Column {
                Text(stringResource(R.string.unlock_delay_title))
                Text(
                    if (pendingLabel != null && effectiveAt != null) {
                        stringResource(R.string.unlock_delay_pending, pendingLabel, effectiveAt)
                    } else {
                        currentLabel
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        selected = false,
        onClick = { showDialog = true },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.unlock_delay_title)) },
            text = {
                Column {
                    BlockerState.UNLOCK_DELAY_OPTIONS.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = option == current,
                                    onClick = {
                                        showDialog = false
                                        BlockerState.setUnlockDelay(context, option)
                                        now = System.currentTimeMillis()
                                    },
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == current, onClick = null)
                            Text(
                                durationLabel(option),
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.unlock_delay_explain),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
private fun DeveloperTools() {
    val context = LocalContext.current
    val developerMode by BlockerState.developerMode.collectAsStateWithLifecycle()
    val dryRun by BlockerState.dryRun.collectAsStateWithLifecycle()
    if (!developerMode) return

    HorizontalDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.dry_run_title), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.dry_run_subtitle), style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = dryRun, onCheckedChange = { BlockerState.setDryRun(context, it) })
    }
    TextButton(
        onClick = {
            BlockerState.setDeveloperMode(context, false)
            Toast.makeText(context, R.string.developer_mode_off, Toast.LENGTH_SHORT).show()
        },
        modifier = Modifier.padding(horizontal = 20.dp),
    ) { Text(stringResource(R.string.developer_mode_disable)) }
}

@Composable
private fun ColumnScope.BlocksSection() {
    val context = LocalContext.current
    var serviceEnabled by remember { mutableStateOf(isAccessibilityServiceEnabled(context)) }
    var instagramVersion by remember { mutableStateOf(Instagram.installedVersion(context)) }

    // The permission and Instagram's version can change outside the app, so
    // both are re-read every time it returns to the foreground.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                serviceEnabled = isAccessibilityServiceEnabled(context)
                instagramVersion = Instagram.installedVersion(context)
                BlockerState.promotePendingUnlockDelay(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val verifiedVersions by BlockerState.verifiedVersions.collectAsStateWithLifecycle()
    val idsReadable by BlockerState.idsReadable.collectAsStateWithLifecycle()
    val reelsEnabled by BlockerState.enabled.collectAsStateWithLifecycle()
    val storiesEnabled by BlockerState.storiesEnabled.collectAsStateWithLifecycle()
    val feedEnabled by BlockerState.feedEnabled.collectAsStateWithLifecycle()
    val dryRun by BlockerState.dryRun.collectAsStateWithLifecycle()
    val unlockDelaySeconds by BlockerState.unlockDelaySeconds.collectAsStateWithLifecycle()
    val today by BlockerState.todayBlocked.collectAsStateWithLifecycle()
    val total by BlockerState.totalBlocked.collectAsStateWithLifecycle()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (serviceEnabled) R.string.accessibility_on else R.string.accessibility_off),
                fontWeight = FontWeight.Bold,
                color = if (serviceEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(stringResource(R.string.accessibility_hint), style = MaterialTheme.typography.bodySmall)
            if (!serviceEnabled) {
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                    Text(stringResource(R.string.accessibility_open_settings))
                }
            }
        }
    }

    HealthBanner(
        serviceEnabled = serviceEnabled,
        idsReadable = idsReadable,
        instagramVersion = instagramVersion,
        unverified = BlockerState.Category.entries.filter { category ->
            val enabled = when (category) {
                BlockerState.Category.REELS -> reelsEnabled
                BlockerState.Category.STORIES -> storiesEnabled
                BlockerState.Category.FEED -> feedEnabled
            }
            enabled && instagramVersion != null && verifiedVersions[category] != instagramVersion
        },
    )

    GuardedBlockToggle(
        title = stringResource(R.string.block_reels_title),
        description = stringResource(R.string.block_reels_desc),
        checked = reelsEnabled,
        status = blockStatus(reelsEnabled, verifiedVersions[BlockerState.Category.REELS], instagramVersion),
        unlockDelaySeconds = unlockDelaySeconds,
        onEnable = { BlockerState.setEnabled(context, true) },
        onConfirmDisable = { BlockerState.setEnabled(context, false) },
    )

    GuardedBlockToggle(
        title = stringResource(R.string.block_stories_title),
        description = stringResource(R.string.block_stories_desc),
        checked = storiesEnabled,
        status = blockStatus(storiesEnabled, verifiedVersions[BlockerState.Category.STORIES], instagramVersion),
        unlockDelaySeconds = unlockDelaySeconds,
        onEnable = { BlockerState.setStoriesEnabled(context, true) },
        onConfirmDisable = { BlockerState.setStoriesEnabled(context, false) },
    )

    GuardedBlockToggle(
        title = stringResource(R.string.block_feed_title),
        description = stringResource(R.string.block_feed_desc),
        checked = feedEnabled,
        status = blockStatus(feedEnabled, verifiedVersions[BlockerState.Category.FEED], instagramVersion),
        unlockDelaySeconds = unlockDelaySeconds,
        onEnable = { BlockerState.setFeedEnabled(context, true) },
        onConfirmDisable = { BlockerState.setFeedEnabled(context, false) },
    )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.stats_title), fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.stats_today, today))
            Text(stringResource(R.string.stats_total, total))
        }
    }

    if (dryRun) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.dry_run_active_title),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(stringResource(R.string.dry_run_active_body), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    Text(stringResource(R.string.privacy_note), style = MaterialTheme.typography.bodySmall)
}

/**
 * The guided check: the user picks a block, goes to Instagram and opens the
 * matching screen. Meanwhile the service watches WITHOUT acting and notes
 * what it sees. If it recognises the screen the block is confirmed;
 * otherwise it offers the candidate identifiers, so the app can be repaired
 * from the phone — no computer, no new build.
 */
@Composable
private fun ColumnScope.VerifySection() {
    val context = LocalContext.current
    val diagnosis by BlockerState.diagnosis.collectAsStateWithLifecycle()
    var secondsLeft by remember { mutableIntStateOf(0) }
    val selectedIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(diagnosis.running, diagnosis.endsAtMs) {
        while (diagnosis.running) {
            val remaining = ((diagnosis.endsAtMs - System.currentTimeMillis()) / 1000).toInt()
            secondsLeft = remaining.coerceAtLeast(0)
            if (remaining <= 0) {
                BlockerState.finishDiagnosis()
                break
            }
            delay(500)
        }
    }

    when {
        diagnosis.running -> {
            val categoryLabel = diagnosis.category?.let { stringResource(it.labelRes) }.orEmpty()
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.verify_running_title, categoryLabel),
                        fontWeight = FontWeight.Bold,
                    )
                    Text(instructionFor(diagnosis.category), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.verify_progress, secondsLeft, diagnosis.snapshots),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (diagnosis.matched) {
                        Text(
                            stringResource(R.string.verify_recognised_live),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(stringResource(R.string.verify_no_intervention), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            context.packageManager.getLaunchIntentForPackage(Instagram.PACKAGE)
                                ?.let { context.startActivity(it) }
                        }) { Text(stringResource(R.string.verify_open_instagram)) }
                        TextButton(onClick = { BlockerState.finishDiagnosis() }) {
                            Text(stringResource(R.string.verify_stop))
                        }
                    }
                }
            }
        }

        diagnosis.finished -> {
            val categoryLabel = diagnosis.category?.let { stringResource(it.labelRes) }.orEmpty()
            val candidates = remember(diagnosis) { diagnosis.candidates() }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (diagnosis.matched) {
                        Text(
                            stringResource(R.string.verify_ok_title, categoryLabel),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(stringResource(R.string.verify_ok_body), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            stringResource(R.string.verify_fail_title, categoryLabel),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            stringResource(
                                if (diagnosis.snapshots == 0) {
                                    R.string.verify_fail_no_screens
                                } else {
                                    R.string.verify_fail_renamed
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        stringResource(R.string.verify_screens_observed, diagnosis.snapshots),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (!diagnosis.matched && candidates.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.verify_candidates_title), fontWeight = FontWeight.Bold)
                        candidates.forEach { id ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = id in selectedIds,
                                    onCheckedChange = { checked ->
                                        if (checked) selectedIds.add(id) else selectedIds.remove(id)
                                    },
                                )
                                Text(id, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Button(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = {
                                diagnosis.category?.let {
                                    BlockerState.addRecognizers(context, it, selectedIds.toList())
                                }
                                selectedIds.clear()
                                BlockerState.clearDiagnosis()
                            },
                        ) { Text(stringResource(R.string.verify_add_recognisers)) }
                    }
                }
            }

            TextButton(onClick = {
                selectedIds.clear()
                BlockerState.clearDiagnosis()
            }) { Text(stringResource(R.string.action_close)) }
        }

        else -> {
            Text(stringResource(R.string.verify_intro), style = MaterialTheme.typography.bodySmall)
            BlockerState.Category.entries.forEach { category ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(category.labelRes), fontWeight = FontWeight.Bold)
                        Text(instructionFor(category), style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            selectedIds.clear()
                            BlockerState.startDiagnosis(category, DIAGNOSIS_SECONDS * 1000L)
                        }) { Text(stringResource(R.string.verify_now)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun instructionFor(category: BlockerState.Category?): String = when (category) {
    BlockerState.Category.REELS -> stringResource(R.string.verify_instr_reels)
    BlockerState.Category.STORIES -> stringResource(R.string.verify_instr_stories)
    BlockerState.Category.FEED -> stringResource(R.string.verify_instr_feed)
    null -> ""
}

@Composable
private fun ColumnScope.AdvancedSection() {
    val context = LocalContext.current

    val resourceKeywords by BlockerState.resourceKeywords.collectAsStateWithLifecycle()
    val textKeywords by BlockerState.textKeywords.collectAsStateWithLifecycle()
    val storiesResourceKeywords by BlockerState.storiesResourceKeywords.collectAsStateWithLifecycle()
    val feedListResourceId by BlockerState.feedListResourceId.collectAsStateWithLifecycle()

    var resourceField by remember(resourceKeywords) { mutableStateOf(resourceKeywords.joinToString(", ")) }
    var textField by remember(textKeywords) { mutableStateOf(textKeywords.joinToString(", ")) }
    var storiesResourceField by remember(storiesResourceKeywords) { mutableStateOf(storiesResourceKeywords.joinToString(", ")) }
    var feedListField by remember(feedListResourceId) { mutableStateOf(feedListResourceId) }
    var savedMessageVisible by remember { mutableStateOf(false) }

    LaunchedEffect(savedMessageVisible) {
        if (savedMessageVisible) {
            delay(2000)
            savedMessageVisible = false
        }
    }

    Text(stringResource(R.string.advanced_intro), style = MaterialTheme.typography.bodySmall)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.category_reels), fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = resourceField,
                onValueChange = { resourceField = it },
                label = { Text(stringResource(R.string.advanced_reels_ids)) },
                supportingText = { Text(stringResource(R.string.advanced_comma_separated)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = textField,
                onValueChange = { textField = it },
                label = { Text(stringResource(R.string.advanced_reels_labels)) },
                supportingText = { Text(stringResource(R.string.advanced_comma_separated)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.category_stories), fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = storiesResourceField,
                onValueChange = { storiesResourceField = it },
                label = { Text(stringResource(R.string.advanced_stories_ids)) },
                supportingText = { Text(stringResource(R.string.advanced_comma_separated)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.category_feed), fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = feedListField,
                onValueChange = { feedListField = it },
                label = { Text(stringResource(R.string.advanced_feed_list)) },
                supportingText = { Text(stringResource(R.string.advanced_single_id)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = {
            BlockerState.setResourceKeywords(context, resourceField.toKeywordList())
            BlockerState.setTextKeywords(context, textField.toKeywordList())
            BlockerState.setStoriesResourceKeywords(context, storiesResourceField.toKeywordList())
            BlockerState.setFeedListResourceId(context, feedListField)
            savedMessageVisible = true
        }) { Text(stringResource(R.string.advanced_save)) }
        TextButton(onClick = {
            resourceField = BlockerState.DEFAULT_RESOURCE_KEYWORDS.joinToString(", ")
            textField = BlockerState.DEFAULT_TEXT_KEYWORDS.joinToString(", ")
            storiesResourceField = BlockerState.DEFAULT_STORIES_RESOURCE_KEYWORDS.joinToString(", ")
            feedListField = BlockerState.DEFAULT_FEED_LIST_RESOURCE_ID
        }) { Text(stringResource(R.string.advanced_restore_defaults)) }
        if (savedMessageVisible) {
            Text(
                stringResource(R.string.advanced_saved),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ColumnScope.LogSection() {
    val debugLog by BlockerState.debugLog.collectAsStateWithLifecycle()
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Text(stringResource(R.string.log_intro), style = MaterialTheme.typography.bodySmall)

    if (debugLog.isEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.log_empty),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            debugLog.forEachIndexed { index, entry ->
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(entry.matchType, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        Text(formatter.format(Date(entry.timestamp)), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(entry.matchValue, style = MaterialTheme.typography.bodySmall)
                }
                if (index != debugLog.lastIndex) HorizontalDivider()
            }
        }
    }
}

private fun String.toKeywordList(): List<String> =
    split(",").map { it.trim() }.filter { it.isNotEmpty() }

private enum class BlockStatus(val labelRes: Int) {
    OFF(0),
    VERIFIED(R.string.status_verified),
    UNVERIFIED(R.string.status_unverified),
}

/**
 * A block counts as "working" only once it has produced a real detection on
 * the currently installed version of Instagram. After an Instagram update it
 * reverts to "needs checking": the internal identifiers may have changed, and
 * there is no way to know until it is seen working again.
 */
private fun blockStatus(enabled: Boolean, verifiedVersion: String?, currentVersion: String?): BlockStatus = when {
    !enabled -> BlockStatus.OFF
    currentVersion != null && verifiedVersion == currentVersion -> BlockStatus.VERIFIED
    else -> BlockStatus.UNVERIFIED
}

/**
 * An honest banner about the health of detection. It says plainly when the
 * app cannot guarantee the blocks are working, rather than letting the user
 * assume all is well just because the switches are on.
 */
@Composable
private fun ColumnScope.HealthBanner(
    serviceEnabled: Boolean,
    idsReadable: Boolean,
    instagramVersion: String?,
    unverified: List<BlockerState.Category>,
) {
    // map is inline (so @Composable calls are allowed); joinToString with a
    // transform is not.
    val unverifiedLabels = unverified.map { stringResource(it.labelRes) }.joinToString(", ")
    val (title, body) = when {
        instagramVersion == null ->
            stringResource(R.string.health_no_instagram_title) to
                stringResource(R.string.health_no_instagram_body)
        !serviceEnabled -> return
        !idsReadable ->
            stringResource(R.string.health_blind_title) to stringResource(R.string.health_blind_body)
        unverified.isNotEmpty() ->
            stringResource(R.string.health_unverified_title) to
                stringResource(R.string.health_unverified_body, unverifiedLabels, instagramVersion)
        else -> return
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * A switch with "friction" on the way out: turning a block on is immediate,
 * turning it off means waiting out a countdown and then confirming in a
 * dialog. The point is to prevent switching a block off on impulse in the
 * moment of temptation, when it would be far too easy to kill it and reopen
 * Reels.
 */
@Composable
private fun GuardedBlockToggle(
    title: String,
    description: String,
    checked: Boolean,
    status: BlockStatus,
    unlockDelaySeconds: Int,
    onEnable: () -> Unit,
    onConfirmDisable: () -> Unit,
) {
    var pendingUnlock by remember { mutableStateOf(false) }
    var secondsLeft by remember(unlockDelaySeconds) { mutableIntStateOf(unlockDelaySeconds) }
    var showConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(pendingUnlock) {
        if (!pendingUnlock) return@LaunchedEffect
        for (s in unlockDelaySeconds downTo 1) {
            secondsLeft = s
            delay(1000)
        }
        pendingUnlock = false
        showConfirmDialog = true
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold)
                    Text(description, style = MaterialTheme.typography.bodySmall)
                    if (status != BlockStatus.OFF) {
                        Text(
                            stringResource(status.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (status == BlockStatus.VERIFIED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                    }
                }
                Switch(
                    checked = checked,
                    onCheckedChange = { newValue ->
                        if (newValue) {
                            pendingUnlock = false
                            onEnable()
                        } else if (!pendingUnlock) {
                            secondsLeft = unlockDelaySeconds
                            pendingUnlock = true
                        }
                    },
                )
            }
            if (pendingUnlock) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        // Above a minute, switch to m:ss — "Unlocking in
                        // 300s" would be unreadable for the longer timers.
                        if (secondsLeft >= 60) {
                            stringResource(R.string.unlock_countdown_long, secondsLeft / 60, secondsLeft % 60)
                        } else {
                            stringResource(R.string.unlock_countdown, secondsLeft)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { pendingUnlock = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text(stringResource(R.string.unlock_confirm_title)) },
            text = { Text(stringResource(R.string.unlock_confirm_text, title)) },
            confirmButton = {
                TextButton(onClick = {
                    showConfirmDialog = false
                    onConfirmDisable()
                }) { Text(stringResource(R.string.unlock_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
