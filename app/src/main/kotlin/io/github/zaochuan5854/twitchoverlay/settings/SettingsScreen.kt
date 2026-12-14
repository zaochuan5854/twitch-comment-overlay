package io.github.zaochuan5854.twitchoverlay.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettings
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        SettingSlider(
            title = "流れる時間",
            description = "コメントが画面を横切る秒数",
            value = settings.durationSec,
            valueText = { value -> String.format(Locale.US, "%.1f 秒", value) },
            range = OverlaySettings.DURATION_RANGE,
            steps = ((OverlaySettings.DURATION_RANGE.endInclusive -
                OverlaySettings.DURATION_RANGE.start) / 0.5f).roundToInt() - 1,
            onCommit = { value ->
                val snapped = (value * 2f).roundToInt() / 2f
                viewModel.update { it.copy(durationSec = snapped) }
            },
        )

        SettingChoices(
            title = "fps",
            description = "描画の上限フレームレート",
            choices = OverlaySettings.FPS_CHOICES,
            selected = settings.fps,
            label = { choice -> choice.toString() },
            onSelect = { choice -> viewModel.update { it.copy(fps = choice) } },
        )

        SettingSlider(
            title = "文字サイズ",
            description = "コメントの文字の大きさ",
            value = settings.textSizeSp,
            valueText = { value -> "${value.roundToInt()} sp" },
            range = OverlaySettings.TEXT_SIZE_RANGE,
            steps = (OverlaySettings.TEXT_SIZE_RANGE.endInclusive -
                OverlaySettings.TEXT_SIZE_RANGE.start).roundToInt() - 1,
            onCommit = { value ->
                viewModel.update { it.copy(textSizeSp = value.roundToInt().toFloat()) }
            },
        )

        SettingSlider(
            title = "表示範囲",
            description = "画面上端から何 % までにコメントを流すか",
            value = settings.displayAreaPercent.toFloat(),
            valueText = { value -> "${value.roundToInt()} %" },
            range = OverlaySettings.DISPLAY_AREA_RANGE.first.toFloat()..
                OverlaySettings.DISPLAY_AREA_RANGE.last.toFloat(),
            steps = OverlaySettings.DISPLAY_AREA_RANGE.last -
                OverlaySettings.DISPLAY_AREA_RANGE.first - 1,
            onCommit = { value ->
                viewModel.update { it.copy(displayAreaPercent = value.roundToInt()) }
            },
        )

        SettingSlider(
            title = "最大同時表示数",
            description = "画面に同時に表示するコメントの上限",
            value = settings.maxComments.toFloat(),
            valueText = { value -> "${value.roundToInt()} 件" },
            range = OverlaySettings.MAX_COMMENTS_RANGE.first.toFloat()..
                OverlaySettings.MAX_COMMENTS_RANGE.last.toFloat(),
            steps = OverlaySettings.MAX_COMMENTS_RANGE.last -
                OverlaySettings.MAX_COMMENTS_RANGE.first - 1,
            onCommit = { value ->
                viewModel.update { it.copy(maxComments = value.roundToInt()) }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "エモート表示",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "コメント内のエモート画像を表示する",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.showEmotes,
                onCheckedChange = { checked ->
                    viewModel.update { it.copy(showEmotes = checked) }
                },
            )
        }

        Text(
            text = "設定の変更は、変更後に到着したコメントから反映されます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingSlider(
    title: String,
    description: String,
    value: Float,
    valueText: (Float) -> String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onCommit: (Float) -> Unit,
) {
    var sliderValue by remember(value) { mutableStateOf(value) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = valueText(sliderValue),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Slider(
            value = sliderValue.coerceIn(range.start, range.endInclusive),
            onValueChange = { sliderValue = it },
            valueRange = range,
            steps = steps.coerceAtLeast(0),
            onValueChangeFinished = { onCommit(sliderValue) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun <T> SettingChoices(
    title: String,
    description: String,
    choices: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            choices.forEach { choice ->
                FilterChip(
                    selected = choice == selected,
                    onClick = { onSelect(choice) },
                    label = { Text(label(choice)) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
