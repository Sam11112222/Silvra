package xyz.sam1112220.silvra.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import xyz.sam1112220.silvra.R
import xyz.sam1112220.silvra.core.player.Accelerator
import xyz.sam1112220.silvra.data.Prefs
import kotlin.math.roundToInt

/**
 * 多线程播放加速 settings: the 多线程下载加速 master switch (off by default) and, when on, the 并发线程数 presets plus a
 * custom 1-64 slider with the resulting chunk / connection / read-ahead budget. Saved at once; the next video uses it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.AccelSettings() {
    var on by remember { mutableStateOf(Prefs.accelEnabled) }
    var threads by remember { mutableIntStateOf(Prefs.accelThreads) }
    var custom by remember { mutableStateOf(Prefs.accelThreads !in Accelerator.PRESETS) }
    val cs = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(stringResource(R.string.accel_switch)) },
        supportingContent = { Text(stringResource(R.string.accel_switch_note)) },
        leadingContent = { Icon(Icons.Outlined.Speed, null, tint = cs.primary) },
        trailingContent = { StyledSwitch(on, { on = it; Prefs.accelEnabled = it }) },
    )
    AnimatedVisibility(visible = on) {
        Column(Modifier.fillMaxWidth()) {
            GroupDivider()
            val plan = remember(threads) { Accelerator.plan(threads, Accelerator.memoryCap()) }
            ListItem(
                headlineContent = { Text(stringResource(R.string.accel_threads)) },
                supportingContent = { Text(stringResource(R.string.accel_plan, plan.chunkBytes shr 20, plan.parallel, (plan.windowBytes shr 20).toInt())) },
                trailingContent = {
                    Text(stringResource(R.string.accel_threads_value, threads), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, color = cs.primary)
                },
            )
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Accelerator.PRESETS.forEach { n ->
                    StyledFilterChip(selected = !custom && threads == n, onClick = {
                        custom = false
                        threads = n
                        Prefs.accelThreads = n
                    }, label = n.toString())
                }
                StyledFilterChip(selected = custom, onClick = { custom = true }, label = stringResource(R.string.accel_custom))
            }
            AnimatedVisibility(visible = custom) {
                val description = stringResource(R.string.accel_threads)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Accelerator.MIN_THREADS.toString(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    StyledSlider(
                        value = threads.toFloat(),
                        onValueChange = { threads = it.roundToInt().coerceIn(Accelerator.MIN_THREADS, Accelerator.MAX_THREADS) },
                        onValueChangeFinished = { Prefs.accelThreads = threads },
                        range = Accelerator.MIN_THREADS.toFloat()..Accelerator.MAX_THREADS.toFloat(),
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = description },
                    )
                    Text(Accelerator.MAX_THREADS.toString(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/**
 * Slider: Material 3 (Pixel), or an iOS slider (thin rounded track filled with the accent, white glass knob with a soft
 * shadow). Values move continuously; callers round them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    if (!isIos()) {
        Slider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, valueRange = range, modifier = modifier)
        return
    }
    val accent = MaterialTheme.colorScheme.primary
    val dark = glassIsDark()
    val rail = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.10f)
    Slider(
        value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, valueRange = range, modifier = modifier,
        thumb = {
            Box(
                Modifier.size(28.dp)
                    .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))
                    .glassLight(CircleShape, false)
                    .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFF2F2F7))), CircleShape),
            )
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(rail, cornerRadius = r)
                drawRoundRect(accent, size = Size(size.width * fraction, size.height), cornerRadius = r)
            }
        },
    )
}
