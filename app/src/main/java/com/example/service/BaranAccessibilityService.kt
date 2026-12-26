package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.BaranApplication
import com.example.data.BaranSessionEngine
import com.example.data.NormalizedRect

/**
 * Permitted Android AccessibilityService that scans visible text for Grand Mobile reports
 * inside the user-selected detection zone (or full screen when enabled).
 *
 * When `settings.scanAllApps` is enabled (default), works across any app including
 * Google Search, Chrome, Telegram, Notes, and Grand Mobile — while ignoring our own
 * app package and SystemUI to prevent recursive/status-bar noise.
 */
class BaranAccessibilityService : AccessibilityService() {

    private var chatWasOpen = false
    private var lastScanTimeMs = 0L

    private val sessionEngine: BaranSessionEngine?
        get() = (application as? BaranApplication)?.sessionEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        sessionEngine?.setAccessibilityConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val engine = sessionEngine ?: return
        val pkg = event?.packageName?.toString()?.lowercase() ?: return

        // Never read our own UI (prevents recursive Test Mode loops)
        if (pkg == packageName.lowercase()) return
        // Skip system status bar / lockscreen noise
        if (pkg == "com.android.systemui") return

        val settings = engine.state.value.settings
        if (!settings.scanAllApps) {
            val allowed = settings.allowedPackages
            val isTargetGame = allowed.any { filter -> pkg.contains(filter) }
            if (!isTargetGame) {
                if (chatWasOpen) {
                    chatWasOpen = false
                    engine.onChatInputClosed()
                }
                engine.updateForegroundContext(pkg, 0)
                return
            }
        }

        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && now - lastScanTimeMs < 110L) {
            return
        }
        lastScanTimeMs = now

        val screenSize = getScreenSize()
        val zonePx = toPixelRect(settings.detectionZone, screenSize.first, screenSize.second)
        val scanFullScreen = settings.scanFullScreen

        var foundEditable = false
        var scannedChatNodes = 0
        val candidateLines = LinkedHashSet<String>()

        // Directly inspect event.text too (helps catch live typing in Google Search / Chrome omnibox)
        event.text?.forEach { cs ->
            val t = cs?.toString()?.trim()
            if (!t.isNullOrEmpty() && hasReportShape(t)) {
                candidateLines.add(t)
            }
        }

        val roots = collectActiveRoots(event)
        roots.forEach { root ->
            traverseNodes(root, zonePx, scanFullScreen) { node, inZone, isEditable ->
                if (isEditable) {
                    foundEditable = true
                }
                val text = node.text?.toString()?.trim()
                if (!text.isNullOrEmpty() && (scanFullScreen || inZone)) {
                    scannedChatNodes++
                    if (hasReportShape(text)) {
                        candidateLines.add(text)
                    }
                }
                val desc = node.contentDescription?.toString()?.trim()
                if (!desc.isNullOrEmpty() && (scanFullScreen || inZone)) {
                    if (hasReportShape(desc)) {
                        scannedChatNodes++
                        candidateLines.add(desc)
                    }
                }
            }
        }

        val sourceLabel = friendlyAppLabel(pkg)
        var lastPreview: String? = null
        candidateLines.forEach { block ->
            block.split('\n', '\r').forEach { line ->
                val clean = line.trim()
                if (hasReportShape(clean)) {
                    lastPreview = clean.take(90)
                    engine.ingestRawLine(clean, sourceLabel = sourceLabel)
                }
            }
        }

        engine.updateForegroundContext(
            packageName = pkg,
            chatNodeCount = scannedChatNodes,
            lastScannedPreview = lastPreview ?: engine.state.value.lastScannedPreview
        )

        val reliable = settings.reliableChatDetection
        if (foundEditable && !chatWasOpen) {
            chatWasOpen = true
            engine.onChatInputOpened(reliableDetection = reliable)
        } else if (!foundEditable && chatWasOpen) {
            chatWasOpen = false
            engine.onChatInputClosed()
        }
    }

    private fun collectActiveRoots(event: AccessibilityEvent?): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>(3)
        val seenPkg = HashSet<String>()

        runCatching {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (w in allWindows) {
                    val root = w.root ?: continue
                    val rootPkg = root.packageName?.toString()?.lowercase() ?: continue
                    if (rootPkg == packageName.lowercase() || rootPkg == "com.android.systemui") continue
                    list.add(root)
                    seenPkg.add(rootPkg)
                }
            }
        }

        if (list.isEmpty()) {
            rootInActiveWindow?.let { root ->
                val rootPkg = root.packageName?.toString()?.lowercase()
                if (rootPkg != packageName.lowercase() && rootPkg != "com.android.systemui") {
                    list.add(root)
                }
            }
        }

        if (list.isEmpty()) {
            event?.source?.let { src ->
                val srcPkg = src.packageName?.toString()?.lowercase()
                if (srcPkg != packageName.lowercase() && srcPkg != "com.android.systemui") {
                    list.add(src)
                }
            }
        }
        return list
    }

    private fun hasReportShape(text: String): Boolean {
        return text.length >= 6 &&
            text.contains('[') &&
            text.contains(']') &&
            text.contains(':')
    }

    private fun friendlyAppLabel(pkg: String): String = when {
        pkg.contains("grand") -> "Grand Mobile"
        pkg.contains("googlequicksearchbox") -> "Google"
        pkg.contains("chrome") -> "Chrome"
        pkg.contains("telegram") -> "Telegram"
        pkg.contains("discord") -> "Discord"
        pkg.contains("youtube") -> "YouTube"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    /**
     * Safely inserts a command into the active editable field.
     * In scanAllApps mode works in any non-self app; otherwise checks targetPackageFilter.
     */
    fun tryInjectCommand(command: String): Boolean {
        val engine = sessionEngine ?: return false
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString()?.lowercase() ?: return false
        if (pkg == packageName.lowercase() || pkg == "com.android.systemui") return false

        val settings = engine.state.value.settings
        if (!settings.scanAllApps) {
            if (settings.allowedPackages.none { pkg.contains(it) }) {
                return false
            }
        }

        val editable = findEditableNode(root) ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, command)
        }
        val setTextOk = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (setTextOk) {
            return true
        }
        return editable.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser &&
            (node.isEditable || node.className?.toString()?.contains("EditText", ignoreCase = true) == true)
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun traverseNodes(
        node: AccessibilityNodeInfo?,
        zonePx: Rect,
        scanFullScreen: Boolean,
        onNode: (AccessibilityNodeInfo, Boolean, Boolean) -> Unit
    ) {
        if (node == null) return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val inZone = if (scanFullScreen) {
            true
        } else {
            !bounds.isEmpty && Rect.intersects(bounds, zonePx)
        }
        val isEditable = node.isVisibleToUser &&
            (node.isEditable || node.className?.toString()?.contains("EditText", ignoreCase = true) == true)

        onNode(node, inZone, isEditable)

        val count = node.childCount.coerceAtMost(200)
        for (i in 0 until count) {
            traverseNodes(node.getChild(i), zonePx, scanFullScreen, onNode)
        }
    }

    private fun toPixelRect(norm: NormalizedRect, w: Int, h: Int): Rect {
        return Rect(
            (norm.left * w).toInt(),
            (norm.top * h).toInt(),
            (norm.right * w).toInt(),
            (norm.bottom * h).toInt()
        )
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        val displayManager = getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        display?.getRealMetrics(dm)
        return if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            dm.widthPixels to dm.heightPixels
        } else {
            resources.displayMetrics.widthPixels to resources.displayMetrics.heightPixels
        }
    }

    override fun onInterrupt() {
        chatWasOpen = false
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        sessionEngine?.setAccessibilityConnected(false)
    }

    companion object {
        @Volatile
        var instance: BaranAccessibilityService? = null
            private set
    }
}
