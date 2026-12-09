package com.tubegate.family

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*

class AppBlockerService : AccessibilityService() {

    private lateinit var store: GateStateStore
    private lateinit var windowManager: WindowManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var blurOverlayView: View? = null
    private var currentForegroundApp: String = ""
    private var lastSyncMs: Long = 0L
    private var lastDrainMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = GateStateStore(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (store.getRole() != "child") {
            hideBlurOverlay()
            return
        }

        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        currentForegroundApp = pkg

        val now = System.currentTimeMillis()
        if (now - lastSyncMs > 15_000L) {
            lastSyncMs = now
            serviceScope.launch {
                store.syncChildFromServer()
                evaluateCurrentApp(currentForegroundApp)
            }
        }

        evaluateCurrentApp(pkg)
    }

    private fun evaluateCurrentApp(pkg: String) {
        val matchedPlatform = GateStateStore.PLATFORM_PACKAGES.entries
            .firstOrNull { (_, packages) -> pkg in packages }
            ?.key

        if (matchedPlatform == null) {
            hideBlurOverlay()
            return
        }

        if (store.isRestricted()) {
            showBlurOverlay(matchedPlatform)
        } else {
            hideBlurOverlay()
            val now = System.currentTimeMillis()
            if (now - lastDrainMs >= 15_000L) {
                lastDrainMs = now
                serviceScope.launch {
                    val remaining = store.consumeSeconds(15, matchedPlatform.replaceFirstChar { it.uppercase() })
                    if (remaining <= 0 || store.isRestricted()) {
                        showBlurOverlay(matchedPlatform)
                    }
                }
            }
        }
    }

    private fun showBlurOverlay(platform: String) {
        if (blurOverlayView != null) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E60F172A"))
            setPadding(64, 64, 64, 64)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRenderEffect(RenderEffect.createBlurEffect(28f, 28f, Shader.TileMode.CLAMP))
            }
        }

        val title = TextView(this).apply {
            text = if (store.isClassLocked()) {
                "Class Focus Lock Active"
            } else {
                "${platform.replaceFirstChar { it.uppercase() }} Blurred — 0m Left"
            }
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = if (store.isClassLocked()) {
                "Your teacher locked social & video apps during class hours."
            } else {
                "Complete a classroom quiz to earn screen time and unblur content."
            }
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }

        val quizBtn = Button(this).apply {
            text = "Take a Quiz to Earn Time"
            setBackgroundColor(Color.parseColor("#4F46E5"))
            setTextColor(Color.WHITE)
            setPadding(48, 24, 48, 24)
            setOnClickListener {
                hideBlurOverlay()
                val launch = Intent(this@AppBlockerService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                startActivity(launch)
            }
        }

        container.addView(title)
        container.addView(subtitle)
        container.addView(quizBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            windowManager.addView(container, params)
            blurOverlayView = container
        } catch (_: Exception) {
        }
    }

    private fun hideBlurOverlay() {
        blurOverlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
            blurOverlayView = null
        }
    }

    override fun onInterrupt() {
        hideBlurOverlay()
    }

    override fun onDestroy() {
        hideBlurOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }
}
