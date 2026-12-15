package io.github.zaochuan5854.twitchoverlay.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zaochuan5854.twitchoverlay.overlay.FrameRateOptions
import io.github.zaochuan5854.twitchoverlay.overlay.OverlayAccessibility
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettings
import io.github.zaochuan5854.twitchoverlay.overlay.OverlaySettingsResolver
import io.github.zaochuan5854.twitchoverlay.overlay.PowerPreset
import io.github.zaochuan5854.twitchoverlay.overlay.hardwareRefreshRateHz
import io.github.zaochuan5854.twitchoverlay.ui.AccessibilityExplanationFlow
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardwareHz = rememberHardwareRefreshRateHz().let { hz -> if (hz > 0f) hz else 60f }
    val effective = remember(settings, hardwareHz) {
        OverlaySettingsResolver.resolve(settings, hardwareHz)
    }
    val frameRateOptions = remember(hardwareHz) {
        FrameRateOptions.optionsFor(hardwareHz)
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var accessibilityEnabled by remember(context) {
        mutableStateOf(OverlayAccessibility.isEnabled(context))
    }
    var showAccessibilityExplanation by remember { mutableStateOf(false) }
    val maxOverlayOpacity = rememberMaxOverlayOpacity(accessibilityEnabled)

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityEnabled = OverlayAccessibility.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        SettingChoices(
            title = "電力プリセット",
            description = "フレームレート・最大同時表示数・エモート・ADPF・低解像度をまとめて切り替える",
            choices = PowerPreset.entries,
            selected = settings.preset,
            label = { preset -> preset.label() },
            perRow = 2,
            onSelect = { preset -> viewModel.selectPreset(preset) },
        )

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
            title = "フレームレート",
            description = "この端末の選択肢: " +
                frameRateOptions.joinToString(" / ") { FrameRateOptions.formatFps(it.fps) } +
                " fps（画面のリフレッシュレートの整数分の 1）",
            choices = frameRateOptions,
            selected = frameRateOptions.firstOrNull { it.divisor == effective.frameRateDivisor },
            label = { option -> FrameRateOptions.formatFps(option.fps) },
            onSelect = { option ->
                if (option.divisor != effective.frameRateDivisor) {
                    viewModel.editPower(hardwareHz) { it.copy(frameRateDivisor = option.divisor) }
                }
            },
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
            value = effective.maxComments.toFloat(),
            valueText = { value -> "${value.roundToInt()} 件" },
            range = OverlaySettings.MAX_COMMENTS_RANGE.first.toFloat()..
                OverlaySettings.MAX_COMMENTS_RANGE.last.toFloat(),
            steps = OverlaySettings.MAX_COMMENTS_RANGE.last -
                OverlaySettings.MAX_COMMENTS_RANGE.first - 1,
            onCommit = { value ->
                val maxComments = value.roundToInt()
                if (maxComments != effective.maxComments) {
                    viewModel.editPower(hardwareHz) { it.copy(maxComments = maxComments) }
                }
            },
        )

        SettingSwitch(
            title = "エモート表示",
            description = "コメント内のエモート画像を表示する",
            checked = effective.showEmotes,
            onCheckedChange = { checked ->
                viewModel.editPower(hardwareHz) { it.copy(showEmotes = checked) }
            },
        )

        CommentPreview(settings = settings, maxOverlayOpacity = maxOverlayOpacity)

        SettingColor(
            title = "文字の色",
            description = "コメントの文字の色",
            selectedColor = settings.textColor,
            onSelect = { color -> viewModel.update { it.copy(textColor = color) } },
        )

        SettingColor(
            title = "縁取りの色",
            description = "コメントの縁取りの色",
            selectedColor = settings.outlineColor,
            onSelect = { color -> viewModel.update { it.copy(outlineColor = color) } },
        )

        SettingSlider(
            title = "不透明度",
            description = "コメントの不透明度",
            value = settings.opacityPercent.toFloat(),
            valueText = { value -> "${value.roundToInt()} %" },
            range = OverlaySettings.OPACITY_RANGE.first.toFloat()..
                OverlaySettings.OPACITY_RANGE.last.toFloat(),
            steps = OverlaySettings.OPACITY_RANGE.last -
                OverlaySettings.OPACITY_RANGE.first - 1,
            footnote = if (accessibilityEnabled) {
                "アクセシビリティモードが有効なため、設定した不透明度がそのまま反映されます（最大 100%）"
            } else {
                val maxPercent = (maxOverlayOpacity * 100f).roundToInt()
                "タッチを下のアプリに通すため、実際の不透明度は最大で約 $maxPercent% になります"
            },
            onCommit = { value ->
                viewModel.update { it.copy(opacityPercent = value.roundToInt()) }
            },
        )

        SettingAccessibility(
            enabled = accessibilityEnabled,
            onOpenExplanation = { showAccessibilityExplanation = true },
        )

        SettingSwitch(
            title = "CPU の省電力ヒント (ADPF)",
            description = "描画スレッドの情報を OS に伝えて消費電力を抑える (Android 12 以降)",
            checked = effective.adpfEnabled,
            onCheckedChange = { checked ->
                viewModel.editPower(hardwareHz) { it.copy(adpfEnabled = checked) }
            },
        )

        if (settings.preset == PowerPreset.CUSTOM) {
            SettingSwitch(
                title = "低解像度描画",
                description = "省電力、文字が少しぼやけます。GL 版のみ",
                checked = effective.lowResolution,
                onCheckedChange = { checked ->
                    viewModel.editPower(hardwareHz) { it.copy(lowResolution = checked) }
                },
            )
        }

        Text(
            text = "設定の変更は、変更後に到着したコメントから反映されます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showAccessibilityExplanation) {
        AccessibilityExplanationFlow(
            onDismiss = { showAccessibilityExplanation = false },
            onOpenAccessibilitySettings = {
                showAccessibilityExplanation = false
                context.startActivity(OverlayAccessibility.settingsIntent())
            },
        )
    }
}

