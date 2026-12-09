package com.gestura.app

import androidx.compose.runtime.DisposableEffect
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    scroll: ScrollState,
    appBar: TopAppBarState,
    status: AppStatus,
    onOpenAccessibility: () -> Unit,
    onAddTile: (() -> Unit)?,
    onLockNow: () -> Unit,
    onRemindChanged: (Boolean) -> Unit,
    onDismissChecks: () -> Unit,
    onOpenExclusions: () -> Unit,
    onOpenFeature: (Feature) -> Unit,
    onReportByEmail: () -> Unit,
    onReportOnGitHub: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs.of(context) }
    var haptics by remember { mutableStateOf(Prefs.haptics(context)) }
    var fade by remember { mutableStateOf(Prefs.fade(context)) }
    var remind by remember { mutableStateOf(Prefs.remind(context)) }
    val doubleTapOn = featureOn(Feature.DOUBLE_TAP)
    val homeEnabled = Prefs.homeEnabled(context) && doubleTapOn
    val lockScreenEnabled = Prefs.lockScreen(context) && doubleTapOn

    var showDisclosure by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(appBar)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(insets)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            StatusCard(
                status = status,
                anyEnabled = doubleTapOn || gesturesOn(context) > 0,
                onTurnOn = { showDisclosure = true },
                onOpenSettings = onOpenAccessibility,
            )

            if (status.conflict) ConflictCard(onOpenSettings = onOpenAccessibility)

            if (status.touchExploration) {
                NoticeCard(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.talkback_title),
                    body = stringResource(R.string.talkback_body),
                    content = onAddTile?.let { add ->
                        {
                            FilledTonalButton(onClick = add) { Text(stringResource(R.string.more_tile)) }
                        }
                    },
                )
            }

            val checks = buildList {
                if (homeEnabled) add(Check(R.string.check_home, status.homeChecked))
                if (lockScreenEnabled) add(Check(R.string.check_lock_screen, status.lockScreenChecked))
                if (homeEnabled) add(Check(R.string.check_drawer, status.drawerChecked))
            }
            if (status.serviceOn && !status.serviceStopped && !status.checksDismissed &&
                checks.any { !it.done }
            ) {
                QuickCheckCard(checks = checks, onDismiss = onDismissChecks)
            }

            // Every gesture, grouped like Android's own Settings > System > Gestures.
            Feature.Section.entries.filter { it != Feature.Section.SETTINGS }.forEach { section ->
                Section(stringResource(section.title)) {
                    Feature.entries.filter { it.section == section }.forEach { feature ->
                        HubRow(feature, onOpen = { onOpenFeature(feature) })
                    }
                }
            }

            Section(stringResource(R.string.gestures_section_settings)) {
                SwitchRow(
                    title = stringResource(R.string.setting_haptics),
                    subtitle = stringResource(R.string.setting_haptics_sub),
                    checked = haptics,
                ) {
                    haptics = it
                    prefs.edit().putBoolean(Prefs.KEY_HAPTICS, it).apply()
                }
                SwitchRow(
                    title = stringResource(R.string.setting_fade),
                    subtitle = stringResource(R.string.setting_fade_sub),
                    checked = fade,
                ) {
                    fade = it
                    prefs.edit().putBoolean(Prefs.KEY_FADE, it).apply()
                }
                HubRow(Feature.POCKET, onOpen = { onOpenFeature(Feature.POCKET) })
                ExcludedAppsRow(onOpenExclusions)
            }

            Section(stringResource(R.string.section_more)) {
                SwitchRow(
                    title = stringResource(R.string.setting_remind),
                    subtitle = stringResource(R.string.setting_remind_sub),
                    checked = remind,
                ) {
                    remind = it
                    prefs.edit().putBoolean(Prefs.KEY_REMIND, it).apply()
                    onRemindChanged(it)
                }
                if (onAddTile != null) {
                    ActionRow(
                        title = stringResource(R.string.more_tile),
                        subtitle = stringResource(R.string.more_tile_sub),
                        action = stringResource(R.string.more_tile_btn),
                        onClick = onAddTile,
                    )
                }
                ActionRow(
                    title = stringResource(R.string.more_lock),
                    subtitle = stringResource(R.string.more_lock_sub),
                    action = stringResource(R.string.more_lock_btn),
                    enabled = status.serviceOn && !status.serviceStopped,
                    onClick = onLockNow,
                )
                ActionRow(
                    title = stringResource(R.string.more_feedback),
                    subtitle = stringResource(R.string.more_feedback_sub),
                    action = stringResource(R.string.more_feedback_btn),
                    onClick = { showReport = true },
                )
            }

            PrivacyNote()
        }
    }

    if (showReport) {
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text(stringResource(R.string.more_feedback)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.feedback_choose))
                    FilledTonalButton(
                        onClick = { showReport = false; onReportByEmail() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.feedback_email)) }
                    FilledTonalButton(
                        onClick = { showReport = false; onReportOnGitHub() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.feedback_github)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showReport = false }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }

    if (showDisclosure) {
        DisclosureDialog(
            onAgree = {
                showDisclosure = false
                onOpenAccessibility()
            },
            onDecline = { showDisclosure = false },
        )
    }
}

