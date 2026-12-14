package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/**
 * オーバーレイの動作確認用画面 (デバッグビルドのみ)。
 *
 * adb から `am start -n io.github.zaochuan5854.twitchoverlay/.overlay.OverlayDebugActivity` で開ける。
 */
class OverlayDebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        val startButton = Button(this).apply {
            text = "start"
            setOnClickListener {
                val channel = channelInput.text.toString().trim()
                if (channel.isEmpty()) {
                    Toast.makeText(this@OverlayDebugActivity, "Enter a channel name", Toast.LENGTH_SHORT)
                        .show()
                } else {
                    OverlayController.start(this@OverlayDebugActivity, channel)
                }
            }
        }

        val stopButton = Button(this).apply {
            text = "stop"
            setOnClickListener {
                OverlayController.stop(this@OverlayDebugActivity)
            }
        }

        root.addView(channelInput)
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
}
