package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.util.Log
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
 * オーバーレイの動作確認・消費電力計測用の画面 (デバッグビルドのみ)。
 *
 * 画面から操作するほか、adb から extras 付きで起動すると画面を出さずに操作して閉じる (計測スクリプト用):
 * ```
 * # 擬似コメント 10 件/秒を GL で流す
 * adb shell am start -n io.github.zaochuan5854.twitchoverlay/io.github.zaochuan5854.twitchoverlay.overlay.OverlayDebugActivity \
 *     --es cmd start --es channel synthetic --es renderer gl --ef rate 10
 * # 描画 fps を指定して流す (30/60/90/120。設定に保存してから開始する)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --ei fps 60
 * # ADPF・低解像度描画の設定を指定して流す (指定したものだけ設定に保存してから開始する)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --ez adpf false --ez lowres true
 * # フレームタイミング方式を指定して流す (choreographer|present。設定には保存しない)
 * adb shell am start -n ... --es cmd start --es channel synthetic --es renderer gl --ef rate 10 --es pacing choreographer
 * # 実際のチャットを Canvas で流す
 * adb shell am start -n ... --es cmd start --es channel <login> --es renderer canvas
 * # 描画 fps の設定だけを保存する (オーバーレイは開始しない。計測後に元に戻す用)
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
                val adpf = if (intent.hasExtra(EXTRA_ADPF)) intent.getBooleanExtra(EXTRA_ADPF, true) else null
                val lowres = if (intent.hasExtra(EXTRA_LOWRES)) {
                    intent.getBooleanExtra(EXTRA_LOWRES, false)
                } else {
                    null
                }
                val pacing = parsePacing(intent.getStringExtra(EXTRA_PACING))
                if (fps != null || adpf != null || lowres != null) {
                    // 設定の保存が終わってから開始する (サービスが古い設定で読み始めないように)。
                    saveSettingsThen(fps, adpf, lowres) {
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
                    saveSettingsThen(fps = fps, adpf = null, lowres = null) { finish() }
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
     * 保存に失敗しても [action] は実行する。
     */
    private fun saveSettingsThen(
        fps: Int?,
        adpf: Boolean?,
        lowres: Boolean?,
        action: () -> Unit,
    ) {
        val store = OverlaySettingsStore(this)
        activityScope.launch {
            try {
                store.update { current ->
                    current.copy(
                        fps = fps ?: current.fps,
                        adpfEnabled = adpf ?: current.adpfEnabled,
                        lowResolution = lowres ?: current.lowResolution,
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to save settings fps=$fps adpf=$adpf lowres=$lowres", e)
            }
            action()
        }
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
            RendererKind.entries.forEachIndexed { index, kind ->
                addView(RadioButton(this@OverlayDebugActivity).apply {
                    id = index + 1
                    text = kind.name
                })
            }
            check(1)
        }

        val startButton = Button(this).apply {
            text = "start"
            setOnClickListener {
                val rate = rateInput.text.toString().toDoubleOrNull() ?: 0.0
                val channel = channelInput.text.toString().trim().ifEmpty { if (rate > 0) "synthetic" else "" }
                if (channel.isEmpty()) {
                    Toast.makeText(this@OverlayDebugActivity, "Enter a channel name", Toast.LENGTH_SHORT).show()
                } else {
                    val kind = RendererKind.entries[rendererGroup.checkedRadioButtonId - 1]
                    OverlayController.start(this@OverlayDebugActivity, channel, kind, rate)
                }
            }
        }

        val stopButton = Button(this).apply {
            text = "stop"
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

    private companion object {
        const val TAG = "OverlayDebugActivity"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_CHANNEL_NAME = "channel"
        const val EXTRA_RENDERER_NAME = "renderer"
        const val EXTRA_RATE = "rate"
        const val EXTRA_FPS = "fps"
        const val EXTRA_ADPF = "adpf"
        const val EXTRA_LOWRES = "lowres"
        const val EXTRA_PACING = "pacing"
    }
}
