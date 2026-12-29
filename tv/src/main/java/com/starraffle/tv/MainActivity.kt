package com.starraffle.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.starraffle.tv.ui.TvRaffleRoot

/**
 * TV 端入口：
 * - 固定 `960×540dp` 逻辑画布（`minOf(widthPixels / 960f, heightPixels / 540f)`），消除不同电视 DPI 与宽屏缩放差异。
 * - 全屏沉浸 + 常亮不息屏，避免抽奖中途被电视屏保打断。
 * - 统一在 `dispatchKeyEvent` 拦截方向键、OK（含长按蓄力）、数字键、菜单键与返回键，音量键直接放行给电视系统。
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: TvRaffleController
    private var okPressed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        controller = TvRaffleController(
            context = this,
            scope = lifecycleScope,
            onExitApp = { finish() },
        )

        val metrics = resources.displayMetrics
        val canvasDensity = Density(minOf(metrics.widthPixels / 960f, metrics.heightPixels / 540f), 1f)
        setContent {
            CompositionLocalProvider(LocalDensity provides canvasDensity) {
                TvRaffleRoot(controller)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.onStart()
    }

    override fun onStop() {
        okPressed = false
        controller.onStop()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && okPressed) {
            okPressed = false
            controller.onStop()
        }
    }

    override fun onDestroy() {
        controller.onDestroy()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            -> return super.dispatchKeyEvent(event)

            KeyEvent.KEYCODE_DPAD_UP -> { if (isDown) controller.onKey(RemoteKey.UP); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (isDown) controller.onKey(RemoteKey.DOWN); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (isDown) controller.onKey(RemoteKey.LEFT); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (isDown) controller.onKey(RemoteKey.RIGHT); return true }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A,
            -> {
                if (isDown && event.repeatCount == 0) {
                    okPressed = true
                    controller.beginOkChargeIfEligible()
                } else if (!isDown && okPressed) {
                    okPressed = false
                    controller.releaseOkFromCharge()
                }
                return true
            }

            KeyEvent.KEYCODE_MENU -> {
                if (!isDown) controller.onKey(RemoteKey.MENU)
                return true
            }

            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            -> {
                if (!isDown) controller.onKey(RemoteKey.BACK)
                return true
            }

            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                if (isDown) controller.onDigitKey(event.keyCode - KeyEvent.KEYCODE_0)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