/** Apps where the status-bar strip, edge handles and floating button stay out of the way. */
@Composable
private fun ExcludedAppsRow(onOpen: () -> Unit) {
    val context = LocalContext.current
    val excludedCount = Prefs.excludedApps(context).size
    PickerRow(
        title = stringResource(R.string.setting_excluded),
        value = when {
            Prefs.ignoreGames(context) && excludedCount > 0 ->
                pluralStringResource(R.plurals.setting_excluded_games_and, excludedCount, excludedCount)
            Prefs.ignoreGames(context) -> stringResource(R.string.setting_excluded_games)
            excludedCount > 0 -> pluralStringResource(R.plurals.setting_excluded_count, excludedCount, excludedCount)
            else -> stringResource(R.string.setting_excluded_none)
        },
        onClick = onOpen,
    )
}

/** The double-tap page: where it works, what it does, and how fast. */
@Composable
internal fun DoubleTapOptions(onOpenExclusions: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.of(context) }
    var homeEnabled by remember { mutableStateOf(Prefs.homeEnabled(context)) }
    var lockScreenEnabled by remember { mutableStateOf(Prefs.lockScreen(context)) }
    var statusBar by remember { mutableStateOf(Prefs.statusBar(context)) }
    var timeout by remember { mutableIntStateOf(Prefs.timeout(context).toInt()) }
    var doubleAction by remember { mutableStateOf(Prefs.doubleAction(context)) }
    var tripleAction by remember { mutableStateOf(Prefs.tripleAction(context)) }
    var picking by remember { mutableStateOf<ActionSlot?>(null) }

    // The page's main switch changes all three at once; follow it.
    DisposableEffect(Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                Prefs.KEY_HOME -> homeEnabled = Prefs.homeEnabled(context)
                Prefs.KEY_LOCK_SCREEN -> lockScreenEnabled = Prefs.lockScreen(context)
                Prefs.KEY_STATUS_BAR -> statusBar = Prefs.statusBar(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    Section(stringResource(R.string.section_where)) {
        SwitchRow(
            title = stringResource(R.string.setting_home),
            subtitle = stringResource(R.string.setting_home_sub),
            checked = homeEnabled,
        ) {
            homeEnabled = it
            prefs.edit().putBoolean(Prefs.KEY_HOME, it).apply()
        }
        SwitchRow(
            title = stringResource(R.string.setting_lock_screen),
            subtitle = stringResource(R.string.setting_lock_screen_sub),
            checked = lockScreenEnabled,
        ) {
            lockScreenEnabled = it
            prefs.edit().putBoolean(Prefs.KEY_LOCK_SCREEN, it).apply()
        }
        SwitchRow(
            title = stringResource(R.string.setting_status_bar),
            subtitle = stringResource(R.string.setting_status_bar_sub),
            checked = statusBar,
        ) {
            statusBar = it
            prefs.edit().putBoolean(Prefs.KEY_STATUS_BAR, it).apply()
        }
        if (statusBar) ExcludedAppsRow(onOpenExclusions)
    }

    Section(stringResource(R.string.section_actions)) {
        PickerRow(
            title = stringResource(R.string.setting_double_action),
            value = actionLabel(doubleAction),
            onClick = { picking = ActionSlot.DOUBLE },
        )
        PickerRow(
            title = stringResource(R.string.setting_triple_action),
            value = actionLabel(tripleAction),
            hint = if (!tripleAction.isNone) stringResource(R.string.setting_triple_hint) else null,
            onClick = { picking = ActionSlot.TRIPLE },
        )
        SpeedSlider(timeout) {
            timeout = it
            prefs.edit().putInt(Prefs.KEY_TIMEOUT, it).apply()
        }
    }

    Section(stringResource(R.string.section_practice)) {
        Text(
            text = stringResource(R.string.practice_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        PracticePad(timeoutMs = timeout)
    }

    picking?.let { slot ->
        ActionPickerSheet(
            title = stringResource(
                if (slot == ActionSlot.DOUBLE) R.string.setting_double_action
                else R.string.setting_triple_action
            ),
            allowNone = slot == ActionSlot.TRIPLE,
            selected = if (slot == ActionSlot.DOUBLE) doubleAction else tripleAction,
            onPick = { choice ->
                if (slot == ActionSlot.DOUBLE) {
                    doubleAction = choice
                    GesturePrefs.setAction(context, Prefs.DOUBLE_TAP, choice)
                } else {
                    tripleAction = choice
                    GesturePrefs.setAction(context, Prefs.TRIPLE_TAP, choice)
                }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

private enum class ActionSlot { DOUBLE, TRIPLE }

private data class Check(val label: Int, val done: Boolean)

// ---- Status -----------------------------------------------------------------

@Composable
private fun StatusCard(
    status: AppStatus,
    anyEnabled: Boolean,
    onTurnOn: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val good = status.serviceOn && !status.serviceStopped
    val container by animateColorAsState(
        if (good) scheme.primaryContainer else scheme.errorContainer, label = "status-bg"
    )
    val content = if (good) scheme.onPrimaryContainer else scheme.onErrorContainer

    data class Look(val icon: ImageVector, val title: Int, val body: Int)
    val look = when {
        !status.serviceOn -> Look(Icons.Filled.Warning, R.string.status_off_title, R.string.status_off_body)
        status.serviceStopped -> Look(Icons.Filled.Refresh, R.string.status_stopped_title, R.string.status_stopped_body)
        !anyEnabled -> Look(Icons.Filled.Lock, R.string.status_paused_title, R.string.status_paused_body)
        else -> Look(Icons.Filled.CheckCircle, R.string.status_on_title, R.string.status_on_body)
    }

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .animateContentSize()
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(content.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(look.icon, contentDescription = null, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(look.title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(look.body), style = MaterialTheme.typography.bodyLarge)

            if (!good) {
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = if (status.serviceOn) onOpenSettings else onTurnOn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.error,
                        contentColor = scheme.onError,
                    ),
                ) { Text(stringResource(R.string.status_off_button)) }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.status_off_steps),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun ConflictCard(onOpenSettings: () -> Unit) {
    NoticeCard(
        icon = Icons.Filled.Info,
        title = stringResource(R.string.conflict_title),
        body = stringResource(R.string.conflict_body),
    ) {
        FilledTonalButton(onClick = onOpenSettings) {
            Text(stringResource(R.string.conflict_button))
        }
    }
}

@Composable
private fun QuickCheckCard(checks: List<Check>, onDismiss: () -> Unit) {
    NoticeCard(
        icon = Icons.Filled.CheckCircle,
        title = stringResource(R.string.check_title),
        body = stringResource(R.string.check_body),
    ) {
        checks.forEach { check ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                if (check.done) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                } else {
                    Box(
                        Modifier
                            .size(20.dp)
                            .padding(2.dp)
                            .border(2.dp, MaterialTheme.colorScheme.onTertiaryContainer, CircleShape)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(stringResource(check.label), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.check_dismiss)) }
    }
}

@Composable
internal fun NoticeCard(
    icon: ImageVector,
    title: String,
    body: String,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = scheme.tertiaryContainer,
            contentColor = scheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (content != null) {
                    Spacer(Modifier.height(12.dp))
                    content()
                }
            }
        }
    }
}

// ---- Dialogs ----------------------------------------------------------------

/** What Gestura's accessibility access is used for. Shown before the user turns it on. */
@Composable
internal fun DisclosureBody() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.disclosure_intro))
        Text(stringResource(R.string.disclosure_uses))
        Text(stringResource(R.string.disclosure_apps))
        Text(stringResource(R.string.disclosure_gestures))
        Text(stringResource(R.string.disclosure_recents))
        Text(stringResource(R.string.disclosure_never))
    }
}

/** Prominent disclosure shown before sending the user to accessibility settings. */
@Composable
internal fun DisclosureDialog(onAgree: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        icon = { Icon(Icons.Filled.Info, contentDescription = null) },
        title = { Text(stringResource(R.string.disclosure_title)) },
        text = { DisclosureBody() },
        confirmButton = {
            TextButton(onClick = onAgree) { Text(stringResource(R.string.disclosure_agree)) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(stringResource(R.string.disclosure_decline)) }
        },
    )
}

