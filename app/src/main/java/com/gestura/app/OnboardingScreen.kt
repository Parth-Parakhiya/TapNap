package com.gestura.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * First-run flow: welcome → what accessibility access is used for (prominent
 * disclosure) → turn it on → try it. Advances by itself once the service is on.
 */
@Composable
fun OnboardingScreen(
    serviceOn: Boolean,
    onOpenAccessibility: () -> Unit,
    /** Called when the flow ends; [completed] is false when the user declined or chose Later. */
    onFinish: (completed: Boolean) -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    // Also keyed on step: if the service was already on before reaching this step, skip past it.
    LaunchedEffect(serviceOn, step) { if (serviceOn && step == STEP_TURN_ON) step = STEP_TRY }

    Scaffold { insets ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            StepDots(current = step, count = STEP_COUNT)
            Spacer(Modifier.height(24.dp))

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    (slideInHorizontally { it / 4 } + fadeIn()) togetherWith fadeOut()
                },
                label = "onboarding",
                modifier = Modifier.weight(1f),
            ) { s ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (s) {
                        STEP_WELCOME -> Welcome()
                        STEP_PRIVACY -> Privacy()
                        STEP_TURN_ON -> TurnOn(serviceOn)
                        else -> TryIt()
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (step) {
                    STEP_WELCOME -> Button(onClick = { step = STEP_PRIVACY }) {
                        Text(stringResource(R.string.onb_start))
                    }
                    STEP_PRIVACY -> {
                        TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.disclosure_decline)) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { step = STEP_TURN_ON }) {
                            Text(stringResource(R.string.disclosure_agree))
                        }
                    }
                    STEP_TURN_ON -> {
                        TextButton(onClick = { onFinish(false) }) { Text(stringResource(R.string.onb_later)) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onOpenAccessibility) {
                            Text(stringResource(R.string.status_off_button))
                        }
                    }
                    else -> Button(onClick = { onFinish(true) }) { Text(stringResource(R.string.onb_done)) }
                }
            }
        }
    }
}

private const val STEP_WELCOME = 0
private const val STEP_PRIVACY = 1
private const val STEP_TURN_ON = 2
private const val STEP_TRY = 3
private const val STEP_COUNT = 4

@Composable
private fun ColumnScope.Welcome() {
    Spacer(Modifier.height(32.dp))
    AppIcon(size = 112.dp, modifier = Modifier.align(Alignment.CenterHorizontally))
    Spacer(Modifier.height(32.dp))
    Text(
        stringResource(R.string.onb_welcome_title),
        style = MaterialTheme.typography.headlineLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() },
    )
    Spacer(Modifier.height(16.dp))
    Text(
        stringResource(R.string.onb_welcome_body),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Privacy() {
    Text(
        stringResource(R.string.disclosure_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(20.dp))
    DisclosureBody()
}

@Composable
private fun TurnOn(serviceOn: Boolean) {
    Text(
        stringResource(R.string.onb_turn_on_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(20.dp))
    listOf(R.string.onb_turn_on_1, R.string.onb_turn_on_2, R.string.onb_turn_on_3)
        .forEachIndexed { i, text ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
            }
        }
    Spacer(Modifier.height(24.dp))
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (serviceOn) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (serviceOn) Icon(Icons.Filled.CheckCircle, contentDescription = null)
            if (serviceOn) Spacer(Modifier.width(12.dp))
            Text(
                stringResource(if (serviceOn) R.string.onb_turn_on_done else R.string.onb_turn_on_waiting),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun TryIt() {
    Text(
        stringResource(R.string.onb_try_title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.onb_try_body), style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(16.dp))
    PracticePad(timeoutMs = Prefs.DEFAULT_TIMEOUT)
    Spacer(Modifier.height(16.dp))
    Text(
        stringResource(R.string.onb_try_more),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun StepDots(current: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(
                Modifier
                    .height(6.dp)
                    .width(if (i == current) 24.dp else 6.dp)
                    .clip(CircleShape)
                    .background(
                        if (i <= current) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    )
            )
        }
    }
}

/** The adaptive launcher icon, drawn from its layers. */
@Composable
internal fun AppIcon(size: Dp, modifier: Modifier = Modifier) {
    // The icon is white, so a hairline keeps it from melting into light backgrounds.
    Box(
        modifier.size(size).clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    ) {
        // Layers are 108dp with the visible area in the middle 72dp, so scale up 1.5×.
        val layer = Modifier
            .requiredSize(size * 1.5f)
            .align(Alignment.Center)
        Image(painterResource(R.drawable.ic_launcher_background), null, layer)
        Image(painterResource(R.drawable.ic_launcher_foreground), null, layer)
    }
}
