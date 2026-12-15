package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Activity
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import io.github.zaochuan5854.twitchoverlay.overlay.engine.FramePacing
import io.github.zaochuan5854.twitchoverlay.overlay.render.RendererKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * オーバーレイの動作確認・消費電力計測用の画面 (デバッグ・benchmark ビルドのみ)。
 *
 * 画面から操作するほか、adb から extras 付きで起動すると画面を出さずに操作して閉じる (計測スクリプト用):
 * ```
 * # 擬似コメント 10 件/秒を GL で流す
 * adb shell am start -n io.github.zaochuan5854.twitchoverlay/io.github.zaochuan5854.twitchoverlay.overlay.OverlayDebugActivity \
 *     --es cmd start --es channel synthetic --es renderer gl --ef rate 10
 * # 電力プリセットを指定して流す (performance|balance|battery|custom。設定に保存してから開始する)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --es preset balance
 * # 描画 fps を指定して流す (最も近い約数の fps のカスタムプリセットにして保存してから開始する)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --ei fps 60
 * # ADPF・低解像度描画の設定を指定して流す (指定したものだけ設定に保存してから開始する)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --ez adpf false --ez lowres true
 * # フレームタイミング方式を指定して流す (choreographer|present。設定には保存しない)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --es pacing choreographer
 * # 実際のチャットを Canvas で流す
 * adb shell am start -n ... --es cmd start --es channel <login> --es renderer canvas
 * # 設定だけを保存する (オーバーレイは開始しない。計測後に元に戻す用)
 * adb shell am start -n ... --es cmd preset --es preset balance
 * adb shell am start -n ... --es cmd fps --ei fps 60
 * # 停止
 * adb shell am start -n ... --es cmd stop
 * ```
 */