// ---- Building blocks --------------------------------------------------------

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 8.dp), content = content)
        }
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onChange,
        ),
    )
}

@Composable
internal fun PickerRow(title: String, value: String, hint: String? = null, onClick: () -> Unit) {
    ListItem(
        content = { Text(title) },
        supportingContent = {
            Column {
                Text(value, color = MaterialTheme.colorScheme.primary)
                if (hint != null) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
internal fun ActionRow(
    title: String,
    subtitle: String,
    action: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = {
            FilledTonalButton(onClick = onClick, enabled = enabled) { Text(action) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SpeedSlider(timeoutMs: Int, onChange: (Int) -> Unit) {
    val range = Prefs.MIN_TIMEOUT..Prefs.MAX_TIMEOUT
    val steps = (Prefs.MAX_TIMEOUT - Prefs.MIN_TIMEOUT) / Prefs.TIMEOUT_STEP - 1

    val label = stringResource(R.string.setting_speed)
    val valueText = stringResource(R.string.setting_speed_value, timeoutMs)

    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        val sliderState = rememberSliderState(
            value = timeoutMs.toFloat(),
            steps = steps,
            trackRange = range.first.toFloat()..range.last.toFloat(),
        )
        sliderState.value = timeoutMs.toFloat() // follow external changes
        Slider(
            state = sliderState,
            onValueChange = { v ->
                val snapped = (v / Prefs.TIMEOUT_STEP).roundToInt() * Prefs.TIMEOUT_STEP
                onChange(snapped.coerceIn(range))
            },
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = valueText
            },
        )
        Row {
            Text(
                stringResource(R.string.setting_speed_fast),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.setting_speed_slow),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---- Practice pad -----------------------------------------------------------

private sealed interface PadState {
    data object Idle : PadState
    data object Waiting : PadState
    data class Hit(val gapMs: Long) : PadState
    data class TooSlow(val gapMs: Long) : PadState
}

/** Uses the same timing rule as the real detector so users can tune the speed. */
@Composable
internal fun PracticePad(timeoutMs: Int) {
    var lastDownAt by remember { mutableLongStateOf(0L) }
    var state by remember { mutableStateOf<PadState>(PadState.Idle) }

    LaunchedEffect(state) {
        if (state is PadState.Hit || state is PadState.TooSlow) {
            delay(1800)
            state = PadState.Idle
        }
    }

    val scheme = MaterialTheme.colorScheme
    val hit = state is PadState.Hit
    val bg by animateColorAsState(
        if (hit) scheme.primary else scheme.surfaceContainerHighest, label = "pad-bg"
    )
    val fg = if (hit) scheme.onPrimary else scheme.onSurfaceVariant

    val (icon: ImageVector, message: String) = when (val s = state) {
        PadState.Idle -> Icons.Filled.Lock to stringResource(R.string.practice_idle)
        PadState.Waiting -> Icons.Filled.Lock to stringResource(R.string.practice_waiting)
        is PadState.Hit -> Icons.Filled.CheckCircle to
            stringResource(R.string.practice_hit, s.gapMs)
        is PadState.TooSlow -> Icons.Filled.Info to
            stringResource(R.string.practice_slow, s.gapMs)
    }

    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .heightIn(min = 168.dp) // grows with large fonts instead of clipping
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            // TalkBack reads the result aloud as it changes.
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .pointerInput(timeoutMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val now = down.uptimeMillis
                    val gap = now - lastDownAt
                    state = when {
                        lastDownAt != 0L && gap <= timeoutMs -> {
                            lastDownAt = 0L
                            PadState.Hit(gap)
                        }
                        lastDownAt != 0L && gap <= timeoutMs + 500 -> {
                            lastDownAt = now
                            PadState.TooSlow(gap)
                        }
                        else -> {
                            lastDownAt = now
                            PadState.Waiting
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 24.dp),
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                message,
                color = fg,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }
}

// ---- Footer -----------------------------------------------------------------

@Composable
private fun PrivacyNote() {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            Icons.Filled.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
