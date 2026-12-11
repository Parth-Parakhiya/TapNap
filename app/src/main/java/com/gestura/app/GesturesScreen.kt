package com.gestura.app

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.gestura.app.island.IslandFitPreview
import com.gestura.app.island.IslandListener
import com.gestura.app.island.IslandSize
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---- reading settings live -------------------------------------------------------------

/** A setting's value that updates whenever it changes (here, in another screen or in the service). */
@Composable
private fun <T> rememberPref(vararg keys: String, read: (Context) -> T): T {
    val context = LocalContext.current
    var value by remember(*keys) { mutableStateOf(read(context)) }
    DisposableEffect(*keys) {
        val prefs = Prefs.of(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in keys) value = read(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        value = read(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
private fun prefOn(key: String) = rememberPref(key) { GesturePrefs.on(it, key) }

/** Whether a gesture's switch is on; double-tap is on if it works anywhere. */
@Composable
internal fun featureOn(feature: Feature): Boolean = when {
    feature == Feature.DOUBLE_TAP -> rememberPref(*Prefs.DOUBLE_TAP_KEYS) { Prefs.doubleTapOn(it) }
    feature.hasSwitch -> prefOn(feature.onKey)
    else -> false
}

internal fun setFeatureOn(context: Context, feature: Feature, on: Boolean) {
    if (feature == Feature.DOUBLE_TAP) Prefs.setDoubleTap(context, on) else context.put(feature.onKey, on)
}

@Composable
private fun prefInt(key: String) = rememberPref(key) { GesturePrefs.int(it, key) }

@Composable
private fun prefAction(slot: Slot) = rememberPref(slot.key) { GesturePrefs.action(it, slot) }

private fun Context.put(key: String, value: Boolean) = Prefs.of(this).edit().putBoolean(key, value).apply()
private fun Context.put(key: String, value: Int) = Prefs.of(this).edit().putInt(key, value).apply()
private fun Context.put(key: String, value: String) = Prefs.of(this).edit().putString(key, value).apply()

private fun isPixel() = Build.MANUFACTURER.equals("Google", ignoreCase = true)

private fun Context.hasSensor(type: Int, wakeUp: Boolean = false) =
    getSystemService(SensorManager::class.java).getDefaultSensor(type, wakeUp) != null

/** The action shown under a gesture's name in the list when it's on. */
private fun Feature.primarySlot(): Slot? = when (this) {
    Feature.DOUBLE_TAP -> Prefs.DOUBLE_TAP
    Feature.CHOP -> GesturePrefs.CHOP
    Feature.TWIST -> GesturePrefs.TWIST
    Feature.BACK_TAP -> GesturePrefs.BACK_TAP_DOUBLE
    Feature.SHAKE -> GesturePrefs.SHAKE
    Feature.WAVE -> GesturePrefs.WAVE
    Feature.VOLUME -> GesturePrefs.VOLUME_UP_HOLD
    Feature.BUBBLE -> GesturePrefs.BUBBLE_TAP
    else -> null
}

/** How many gestures are on (for the main screen). */
fun gesturesOn(context: Context): Int = Feature.entries.count { it.isGesture && GesturePrefs.on(context, it.onKey) }

// ---- the list --------------------------------------------------------------------------

/** One gesture in the home screen's list: icon, name, what it does, and its switch. */
@Composable
internal fun HubRow(feature: Feature, onOpen: () -> Unit) {
    val context = LocalContext.current
    val on = featureOn(feature)
    val slot = feature.primarySlot()
    val choice = slot?.let { prefAction(it) }
    val summary = if (on && choice != null && !choice.isNone) actionLabel(choice) else stringResource(feature.desc)
    val title = stringResource(feature.title)
    ListItem(
        leadingContent = { FeatureIcon(feature, on || !feature.hasSwitch) },
        content = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = if (feature.hasSwitch) {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VerticalDivider(Modifier.height(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Switch(
                        checked = on,
                        onCheckedChange = { setFeatureOn(context, feature, it) },
                        modifier = Modifier.semantics { contentDescription = title },
                    )
                }
            }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onOpen),
    )
}

@Composable
private fun FeatureIcon(feature: Feature, lit: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (lit) scheme.primaryContainer else scheme.surfaceContainerHighest, label = "icon")
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            feature.icon,
            contentDescription = null,
            tint = if (lit) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
    }
}

// ---- one gesture -----------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GestureScreen(feature: Feature, status: AppStatus, onOpenExclusions: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val title = stringResource(feature.title)
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(title) },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(insets)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (feature.hasSwitch) {
                MainSwitch(stringResource(R.string.g_use, title), featureOn(feature)) {
                    setFeatureOn(context, feature, it)
                }
            }
            HowCard(feature)
            Requirements(feature, status)
            if (feature.testable) TryItCard(feature, status.serviceOn && !status.serviceStopped)
            when (feature) {
                Feature.DOUBLE_TAP -> DoubleTapOptions(onOpenExclusions)
                Feature.CHOP -> MotionOptions(
                    feature, GesturePrefs.CHOP, GesturePrefs.CHOP_SENS, GesturePrefs.CHOP_SCREEN_OFF,
                    screenOffPossible = MotionHub.canRunScreenOff(context),
                )
                Feature.TWIST -> MotionOptions(
                    feature, GesturePrefs.TWIST, GesturePrefs.TWIST_SENS, GesturePrefs.TWIST_SCREEN_OFF,
                    screenOffPossible = context.hasSensor(Sensor.TYPE_GYROSCOPE, wakeUp = true),
                )
                Feature.BACK_TAP -> BackTapOptions()
                Feature.SHAKE -> MotionOptions(feature, GesturePrefs.SHAKE, GesturePrefs.SHAKE_SENS, null, false)
                Feature.FLIP -> FlipOptions()
                Feature.PUT_AWAY -> PutAwayOptions()
                Feature.WAVE -> WaveOptions()
                Feature.VOLUME -> VolumeOptions()
                Feature.EDGE -> EdgeOptions(status)
                Feature.BUBBLE -> BubbleOptions()
                Feature.PANEL -> PanelOptions(status)
                Feature.BRIGHTNESS -> BrightnessOptions()
                Feature.ISLAND -> IslandOptions(status)
                Feature.POCKET -> Unit
            }
        }
    }
}

