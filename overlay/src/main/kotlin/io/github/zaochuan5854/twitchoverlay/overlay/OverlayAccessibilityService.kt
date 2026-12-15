package io.github.zaochuan5854.twitchoverlay.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 互換モード用のアクセシビリティサービス。
 *
 * オーバーレイウィンドウを `TYPE_ACCESSIBILITY_OVERLAY` として表示するためだけに使う。
 * 画面の内容は読まず、イベントも受け取らない (設定 XML で 0 は指定できないため、
 * 最も発生しない種類の `typeAnnouncement` だけを購読し、`onAccessibilityEvent` は何もしない)。
 * ジェスチャーやキー操作の監視もしない。ポーリングや wake lock も持たない。
 * 有効・無効はシステム設定でユーザーが切り替える。
 *
 * 接続状態は [OverlayAccessibilityState] でプロセス内に共有し、[OverlayService] が
 * ウィンドウの種類を切り替えるために監視する。
 */
class OverlayAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        OverlayAccessibilityState.onConnected(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        OverlayAccessibilityState.onDisconnected(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        OverlayAccessibilityState.onDisconnected(this)
        super.onDestroy()
    }
}

/** [OverlayAccessibilityService] の接続状態をプロセス内で共有するホルダー。 */
internal object OverlayAccessibilityState {
    private val _service = MutableStateFlow<OverlayAccessibilityService?>(null)
    val service: StateFlow<OverlayAccessibilityService?> = _service.asStateFlow()

    @Synchronized
    fun onConnected(service: OverlayAccessibilityService) {
        _service.value = service
    }

    @Synchronized
    fun onDisconnected(service: OverlayAccessibilityService) {
        if (_service.value === service) {
            _service.value = null
        }
    }
}