class OverlayDebugActivity : Activity() {
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleCommand(intent)) return
        buildUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCommand(intent)
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    /** extras の `cmd` があれば実行して true。画面は処理が終わったら閉じる。 */
    private fun handleCommand(intent: Intent?): Boolean {
        val cmd = intent?.getStringExtra(EXTRA_CMD) ?: return false
        when (cmd) {
            "start" -> {
                val channel = intent.getStringExtra(EXTRA_CHANNEL_NAME) ?: "synthetic"
                val renderer = parseRenderer(intent.getStringExtra(EXTRA_RENDERER_NAME))
                val rate = intent.getFloatExtra(EXTRA_RATE, 0f).toDouble()
                val fps = intent.getIntExtra(EXTRA_FPS, 0).takeIf { it > 0 }
                val preset = if (intent.hasExtra(EXTRA_PRESET)) {
                    parsePreset(intent.getStringExtra(EXTRA_PRESET))
                } else {
                    null
                }
                val adpf = if (intent.hasExtra(EXTRA_ADPF)) intent.getBooleanExtra(EXTRA_ADPF, true) else null
                val lowres = if (intent.hasExtra(EXTRA_LOWRES)) {
                    intent.getBooleanExtra(EXTRA_LOWRES, false)
                } else {
                    null
                }
                val pacing = parsePacing(intent.getStringExtra(EXTRA_PACING))
                if (fps != null || preset != null || adpf != null || lowres != null) {
                    // 設定の保存が終わってから開始する (サービスが古い設定で読み始めないように)。
                    saveSettingsThen(preset, fps, adpf, lowres) {
                        OverlayController.start(this, channel, renderer, rate, pacing)
                        finish()
                    }
                } else {
                    OverlayController.start(this, channel, renderer, rate, pacing)
                    finish()
                }
            }
            "fps" -> {
                val fps = intent.getIntExtra(EXTRA_FPS, 0)
                if (fps > 0) {
                    saveSettingsThen(preset = null, fps = fps, adpf = null, lowres = null) { finish() }
                } else {
                    finish()
                }
            }
            "preset" -> {
                val preset = parsePreset(intent.getStringExtra(EXTRA_PRESET))
                if (preset != null) {
                    saveSettingsThen(preset = preset, fps = null, adpf = null, lowres = null) { finish() }
                } else {
                    finish()
                }
            }
            "stop" -> {
                OverlayController.stop(this)
                finish()
            }
            else -> finish()
        }
        return true
    }

    /**
     * 指定された設定 (null でないもの) を保存してから [action] を実行する。
     * fps は最も近い選択肢の divisor をカスタムプリセットに保存する。
     * 保存に失敗しても [action] は実行する。
     */
    private fun saveSettingsThen(
        preset: PowerPreset?,
        fps: Int?,
        adpf: Boolean?,
        lowres: Boolean?,
        action: () -> Unit,
    ) {
        val store = OverlaySettingsStore(this)
        activityScope.launch {
            try {
                val hardwareHz = hardwareRefreshRateHz()
                store.update { current ->
                    var next = current
                    if (preset != null) {
                        next = PowerPresetTransitions.selectPreset(next, preset)
                    }
                    if (fps != null) {
                        val option = FrameRateOptions.nearestOption(hardwareHz, fps.toFloat())
                        next = if (option != null) {
                            PowerPresetTransitions.editPower(next, hardwareHz) {
                                it.copy(frameRateDivisor = option.divisor)
                            }
                        } else {
                            next.copy(preset = PowerPreset.CUSTOM)
                        }
                    }
                    if (adpf != null) {
                        val resolved = OverlaySettingsResolver.resolve(next, hardwareHz)
                        if (adpf != resolved.adpfEnabled) {
                            next = PowerPresetTransitions.editPower(next, hardwareHz) {
                                it.copy(adpfEnabled = adpf)
                            }
                        }
                    }
                    if (lowres != null) {
                        val resolved = OverlaySettingsResolver.resolve(next, hardwareHz)
                        if (lowres != resolved.lowResolution) {
                            next = PowerPresetTransitions.editPower(next, hardwareHz) {
                                it.copy(lowResolution = lowres)
                            }
                        }
                    }
                    next
                }
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Failed to save settings preset=$preset fps=$fps adpf=$adpf lowres=$lowres",
                    e,
                )
            }
            action()
        }
    }

    private fun hardwareRefreshRateHz(): Float {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.hardwareRefreshRateHz() ?: 0f
    }

    private fun buildUi() {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val channelInput = EditText(this).apply {
            hint = "channel name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        val rateInput = EditText(this).apply {
            hint = "synthetic comments/sec (0 = real chat)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine()
        }
        val rendererGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val rendererButtons = RendererKind.entries.mapIndexed { index, kind ->
            RadioButton(this).apply {
                id = View.generateViewId()
                text = kind.name
                isChecked = index == 0
            }.also { rendererGroup.addView(it) }
        }

        val startButton = Button(this).apply {
            text = getString(R.string.overlay_debug_start)
            setOnClickListener {
                val rate = rateInput.text.toString().toDoubleOrNull() ?: 0.0
                val channel = channelInput.text.toString().trim().ifEmpty { if (rate > 0) "synthetic" else "" }
                if (channel.isEmpty()) {
                    Toast.makeText(this@OverlayDebugActivity, "Enter a channel name", Toast.LENGTH_SHORT).show()
                } else {
                    val selectedIndex = rendererButtons.indexOfFirst { it.isChecked }.coerceAtLeast(0)
                    val kind = RendererKind.entries[selectedIndex]
                    OverlayController.start(this@OverlayDebugActivity, channel, kind, rate)
                }
            }
        }

        val stopButton = Button(this).apply {
            text = getString(R.string.overlay_debug_stop)
            setOnClickListener { OverlayController.stop(this@OverlayDebugActivity) }
        }

        root.addView(channelInput)
        root.addView(rateInput)
        root.addView(rendererGroup)
        root.addView(startButton)
        root.addView(stopButton)
        setContentView(root)

        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(
                dp(24) + bars.left,
                dp(24) + bars.top,
                dp(24) + bars.right,
                dp(24) + bars.bottom,
            )
            insets
        }
    }

    private fun parseRenderer(name: String?): RendererKind =
        RendererKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: RendererKind.GL

    private fun parsePacing(name: String?): FramePacing? =
        FramePacing.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun parsePreset(name: String?): PowerPreset? =
        PowerPreset.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private companion object {
        const val TAG = "OverlayDebugActivity"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_CHANNEL_NAME = "channel"
        const val EXTRA_RENDERER_NAME = "renderer"
        const val EXTRA_RATE = "rate"
        const val EXTRA_FPS = "fps"
        const val EXTRA_PRESET = "preset"
        const val EXTRA_ADPF = "adpf"
        const val EXTRA_LOWRES = "lowres"
        const val EXTRA_PACING = "pacing"
    }
}