/** Android-style main switch at the top of a settings page. */
@Composable
private fun MainSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (checked) scheme.primaryContainer else scheme.surfaceContainerHigh, label = "main")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(bg)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = if (checked) scheme.onPrimaryContainer else scheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun HowCard(feature: Feature) {
    val result = when (feature) {
        Feature.PUT_AWAY -> TapAction.LOCK.icon
        Feature.FLIP -> TapAction.DO_NOT_DISTURB.icon
        Feature.POCKET, Feature.BRIGHTNESS -> feature.icon
        Feature.EDGE -> prefAction(GesturePrefs.edge(Side.RIGHT, EdgeMove.SWIPE_IN)).action.icon
        Feature.PANEL, Feature.ISLAND -> null
        else -> feature.primarySlot()?.let { prefAction(it) }?.takeIf { !it.isNone }?.action?.icon
    }
    Column(
        Modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        GestureIllustration(feature, result, Modifier.padding(top = 8.dp))
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Text(stringResource(R.string.g_how), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(feature.how),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Missing sensors, special access to grant, and gestures the phone already has. */
@Composable
private fun Requirements(feature: Feature, status: AppStatus) {
    val context = LocalContext.current
    val missingSensor = when (feature) {
        Feature.TWIST -> !context.hasSensor(Sensor.TYPE_GYROSCOPE)
        Feature.WAVE, Feature.POCKET -> !context.hasSensor(Sensor.TYPE_PROXIMITY)
        Feature.CHOP, Feature.BACK_TAP, Feature.SHAKE, Feature.FLIP -> !context.hasSensor(Sensor.TYPE_ACCELEROMETER)
        else -> false
    }
    if (missingSensor) {
        NoticeCard(icon = Icons.Filled.Info, title = stringResource(feature.title), body = stringResource(R.string.g_no_sensor))
    }
    if (isPixel() && feature == Feature.BACK_TAP) {
        NoticeCard(icon = Icons.Filled.Info, title = stringResource(feature.title), body = stringResource(R.string.g_builtin_quick_tap))
    }
    if (isPixel() && feature == Feature.FLIP) {
        NoticeCard(icon = Icons.Filled.Info, title = stringResource(feature.title), body = stringResource(R.string.g_builtin_flip))
    }

    // Special access: the page's own needs plus any chosen action's.
    val flipMode = rememberPref(GesturePrefs.FLIP_MODE) { GesturePrefs.flipMode(it) }
    val chosen = slotsOf(feature).map { prefAction(it) }
    val needsDnd = (feature == Feature.FLIP && flipMode != FlipMode.VIBRATE) ||
        chosen.any { it.action.needs == TapAction.Needs.DND_ACCESS }
    val needsWrite = feature == Feature.BRIGHTNESS || chosen.any { it.action.needs == TapAction.Needs.WRITE_SETTINGS }
    if (needsDnd && !status.dndAccess) {
        AccessCard(R.string.g_permission_dnd_title, R.string.g_permission_dnd_body, TapAction.Needs.DND_ACCESS)
    }
    if (needsWrite && !status.writeSettings) {
        AccessCard(R.string.g_permission_write_title, R.string.g_permission_write_body, TapAction.Needs.WRITE_SETTINGS)
    }
}

@Composable
private fun AccessCard(title: Int, body: Int, needs: TapAction.Needs) {
    val context = LocalContext.current
    NoticeCard(icon = Icons.Filled.Info, title = stringResource(title), body = stringResource(body)) {
        FilledTonalButton(onClick = {
            ActionRunner.accessSettings(context, needs)?.let { runCatching { context.startActivity(it) } }
        }) { Text(stringResource(R.string.g_permission_button)) }
    }
}

private fun slotsOf(feature: Feature): List<Slot> = when (feature) {
    Feature.CHOP -> listOf(GesturePrefs.CHOP)
    Feature.TWIST -> listOf(GesturePrefs.TWIST)
    Feature.BACK_TAP -> listOf(GesturePrefs.BACK_TAP_DOUBLE, GesturePrefs.BACK_TAP_TRIPLE)
    Feature.SHAKE -> listOf(GesturePrefs.SHAKE)
    Feature.WAVE -> listOf(GesturePrefs.WAVE, GesturePrefs.WAVE_TWICE, GesturePrefs.COVER_HOLD)
    Feature.VOLUME -> listOf(GesturePrefs.VOLUME_UP_HOLD, GesturePrefs.VOLUME_DOWN_HOLD)
    Feature.BUBBLE -> listOf(GesturePrefs.BUBBLE_TAP, GesturePrefs.BUBBLE_DOUBLE, GesturePrefs.BUBBLE_LONG)
    Feature.EDGE -> Side.entries.flatMap { side -> EdgeMove.entries.map { GesturePrefs.edge(side, it) } }
    else -> emptyList()
}

// ---- live tester ------------------------------------------------------------------------

@Composable
private fun TryItCard(feature: Feature, serviceOn: Boolean) {
    DisposableEffect(feature) {
        GestureLab.startTesting(feature)
        onDispose { GestureLab.stopTesting(feature) }
    }
    var hitAt by remember { mutableLongStateOf(0L) }
    var strength by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(feature) {
        GestureLab.events.collect { e ->
            if (e.feature != feature) return@collect
            if (e.hit) hitAt = e.at else strength = e.strength
        }
    }
    LaunchedEffect(hitAt) {
        if (hitAt != 0L) {
            delay(1800)
            hitAt = 0L
        }
    }
    val scheme = MaterialTheme.colorScheme
    val hit = hitAt != 0L
    val bg by animateColorAsState(if (hit) scheme.primary else scheme.surfaceContainerHighest, label = "try")
    val fg = if (hit) scheme.onPrimary else scheme.onSurfaceVariant
    Section(stringResource(R.string.g_try)) {
        Text(
            stringResource(R.string.g_try_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .heightIn(min = 140.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(bg)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                if (hit) Icons.Rounded.CheckCircle else feature.icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(
                    when {
                        !serviceOn -> R.string.g_try_off
                        hit -> R.string.g_try_hit
                        else -> R.string.g_try_idle
                    },
                ),
                color = fg,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            if (serviceOn && !hit && strength > 0f) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { strength.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(0.7f),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.g_try_strength, (strength * 100).roundToInt().coerceAtMost(999)),
                    color = fg,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// ---- building blocks -------------------------------------------------------------------

@Composable
private fun SlotRow(title: String, slot: Slot, screenOff: Boolean = false, exclude: Set<TapAction> = emptySet()) {
    val context = LocalContext.current
    val choice = prefAction(slot)
    var picking by remember { mutableStateOf(false) }
    ListItem(
        leadingContent = { Icon(choice.action.icon, contentDescription = null) },
        content = { Text(title) },
        supportingContent = { Text(actionLabel(choice), color = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button) { picking = true },
    )
    if (picking) {
        ActionPickerSheet(
            title = title,
            selected = choice,
            screenOff = screenOff,
            exclude = exclude,
            onPick = {
                GesturePrefs.setAction(context, slot, it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun PrefSwitch(title: String, subtitle: String?, key: String, enabled: Boolean = true) {
    val context = LocalContext.current
    val on = prefOn(key)
    ListItem(
        content = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked = on && enabled, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(
            value = on,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { context.put(key, it) },
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrefSlider(
    title: String,
    key: String,
    range: IntRange,
    step: Int,
    valueText: @Composable (Int) -> String,
    startLabel: String? = null,
    endLabel: String? = null,
) {
    val context = LocalContext.current
    val value = prefInt(key).coerceIn(range)
    val text = valueText(value)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        val state = rememberSliderState(
            value = value.toFloat(),
            steps = ((range.last - range.first) / step - 1).coerceAtLeast(0),
            trackRange = range.first.toFloat()..range.last.toFloat(),
        )
        state.value = value.toFloat()
        Slider(
            state = state,
            onValueChange = { v ->
                val snapped = (range.first + ((v - range.first) / step).roundToInt() * step).coerceIn(range)
                if (snapped != value) context.put(key, snapped)
            },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = text
            },
        )
        if (startLabel != null && endLabel != null) {
            Row {
                Text(startLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(endLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SensitivitySlider(key: String) = PrefSlider(
    title = stringResource(R.string.g_sensitivity),
    key = key,
    range = 0..100,
    step = 10,
    valueText = { stringResource(R.string.g_percent, it) },
    startLabel = stringResource(R.string.g_sens_firm),
    endLabel = stringResource(R.string.g_sens_light),
)

@Composable
private fun secondsText(ms: Int) = stringResource(R.string.g_seconds, "%.1f".format(ms / 1000f))

/** A row that opens a radio list. */
@Composable
private fun <T> OptionsRow(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerRow(title = title, value = options.firstOrNull { it.first == selected }?.second.orEmpty()) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onPick(value)
                                open = false
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.dialog_close)) } },
    )
}

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun NoteText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

// ---- per-gesture options ------------------------------------------------------------------

@Composable
private fun MotionOptions(feature: Feature, slot: Slot, sensKey: String, screenOffKey: String?, screenOffPossible: Boolean) {
    val screenOff = screenOffKey?.let { prefOn(it) } == true
    Section(stringResource(R.string.g_action)) {
        SlotRow(stringResource(feature.title), slot, screenOff = screenOff)
    }
    Section(stringResource(R.string.g_options)) {
        SensitivitySlider(sensKey)
        if (screenOffKey != null) {
            PrefSwitch(
                stringResource(R.string.g_screen_off),
                stringResource(if (screenOffPossible) R.string.g_screen_off_sub else R.string.g_no_screen_off),
                screenOffKey,
                enabled = screenOffPossible,
            )
        }
        PrefSwitch(stringResource(R.string.g_lock_screen), stringResource(R.string.g_lock_screen_sub), GesturePrefs.MOTION_LOCK_SCREEN)
    }
    if (prefAction(slot).action == TapAction.FLASHLIGHT) FlashlightOptions()
}

@Composable
private fun FlashlightOptions() {
    val context = LocalContext.current
    val levels = remember { Torch.supportsLevels(context) }
    val autoOff = prefInt(GesturePrefs.TORCH_AUTO_OFF_MIN)
    Section(stringResource(R.string.torch_section)) {
        if (levels) {
            PrefSlider(
                stringResource(R.string.torch_level), GesturePrefs.TORCH_LEVEL, 10..100, 10,
                valueText = { stringResource(R.string.g_percent, it) },
            )
        } else {
            NoteText(stringResource(R.string.torch_level_fixed))
        }
        val choices = listOf(0, 1, 2, 5, 10, 30)
        val labels = choices.map { m ->
            m to if (m == 0) stringResource(R.string.torch_auto_off_never)
            else pluralStringResource(R.plurals.torch_auto_off_after, m, m)
        }
        OptionsRow(stringResource(R.string.torch_auto_off), labels, autoOff) { context.put(GesturePrefs.TORCH_AUTO_OFF_MIN, it) }
    }
}

@Composable
private fun BackTapOptions() {
    Section(stringResource(R.string.g_action)) {
        SlotRow(stringResource(R.string.back_tap_double), GesturePrefs.BACK_TAP_DOUBLE)
        SlotRow(stringResource(R.string.back_tap_triple), GesturePrefs.BACK_TAP_TRIPLE)
    }
    Section(stringResource(R.string.g_options)) {
        SensitivitySlider(GesturePrefs.BACK_TAP_SENS)
        PrefSwitch(stringResource(R.string.g_lock_screen), stringResource(R.string.g_lock_screen_sub), GesturePrefs.MOTION_LOCK_SCREEN)
    }
}

@Composable
private fun FlipOptions() {
    val context = LocalContext.current
    val mode = rememberPref(GesturePrefs.FLIP_MODE) { GesturePrefs.flipMode(it) }
    Section(stringResource(R.string.g_options)) {
        OptionsRow(
            stringResource(R.string.flip_mode),
            listOf(
                FlipMode.DND to stringResource(R.string.flip_mode_dnd),
                FlipMode.PRIORITY_ALARMS to stringResource(R.string.flip_mode_alarms),
                FlipMode.VIBRATE to stringResource(R.string.flip_mode_vibrate),
            ),
            mode,
        ) { context.put(GesturePrefs.FLIP_MODE, it.name) }
        PrefSlider(
            stringResource(R.string.flip_hold), GesturePrefs.FLIP_HOLD_MS, 500..3000, 250,
            valueText = { secondsText(it) },
        )
    }
}

@Composable
private fun PutAwayOptions() {
    val context = LocalContext.current
    Section(stringResource(R.string.g_options)) {
        PrefSwitch(stringResource(R.string.put_away_face_down), stringResource(R.string.put_away_face_down_sub), GesturePrefs.PUT_AWAY_FACE_DOWN)
        PrefSwitch(
            stringResource(R.string.put_away_pocket),
            stringResource(if (context.hasSensor(Sensor.TYPE_PROXIMITY)) R.string.put_away_pocket_sub else R.string.g_no_sensor),
            GesturePrefs.PUT_AWAY_POCKET,
            enabled = context.hasSensor(Sensor.TYPE_PROXIMITY),
        )
        PrefSlider(
            stringResource(R.string.put_away_delay), GesturePrefs.PUT_AWAY_DELAY_MS, 1000..5000, 500,
            valueText = { secondsText(it) },
        )
        NoteText(stringResource(R.string.put_away_note))
    }
}

@Composable
private fun WaveOptions() {
    Section(stringResource(R.string.g_action)) {
        SlotRow(stringResource(R.string.wave_once), GesturePrefs.WAVE, screenOff = true)
        SlotRow(stringResource(R.string.wave_twice), GesturePrefs.WAVE_TWICE, screenOff = true)
        SlotRow(stringResource(R.string.wave_cover), GesturePrefs.COVER_HOLD, screenOff = true)
    }
    Section(stringResource(R.string.g_options)) {
        PrefSwitch(stringResource(R.string.wave_media_only), stringResource(R.string.wave_media_only_sub), GesturePrefs.WAVE_MEDIA_ONLY)
    }
}

@Composable
private fun VolumeOptions() {
    Section(stringResource(R.string.g_action)) {
        SlotRow(stringResource(R.string.volume_up), GesturePrefs.VOLUME_UP_HOLD)
        SlotRow(stringResource(R.string.volume_down), GesturePrefs.VOLUME_DOWN_HOLD)
    }
    Section(stringResource(R.string.g_options)) {
        PrefSlider(
            stringResource(R.string.volume_hold), GesturePrefs.VOLUME_HOLD_MS, 300..1000, 50,
            valueText = { secondsText(it) },
        )
        PrefSwitch(stringResource(R.string.g_lock_screen), stringResource(R.string.g_lock_screen_sub), GesturePrefs.VOLUME_LOCK_SCREEN)
        NoteText(stringResource(R.string.volume_note))
    }
}

@Composable
private fun EdgeOptions(status: AppStatus) {
    val context = LocalContext.current
    val left = prefOn(GesturePrefs.EDGE_LEFT)
    val right = prefOn(GesturePrefs.EDGE_RIGHT)
    var editing by remember { mutableStateOf(if (right || !left) Side.RIGHT else Side.LEFT) }
    if (editing == Side.LEFT && !left && right) editing = Side.RIGHT
    if (editing == Side.RIGHT && !right && left) editing = Side.LEFT

    Section(stringResource(R.string.edge_sides)) {
        PrefSwitch(stringResource(R.string.edge_left), null, GesturePrefs.EDGE_LEFT)
        PrefSwitch(stringResource(R.string.edge_right), null, GesturePrefs.EDGE_RIGHT)
        ActionRow(
            title = stringResource(R.string.edge_adjust_button),
            subtitle = stringResource(R.string.edge_adjust_button_sub),
            action = stringResource(R.string.edge_adjust_go),
            enabled = (left || right) && status.serviceOn && !status.serviceStopped,
            onClick = {
                EdgeAdjust.active.value = true
                // Show the handles over the home screen, where there's room to move them.
                context.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
        )
    }
    val sideName = stringResource(if (editing == Side.LEFT) R.string.edge_side_left else R.string.edge_side_right)
    Section(stringResource(R.string.edge_moves_for, sideName)) {
        if (left && right) {
            Segmented(
                listOf(Side.LEFT to stringResource(R.string.edge_left), Side.RIGHT to stringResource(R.string.edge_right)),
                editing,
            ) { editing = it }
        }
        val moves = listOf(
            EdgeMove.SWIPE_IN to R.string.edge_swipe_in,
            EdgeMove.SWIPE_IN_UP to R.string.edge_swipe_in_up,
            EdgeMove.SWIPE_IN_DOWN to R.string.edge_swipe_in_down,
            EdgeMove.SWIPE_IN_HOLD to R.string.edge_swipe_in_hold,
            EdgeMove.SLIDE_UP to R.string.edge_slide_up,
            EdgeMove.SLIDE_DOWN to R.string.edge_slide_down,
            EdgeMove.DOUBLE_TAP to R.string.edge_double_tap,
        )
        moves.forEach { (move, label) -> SlotRow(stringResource(label), GesturePrefs.edge(editing, move)) }
        PrefSlider(
            stringResource(R.string.edge_position), GesturePrefs.edgePosition(editing), 50..950, 25,
            valueText = { stringResource(R.string.g_percent, it / 10) },
            startLabel = stringResource(R.string.edge_position_top),
            endLabel = stringResource(R.string.edge_position_bottom),
        )
        PrefSlider(
            stringResource(R.string.edge_length), GesturePrefs.edgeLength(editing), 64..GesturePrefs.MAX_EXCLUSION_DP, 8,
            valueText = { stringResource(R.string.g_dp, it) },
        )
    }
    Section(stringResource(R.string.edge_look)) {
        val style = rememberPref(GesturePrefs.EDGE_STYLE) { GesturePrefs.edgeStyle(it) }
        Text(
            stringResource(R.string.edge_style),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
        )
        Segmented(
            listOf(
                HandleStyle.HIDDEN to stringResource(R.string.edge_style_hidden),
                HandleStyle.SUBTLE to stringResource(R.string.edge_style_subtle),
                HandleStyle.VISIBLE to stringResource(R.string.edge_style_visible),
            ),
            style,
        ) { context.put(GesturePrefs.EDGE_STYLE, it.name) }
        PrefSlider(
            stringResource(R.string.edge_width), GesturePrefs.EDGE_WIDTH_DP, 8..32, 2,
            valueText = { stringResource(R.string.g_dp, it) },
        )
        PrefSwitch(stringResource(R.string.edge_hide_fullscreen), null, GesturePrefs.EDGE_HIDE_FULLSCREEN)
        PrefSwitch(stringResource(R.string.edge_hide_keyboard), null, GesturePrefs.EDGE_HIDE_KEYBOARD)
        NoteText(stringResource(R.string.edge_back_note, GesturePrefs.MAX_EXCLUSION_DP))
    }
}

@Composable
private fun BubbleOptions() {
    Section(stringResource(R.string.g_action)) {
        SlotRow(stringResource(R.string.bubble_tap), GesturePrefs.BUBBLE_TAP)
        SlotRow(stringResource(R.string.bubble_double), GesturePrefs.BUBBLE_DOUBLE)
        SlotRow(stringResource(R.string.bubble_long), GesturePrefs.BUBBLE_LONG)
    }
    Section(stringResource(R.string.g_options)) {
        PrefSlider(
            stringResource(R.string.bubble_size), GesturePrefs.BUBBLE_SIZE_DP, 40..72, 4,
            valueText = { stringResource(R.string.g_dp, it) },
        )
        PrefSlider(
            stringResource(R.string.bubble_idle), GesturePrefs.BUBBLE_IDLE_ALPHA, 15..100, 5,
            valueText = { stringResource(R.string.g_percent, it) },
        )
        PrefSwitch(stringResource(R.string.edge_hide_fullscreen), null, GesturePrefs.BUBBLE_HIDE_FULLSCREEN)
        PrefSwitch(stringResource(R.string.edge_hide_keyboard), null, GesturePrefs.BUBBLE_HIDE_KEYBOARD)
        PrefSwitch(stringResource(R.string.bubble_lock_screen), null, GesturePrefs.BUBBLE_LOCK_SCREEN)
    }
}

@Composable
private fun IslandOptions(status: AppStatus) {
    val context = LocalContext.current
    val on = prefOn(GesturePrefs.ISLAND_ON)
    val running = status.serviceOn && !status.serviceStopped
    var fitting by remember { mutableStateOf(false) }
    val access = status.islandListener
    Section(stringResource(R.string.island_live)) {
        if (!access) {
            NoticeCard(
                icon = Icons.Filled.Info,
                title = stringResource(R.string.island_access_title),
                body = stringResource(R.string.island_access_body),
            ) {
                FilledTonalButton(onClick = {
                    val component = IslandListener.component(context)
                    val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
                    runCatching { context.startActivity(detail) }
                        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
                }) { Text(stringResource(R.string.g_permission_button)) }
            }
        }
        PrefSwitch(stringResource(R.string.island_live_media), stringResource(R.string.island_live_media_sub), GesturePrefs.ISLAND_LIVE_MEDIA, enabled = access)
        PrefSwitch(stringResource(R.string.island_live_calls), null, GesturePrefs.ISLAND_LIVE_CALLS, enabled = access)
        PrefSwitch(stringResource(R.string.island_live_timers), null, GesturePrefs.ISLAND_LIVE_TIMERS, enabled = access)
        PrefSwitch(stringResource(R.string.island_live_nav), null, GesturePrefs.ISLAND_LIVE_NAV, enabled = access)
        PrefSwitch(stringResource(R.string.island_live_updates), stringResource(R.string.island_live_updates_sub), GesturePrefs.ISLAND_LIVE_UPDATES, enabled = access)
        val timeout = prefInt(GesturePrefs.ISLAND_MEDIA_TIMEOUT_S)
        OptionsRow(
            stringResource(R.string.island_media_timeout),
            listOf(15, 30, 60, 300).map { it to if (it < 60) stringResource(R.string.g_seconds, it.toString()) else minutesText(it / 60) },
            timeout,
        ) { context.put(GesturePrefs.ISLAND_MEDIA_TIMEOUT_S, it) }
        PrefSwitch(stringResource(R.string.island_keep_charging), stringResource(R.string.island_keep_charging_sub), GesturePrefs.ISLAND_KEEP_CHARGING)
    }
    Section(stringResource(R.string.island_peeks_title)) {
        val peeks = prefOn(GesturePrefs.ISLAND_PEEKS)
        PrefSwitch(stringResource(R.string.island_peeks), stringResource(R.string.island_peeks_sub), GesturePrefs.ISLAND_PEEKS, enabled = access)
        PrefSwitch(stringResource(R.string.island_peek_all), stringResource(R.string.island_peek_all_sub), GesturePrefs.ISLAND_PEEK_ALL, enabled = access && peeks)
        PrefSwitch(stringResource(R.string.island_reply), stringResource(R.string.island_reply_sub), GesturePrefs.ISLAND_REPLY, enabled = access && peeks)
        var picking by remember { mutableStateOf(false) }
        val excluded = rememberPref(GesturePrefs.ISLAND_PEEK_EXCLUDED) { GesturePrefs.islandPeekExcluded(it) }
        PickerRow(
            title = stringResource(R.string.island_peek_apps),
            value = if (excluded.isEmpty()) stringResource(R.string.island_none) else excluded.size.toString(),
        ) { if (access && peeks) picking = true }
        if (picking) PeekAppsDialog(excluded) { picking = false }
    }
    Section(stringResource(R.string.island_widget_title)) {
        IslandWidgetRow()
    }
    Section(stringResource(R.string.island_alerts)) {
        PrefSwitch(stringResource(R.string.island_charging), null, GesturePrefs.ISLAND_EV_CHARGING)
        PrefSwitch(stringResource(R.string.island_battery_low), null, GesturePrefs.ISLAND_EV_BATTERY)
        PrefSwitch(stringResource(R.string.island_headphones), null, GesturePrefs.ISLAND_EV_HEADPHONES)
        PrefSwitch(stringResource(R.string.island_ev_ringer), null, GesturePrefs.ISLAND_EV_RINGER)
        PrefSwitch(stringResource(R.string.island_ev_dnd), null, GesturePrefs.ISLAND_EV_DND)
        PrefSwitch(stringResource(R.string.island_ev_torch), null, GesturePrefs.ISLAND_EV_TORCH)
        PrefSwitch(stringResource(R.string.island_ev_unlock), stringResource(R.string.island_ev_unlock_sub), GesturePrefs.ISLAND_EV_UNLOCK)
        PrefSwitch(stringResource(R.string.island_ev_airplane), null, GesturePrefs.ISLAND_EV_AIRPLANE)
        PrefSwitch(stringResource(R.string.island_ev_wifi), null, GesturePrefs.ISLAND_EV_WIFI)
        PrefSwitch(stringResource(R.string.island_ev_vpn), null, GesturePrefs.ISLAND_EV_VPN)
        PrefSwitch(stringResource(R.string.island_ev_rotate), null, GesturePrefs.ISLAND_EV_ROTATE)
        PrefSwitch(stringResource(R.string.island_ev_brightness), null, GesturePrefs.ISLAND_EV_BRIGHTNESS)
        PrefSwitch(stringResource(R.string.island_ev_dark), null, GesturePrefs.ISLAND_EV_DARK)
        BluetoothSwitch(status.bluetooth)
        PrefSwitch(stringResource(R.string.island_ev_usb), stringResource(R.string.island_ev_usb_sub), GesturePrefs.ISLAND_EV_USB)
        PrefSwitch(stringResource(R.string.island_volume), stringResource(R.string.island_volume_sub), GesturePrefs.ISLAND_VOLUME)
        PrefSwitch(stringResource(R.string.island_ev_actions), stringResource(R.string.island_ev_actions_sub), GesturePrefs.ISLAND_ACTIONS)
    }
    Section(stringResource(R.string.island_behavior)) {
        PrefSwitch(stringResource(R.string.bubble_lock_screen), null, GesturePrefs.ISLAND_LOCK_SCREEN)
        PrefSlider(
            stringResource(R.string.island_collapse), GesturePrefs.ISLAND_COLLAPSE_S, 3..15, 1,
            valueText = { stringResource(R.string.g_seconds, it.toString()) },
        )
    }
    Section(stringResource(R.string.island_look)) {
        val size = rememberPref(GesturePrefs.ISLAND_SIZE) { GesturePrefs.islandSize(it) }
        Text(
            stringResource(R.string.island_size),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
        )
        Segmented(
            listOf(
                IslandSize.SMALL to stringResource(R.string.island_size_small),
                IslandSize.MEDIUM to stringResource(R.string.island_size_medium),
                IslandSize.LARGE to stringResource(R.string.island_size_large),
            ),
            size,
        ) { context.put(GesturePrefs.ISLAND_SIZE, it.name) }
        ActionRow(
            title = stringResource(R.string.island_fit),
            subtitle = stringResource(R.string.island_fit_sub),
            action = stringResource(R.string.island_fit_go),
            enabled = on && running,
            onClick = { fitting = true },
        )
        PrefSwitch(stringResource(R.string.setting_haptics), stringResource(R.string.island_haptics_sub), GesturePrefs.ISLAND_HAPTICS)
    }
    Section(stringResource(R.string.g_try)) {
        ActionRow(
            title = stringResource(R.string.island_test),
            subtitle = stringResource(R.string.island_test_sub),
            action = stringResource(R.string.island_test_go),
            enabled = on && running,
            onClick = { GesturaService.instance?.islandTest() },
        )
    }
    if (fitting) IslandFitSheet { fitting = false }
}

@Composable
private fun minutesText(m: Int): String = stringResource(R.string.island_minutes_short, m)

/** Turning Bluetooth devices on asks for Nearby devices first; without it the switch stays off. */
@Composable
private fun BluetoothSwitch(granted: Boolean) {
    val context = LocalContext.current
    val on = prefOn(GesturePrefs.ISLAND_EV_BLUETOOTH)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) context.put(GesturePrefs.ISLAND_EV_BLUETOOTH, true)
    }
    ListItem(
        content = { Text(stringResource(R.string.island_ev_bluetooth)) },
        supportingContent = { Text(stringResource(R.string.island_ev_bluetooth_sub)) },
        trailingContent = { Switch(checked = on && granted, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = on && granted, role = Role.Switch) { want ->
            when {
                !want -> context.put(GesturePrefs.ISLAND_EV_BLUETOOTH, false)
                granted -> context.put(GesturePrefs.ISLAND_EV_BLUETOOTH, true)
                else -> ask.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        },
    )
}

/** Picks apps whose notifications never peek; lists apps with a launcher icon. */
/** The app widget in the island: pick one (Android may ask to allow it), or take it out. */
@Composable
private fun IslandWidgetRow() {
    val context = LocalContext.current
    val activity = context as? Activity
    val id = prefInt(GesturePrefs.ISLAND_WIDGET_ID)
    val label = remember(id) { IslandWidgetSetup.label(context) }
    var picking by remember { mutableStateOf(false) }
    var binding by remember { mutableIntStateOf(-1) }
    val bind = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val pending = binding
        binding = -1
        if (pending < 0) return@rememberLauncherForActivityResult
        if (r.resultCode == Activity.RESULT_OK && activity != null) IslandWidgetSetup.bound(activity, pending) else IslandWidgetSetup.cancel(context, pending)
    }
    PickerRow(
        title = stringResource(R.string.island_widget),
        value = label ?: stringResource(R.string.island_none),
        hint = stringResource(R.string.island_widget_sub),
    ) { picking = true }
    if (label != null) {
        TextButton(onClick = { IslandWidgetSetup.remove(context) }, modifier = Modifier.padding(start = 8.dp)) {
            Text(stringResource(R.string.island_widget_remove))
        }
    }
    if (picking) {
        WidgetPickerDialog(onDismiss = { picking = false }) { info ->
            picking = false
            val (newId, ask) = IslandWidgetSetup.start(context, info)
            when {
                ask != null -> {
                    binding = newId
                    runCatching { bind.launch(ask) }.onFailure { binding = -1; IslandWidgetSetup.cancel(context, newId) }
                }
                activity != null -> IslandWidgetSetup.bound(activity, newId)
                else -> IslandWidgetSetup.cancel(context, newId)
            }
        }
    }
}

@Composable
private fun WidgetPickerDialog(onDismiss: () -> Unit, onPick: (AppWidgetProviderInfo) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val widgets by produceState<List<Triple<AppWidgetProviderInfo, String, ImageBitmap?>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            IslandWidgetSetup.providers(context).map { info ->
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString() }.getOrNull()
                val name = info.loadLabel(pm)
                val icon = runCatching { info.loadIcon(context, density.density.let { (it * 160).toInt() })?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
                Triple(info, if (app != null && app != name) "$app · $name" else name, icon)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.island_widget_pick)) },
        text = {
            val list = widgets
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.first.provider.flattenToString() }) { (info, name, icon) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button) { onPick(info) }
                                .padding(vertical = 8.dp),
                        ) {
                            if (icon != null) Image(icon, null, Modifier.size(32.dp)) else Spacer(Modifier.size(32.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_close)) } },
    )
}

@Composable
private fun PeekAppsDialog(excluded: Set<String>, onDone: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .filter { it.first != context.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.island_peek_apps)) },
        text = {
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.first }) { (pkg, label) ->
                        val checked = pkg in excluded
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(value = checked, role = Role.Checkbox) { on ->
                                    GesturePrefs.setIslandPeekExcluded(context, if (on) excluded + pkg else excluded - pkg)
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.dialog_close)) } },
    )
}

/** Steppers for the island's position and size, with an outline drawn on the real island meanwhile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IslandFitSheet(onDone: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        IslandFitPreview.active.value = true
        onDispose { IslandFitPreview.active.value = false }
    }
    ModalBottomSheet(onDismissRequest = onDone, scrimColor = Color.Transparent) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.island_fit),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            NoteText(stringResource(R.string.island_fit_sub))
            Stepper(stringResource(R.string.island_fit_x), GesturePrefs.ISLAND_FIT_X, -40..40)
            Stepper(stringResource(R.string.island_fit_y), GesturePrefs.ISLAND_FIT_Y, -40..40)
            Stepper(stringResource(R.string.island_size), GesturePrefs.ISLAND_FIT_GROW, -10..30)
            TextButton(
                onClick = {
                    Prefs.of(context).edit()
                        .remove(GesturePrefs.ISLAND_FIT_X).remove(GesturePrefs.ISLAND_FIT_Y).remove(GesturePrefs.ISLAND_FIT_GROW)
                        .apply()
                },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text(stringResource(R.string.island_fit_reset)) }
        }
    }
}

@Composable
private fun Stepper(title: String, key: String, range: IntRange) {
    val context = LocalContext.current
    val value = prefInt(key).coerceIn(range)
    ListItem(
        content = { Text(title) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = { context.put(key, value - 1) }, enabled = value > range.first) {
                    Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.island_less))
                }
                Text(
                    stringResource(R.string.g_dp, value),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(64.dp),
                )
                FilledTonalIconButton(onClick = { context.put(key, value + 1) }, enabled = value < range.last) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.island_more))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun BrightnessOptions() {
    Section(stringResource(R.string.g_options)) {
        PrefSwitch(stringResource(R.string.brightness_adaptive), stringResource(R.string.brightness_adaptive_sub), GesturePrefs.BRIGHTNESS_ADAPTIVE_OFF)
        PrefSlider(
            stringResource(R.string.brightness_speed), GesturePrefs.BRIGHTNESS_SPEED, 50..200, 25,
            valueText = { stringResource(R.string.g_percent, it) },
            startLabel = stringResource(R.string.brightness_speed_slow),
            endLabel = stringResource(R.string.brightness_speed_fast),
        )
    }
}

@Composable
private fun PanelOptions(status: AppStatus) {
    val context = LocalContext.current
    val items = rememberPref(GesturePrefs.PANEL_ITEMS) { GesturePrefs.panelItems(it) }
    var addingApp by remember { mutableStateOf(false) }
    var addingAction by remember { mutableStateOf(false) }
    fun save(list: List<PanelItem>) = GesturePrefs.setPanelItems(context, list.distinct())

    if (status.serviceOn && !status.serviceStopped) {
        FilledTonalButton(
            onClick = { GesturaService.instance?.openPanel(null) },
            modifier = Modifier.padding(horizontal = 16.dp),
        ) { Text(stringResource(R.string.panel_preview)) }
    }
    Section(stringResource(R.string.panel_items)) {
        if (items.isEmpty()) NoteText(stringResource(R.string.panel_empty))
        items.forEachIndexed { i, item -> PanelItemRow(item, i, items.size, items, ::save) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            OutlinedButton(onClick = { addingApp = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.panel_add_app))
            }
            OutlinedButton(onClick = { addingAction = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.panel_add_action))
            }
        }
    }
    Section(stringResource(R.string.g_options)) {
        PrefSlider(
            stringResource(R.string.panel_columns), GesturePrefs.PANEL_COLUMNS, 3..5, 1,
            valueText = { it.toString() },
        )
        PrefSwitch(stringResource(R.string.panel_labels), null, GesturePrefs.PANEL_LABELS)
        PrefSwitch(stringResource(R.string.panel_recents), stringResource(R.string.panel_recents_sub), GesturePrefs.PANEL_RECENTS)
        val blurPossible = remember { context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled }
        if (blurPossible) PrefSwitch(stringResource(R.string.panel_blur), null, GesturePrefs.PANEL_BLUR)
    }
    if (addingApp) {
        AppPickerSheet(onPick = { save(items + PanelItem.App(it)) }, onDismiss = { addingApp = false })
    }
    if (addingAction) {
        ActionPickerSheet(
            title = stringResource(R.string.panel_add_action),
            selected = ActionChoice.NONE,
            allowNone = false,
            exclude = setOf(TapAction.OPEN_APP, TapAction.SHORTCUTS_PANEL),
            onPick = {
                save(items + PanelItem.Action(it.action))
                addingAction = false
            },
            onDismiss = { addingAction = false },
        )
    }
}

@Composable
private fun PanelItemRow(
    item: PanelItem,
    index: Int,
    count: Int,
    items: List<PanelItem>,
    save: (List<PanelItem>) -> Unit,
) {
    val context = LocalContext.current
    val label = when (item) {
        is PanelItem.Action -> stringResource(item.action.label)
        is PanelItem.App -> remember(item) { ShortcutsPanel.appLabel(context, item.packageName) }
    }
    val iconPx = with(LocalDensity.current) { 32.dp.roundToPx() }
    fun move(by: Int) = save(items.toMutableList().apply { add(index + by, removeAt(index)) })
    ListItem(
        leadingContent = {
            when (item) {
                is PanelItem.Action -> Icon(item.action.icon, contentDescription = null)
                is PanelItem.App -> {
                    val bitmap = remember(item) { InstalledApps.icon(context, item.packageName, iconPx) }
                    if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(32.dp))
                }
            }
        },
        content = { Text(label) },
        trailingContent = {
            Row {
                IconButton(onClick = { move(-1) }, enabled = index > 0) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.panel_move_up, label))
                }
                IconButton(onClick = { move(1) }, enabled = index < count - 1) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.panel_move_down, label))
                }
                IconButton(onClick = { save(items - item) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.panel_remove, label))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