@Composable
private fun SettingAccessibility(
    enabled: Boolean,
    onOpenExplanation: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "タップを確実に通す (アクセシビリティ)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "一部のアプリでコメント表示中にタップが効かなくなるのを防ぎます。画面の内容は読み取りません。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (enabled) "ON" else "OFF",
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onOpenExplanation) {
            Text("説明と設定")
        }
    }
}

@Composable
private fun CommentPreview(
    settings: OverlaySettings,
    maxOverlayOpacity: Float,
) {
    val density = LocalDensity.current
    val outlineWidthPx = with(density) { settings.textSizeSp.sp.toPx() } * 0.12f
    val previewAlpha = (maxOverlayOpacity * settings.opacityPercent / 100f).coerceIn(0f, 1f)
    val sampleText = "サンプルコメント wwww"
    val shape = RoundedCornerShape(8.dp)
    val baseStyle = TextStyle(fontSize = settings.textSizeSp.sp)
    val previewHeight = (settings.textSizeSp * 1.9f).dp.coerceIn(96.dp, 160.dp)

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "プレビュー",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "文字色・縁取り色・不透明度・文字サイズの見え方",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            contentAlignment = Alignment.Center,
        ) {
            Row(modifier = Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color.White)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color.Black)
                )
            }
            Box(modifier = Modifier.graphicsLayer { alpha = previewAlpha }) {
                Text(
                    text = sampleText,
                    maxLines = 1,
                    softWrap = false,
                    style = baseStyle.copy(
                        color = Color(settings.outlineColorArgb),
                        drawStyle = Stroke(
                            width = outlineWidthPx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    ),
                )
                Text(
                    text = sampleText,
                    maxLines = 1,
                    softWrap = false,
                    style = baseStyle.copy(
                        color = Color(settings.textColorArgb),
                    ),
                )
            }
        }
    }
}

