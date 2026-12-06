package com.tubegate.family

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors

class AppBlockerService : AccessibilityService() {

    private val executor = Executors.newSingleThreadExecutor()
    private var lastSyncMs = 0L
    private var lastRedirectMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (GateStateStore.getRole(this) != "kid") return

        val now = System.currentTimeMillis()
        if (now - lastSyncMs > 3000) {
            lastSyncMs = now
            executor.execute { GateStateStore.syncChildFromServer(this) }
        }

        val pkg = event?.packageName?.toString() ?: return
        val locked = GateStateStore.lockedPlatforms

        // 1. Check native packages (YouTube, TikTok, Facebook, Instagram)
        for (platformKey in locked) {
            val pkgs = GateStateStore.PLATFORM_PACKAGES[platformKey] ?: continue
            if (pkg in pkgs) {
                redirectToTubeGate()
                return
            }
        }

        // 2. Check URL bar inside mobile browsers
        if (pkg.contains("chrome") || pkg.contains("browser") || pkg.contains("firefox") || pkg.contains("edge")) {
            val root = rootInActiveWindow ?: return
            if (containsLockedDomain(root, locked)) {
                redirectToTubeGate()
            }
        }
    }

    private fun containsLockedDomain(node: AccessibilityNodeInfo?, locked: Set<String>): Boolean {
        if (node == null) return false
        val text = node.text?.toString()?.lowercase() ?: ""
        if (node.className == "android.widget.EditText" && text.isNotEmpty()) {
            for (platformKey in locked) {
                val domains = GateStateStore.PLATFORM_DOMAINS[platformKey] ?: continue
                if (domains.any { text.contains(it) }) return true
            }
        }
        for (i in 0 until node.childCount) {
            if (containsLockedDomain(node.getChild(i), locked)) return true
        }
        return false
    }

    private fun redirectToTubeGate() {
        val now = System.currentTimeMillis()
        if (now - lastRedirectMs < 1200) return
        lastRedirectMs = now

        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        startActivity(intent)
    }

    override fun onInterrupt() {}
}