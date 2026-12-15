package io.github.zaochuan5854.twitchoverlay.overlay

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * `filterTouchesWhenObscured` を有効にした「安全なアプリ」を模擬するデバッグ画面。
 *
 * オーバーレイ (通常モード / 互換モード) の下に置いて `input tap` し、タップが届くかを確認する。
 * セキュアボタンは上に信頼できないウィンドウが重なるとタップを無視する。
 *
 * 注意: Android の InputDispatcher は同じ UID のウィンドウ同士では遮蔽イベント
 * (`FLAG_WINDOW_IS_OBSCURED`) を生成しないため、このアプリ自身のアクティビティでは
 * 通常モードでもタップが通る。別パッケージのアプリ (GitHub など) で確認すること。
 */
class SecureDebugActivity : Activity() {
    private var secureTaps = 0
    private var normalTaps = 0
    private lateinit var secureCountText: TextView
    private lateinit var normalCountText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val title = TextView(this).apply {
            text = "Secure Debug"
            textSize = 22f
        }
        val secureButton = Button(this).apply {
            text = "セキュアボタン"
            textSize = 24f
            filterTouchesWhenObscured = true
            setOnClickListener {
                secureTaps++
                updateCounts()
                Log.i(TAG, "secure tap count=$secureTaps")
            }
        }
        val normalButton = Button(this).apply {
            text = "通常ボタン"
            textSize = 20f
            setOnClickListener {
                normalTaps++
                updateCounts()
                Log.i(TAG, "normal tap count=$normalTaps")
            }
        }
        secureCountText = TextView(this).apply { textSize = 18f }
        normalCountText = TextView(this).apply { textSize = 18f }

        root.addView(title)
        root.addView(
            secureButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(220),
            ).apply { topMargin = dp(24) },
        )
        root.addView(secureCountText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) })
        root.addView(
            normalButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(120),
            ).apply { topMargin = dp(24) },
        )
        root.addView(normalCountText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) })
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
        updateCounts()
    }

    private fun updateCounts() {
        secureCountText.text = "セキュアボタンのタップ: $secureTaps"
        normalCountText.text = "通常ボタンのタップ: $normalTaps"
    }

    private companion object {
        const val TAG = "SecureDebugActivity"
    }
}
