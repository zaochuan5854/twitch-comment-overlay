package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import io.github.zaochuan5854.twitchoverlay.overlay.render.RendererKind

/**
 * オーバーレイの動作確認・消費電力計測用の画面 (デバッグビルドのみ)。
 *
 * 画面から操作するほか、adb から extras 付きで起動すると画面を出さずに操作して閉じる (計測スクリプト用):
 * ```
 * # 擬似コメント 10 件/秒を GL で流す
 * adb shell am start -n io.github.zaochuan5854.twitchoverlay/io.github.zaochuan5854.twitchoverlay.overlay.OverlayDebugActivity \
 *     --es cmd start --es channel synthetic --es renderer gl --ef rate 10
 * # 実際のチャットを Canvas で流す
 * adb shell am start -n ... --es cmd start --es channel <login> --es renderer canvas
 * # 停止
 * adb shell am start -n ... --es cmd stop
 * ```
 */
class OverlayDebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleCommand(intent)) {
            finish()
            return
        }
        buildUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (handleCommand(intent)) finish()
    }

    /** extras の `cmd` があれば実行して true。 */
    private fun handleCommand(intent: Intent?): Boolean {
        val cmd = intent?.getStringExtra(EXTRA_CMD) ?: return false
        when (cmd) {
            "start" -> {
                val channel = intent.getStringExtra(EXTRA_CHANNEL_NAME) ?: "synthetic"
                val renderer = parseRenderer(intent.getStringExtra(EXTRA_RENDERER_NAME))
                val rate = intent.getFloatExtra(EXTRA_RATE, 0f).toDouble()
                OverlayController.start(this, channel, renderer, rate)
            }
            "stop" -> OverlayController.stop(this)
        }
        return true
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

    private companion object {
        const val EXTRA_CMD = "cmd"
        const val EXTRA_CHANNEL_NAME = "channel"
        const val EXTRA_RENDERER_NAME = "renderer"
        const val EXTRA_RATE = "rate"
    }
}