private fun PowerPreset.label(): String = when (this) {
    PowerPreset.PERFORMANCE -> "パフォーマンス"
    PowerPreset.BALANCE -> "バランス"
    PowerPreset.BATTERY -> "バッテリー"
    PowerPreset.CUSTOM -> "カスタム"
}

@Composable
private fun rememberHardwareRefreshRateHz(): Float {
    val context = LocalContext.current
    var hardwareHz by remember(context) { mutableFloatStateOf(readHardwareRefreshRateHz(context)) }
    DisposableEffect(context) {
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    hardwareHz = readHardwareRefreshRateHz(context)
                }
            }
        }
        displayManager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        hardwareHz = readHardwareRefreshRateHz(context)
        onDispose {
            displayManager?.unregisterDisplayListener(listener)
        }
    }
    return hardwareHz
}

private fun readHardwareRefreshRateHz(context: Context): Float {
    val displayManager = context.getSystemService(DisplayManager::class.java)
    val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    if (display != null) return display.hardwareRefreshRateHz()
    return context.display.hardwareRefreshRateHz()
}

@Composable
private fun rememberMaxOverlayOpacity(accessibilityEnabled: Boolean): Float {
    val context = LocalContext.current
    val systemMax = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(InputManager::class.java)
                .maximumObscuringOpacityForTouch
                .coerceIn(0f, 1f)
        } else {
            0.8f
        }
    }
    return if (accessibilityEnabled) 1f else systemMax
}

@Composable
private fun SettingSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun SettingColor(
    title: String,
    description: String,
    selectedColor: Int,
    onSelect: (Int) -> Unit,
) {
    var input by remember { mutableStateOf(formatHexColor(selectedColor)) }
    var inputFocused by remember { mutableStateOf(false) }

    LaunchedEffect(selectedColor) {
        if (!inputFocused && parseHexColor(input) != selectedColor) {
            input = formatHexColor(selectedColor)
        }
    }

    val errorMessage = if (parseHexColor(input) == null) {
        "6 桁の 16 進数 (RRGGBB) で入力してください"
    } else {
        null
    }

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
                text = "#${formatHexColor(selectedColor)}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(8.dp))
        OverlaySettings.COLOR_PRESETS.chunked(5).forEach { rowColors ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowColors.forEach { color ->
                    ColorSwatch(
                        color = color,
                        selected = color == selectedColor,
                        onClick = {
                            input = formatHexColor(color)
                            onSelect(color)
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = input,
            onValueChange = { value ->
                input = value
                val parsed = parseHexColor(value)
                if (parsed != null) {
                    onSelect(parsed)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state -> inputFocused = state.isFocused },
            label = { Text("16 進数 (RRGGBB)") },
            placeholder = { Text("例: FF8800") },
            singleLine = true,
            isError = errorMessage != null,
            supportingText = if (errorMessage != null) {
                { Text(errorMessage) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                capitalization = KeyboardCapitalization.Characters,
            ),
        )
    }
}

@Composable
private fun ColorSwatch(
    color: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colorValue = Color(0xFF000000.toInt() or (color and 0xFFFFFF))
    val checkColor = if (colorValue.luminance() > 0.5f) Color.Black else Color.White
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton,
            )
            .border(if (selected) 3.dp else 1.dp, borderColor, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(colorValue)
            .semantics { contentDescription = "色 #${formatHexColor(color)}" },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Text(
                text = "✓",
                color = checkColor,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        }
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
    footnote: String? = null,
) {
    var sliderValue by remember(value) { mutableFloatStateOf(value) }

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
        if (footnote != null) {
            Text(
                text = footnote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun <T> SettingChoices(
    title: String,
    description: String,
    choices: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    perRow: Int = Int.MAX_VALUE,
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
        val rows = if (perRow >= choices.size) {
            listOf(choices)
        } else {
            choices.chunked(perRow)
        }
        rows.forEachIndexed { rowIndex, rowChoices ->
            if (rowIndex > 0) Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowChoices.forEach { choice ->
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
}
