package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.BaranApplication
import com.example.data.BaranSessionEngine
import com.example.data.NormalizedPoint
import com.example.data.NormalizedRect
import com.example.data.ReportParser

/**
 * Android AccessibilityService providing:
 * 1. Fast report text scanning inside the selected zone (or full screen) across apps.
 * 2. Ultra-fast 2-tap gesture auto-clicker (`performFastChatOpenSequence`) to open chat + input field.
 * 3. Direct editable text fallback injection when needed.
 *
 * When our transparent buttonless keyboard (`BaranInputMethodService`) is active, it is treated
 * as the authoritative source of chat open/close events so Accessibility never prematurely marks
 * chat closed.
 */
class BaranAccessibilityService : AccessibilityService() {

    private var chatWasOpen = false
    private var lastScanTimeMs = 0L
    private var lastMyIdScanTimeMs = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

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

        if (pkg == packageName.lowercase()) return
        if (pkg == "com.android.systemui") return

        val settings = engine.state.value.settings
        if (!settings.scanAllApps) {
            val allowed = settings.allowedPackages
            val isTargetGame = allowed.any { filter -> pkg.contains(filter) }
            if (!isTargetGame) {
                if (chatWasOpen && !BaranInputMethodService.isChatInputCurrentlyOpen()) {
                    chatWasOpen = false
                    engine.onChatInputClosed()
                }
                engine.updateForegroundContext(pkg, 0)
                return
            }
        }

        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && now - lastScanTimeMs < 130L) {
            return
        }
        lastScanTimeMs = now

        val screenSize = getScreenSize()
        val zonePx = toPixelRect(settings.detectionZone, screenSize.first, screenSize.second)
        val shouldScanMyId = settings.myIdZoneConfigured &&
            (settings.myPlayerId.isBlank() || now - lastMyIdScanTimeMs >= 2500L)
        val myIdZonePx = if (shouldScanMyId) {
            lastMyIdScanTimeMs = now
            toPixelRect(settings.myIdZone, screenSize.first, screenSize.second)
        } else null
        val scanFullScreen = settings.scanFullScreen

        var foundEditable = false
        var scannedChatNodes = 0
        val candidateLines = LinkedHashSet<String>()
        val myIdCandidates = ArrayList<String>()

        event.text?.forEach { cs ->
            val t = cs?.toString()?.trim()
            if (!t.isNullOrEmpty() && hasReportShape(t)) {
                candidateLines.add(t)
            }
        }

        val roots = collectActiveRoots(event)
        val tmpBounds = Rect()
        roots.forEach { root ->
            traverseNodes(root, zonePx, scanFullScreen) { node, inZone, isEditable ->
                if (isEditable) foundEditable = true
                val text = node.text?.toString()?.trim()
                val desc = node.contentDescription?.toString()?.trim()

                if (myIdZonePx != null && (!text.isNullOrEmpty() || !desc.isNullOrEmpty())) {
                    node.getBoundsInScreen(tmpBounds)
                    if (!tmpBounds.isEmpty && Rect.intersects(tmpBounds, myIdZonePx)) {
                        if (!text.isNullOrEmpty()) myIdCandidates.add(text)
                        if (!desc.isNullOrEmpty()) myIdCandidates.add(desc)
                    }
                }

                if (!text.isNullOrEmpty() && (scanFullScreen || inZone)) {
                    scannedChatNodes++
                    if (hasReportShape(text)) {
                        candidateLines.add(text)
                    }
                }
                if (!desc.isNullOrEmpty() && (scanFullScreen || inZone)) {
                    if (hasReportShape(desc)) {
                        scannedChatNodes++
                        candidateLines.add(desc)
                    }
                }
            }
        }

        if (myIdZonePx != null && myIdCandidates.isNotEmpty()) {
            val combined = myIdCandidates.joinToString(" ")
            val detectedId = myIdCandidates.firstNotNullOfOrNull { ReportParser.extractOwnPlayerId(it) }
                ?: ReportParser.extractOwnPlayerId(combined)
            if (detectedId != null) {
                engine.setMyPlayerId(detectedId)
            }
        }

        val sourceLabel = friendlyAppLabel(pkg)
        var lastPreview: String? = null
        candidateLines.forEach { block ->
            block.split('\n', '\r').forEach { line ->
                val clean = line.trim()
                if (hasReportShape(clean)) {
                    val outcome = engine.ingestRawLine(clean, sourceLabel = sourceLabel)
                    if (outcome.report != null) {
                        lastPreview = clean.take(90)
                    }
                }
            }
        }

        engine.updateForegroundContext(
            packageName = pkg,
            chatNodeCount = scannedChatNodes,
            lastScannedPreview = lastPreview ?: engine.state.value.lastScannedPreview
        )

        // When Baran's transparent IME is connected, let it be the authoritative chat open/close detector
        if (BaranInputMethodService.instance != null) return

        val reliable = settings.reliableChatDetection
        if (foundEditable && !chatWasOpen) {
            chatWasOpen = true
            engine.onChatInputOpened(reliableDetection = reliable)
        } else if (!foundEditable && chatWasOpen) {
            chatWasOpen = false
            engine.onChatInputClosed()
        }
    }

    /**
     * Ultra-fast 2-point auto-clicker sequence:
     * 1. Taps [chatPoint] (inside chat zone) to open the game chat.
     * 2. Waits [delayBetweenMs] (default 90ms).
     * 3. Taps [inputPoint] to open the input field & trigger Baran transparent keyboard.
     */
    fun performFastChatOpenSequence(
        chatPoint: NormalizedPoint,
        inputPoint: NormalizedPoint,
        delayBetweenMs: Long = 90L
    ): Boolean {
        val (sw, sh) = getScreenSize()
        val p1x = (chatPoint.x * sw).coerceIn(1f, (sw - 1).toFloat())
        val p1y = (chatPoint.y * sh).coerceIn(1f, (sh - 1).toFloat())
        val p2x = (inputPoint.x * sw).coerceIn(1f, (sw - 1).toFloat())
        val p2y = (inputPoint.y * sh).coerceIn(1f, (sh - 1).toFloat())

        val firstTapOk = dispatchFastTap(p1x, p1y)
        mainHandler.postDelayed({
            dispatchFastTap(p2x, p2y)
        }, delayBetweenMs.coerceIn(40L, 450L))
        return firstTapOk
    }

    private fun dispatchFastTap(x: Float, y: Float, durationMs: Long = 28L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching {
            dispatchGesture(gesture, null, null)
        }.getOrDefault(false)
    }

    private fun collectActiveRoots(event: AccessibilityEvent?): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>(3)

        runCatching {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (w in allWindows) {
                    val root = w.root ?: continue
                    val rootPkg = root.packageName?.toString()?.lowercase() ?: continue
                    if (rootPkg == packageName.lowercase() || rootPkg == "com.android.systemui") continue
                    list.add(root)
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
        val setOk = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) return false

        // Wait briefly for the game to accept the text, then submit via ACTION_IME_ENTER or Send button
        mainHandler.postDelayed({
            trySubmitVisibleChat()
        }, 65L)
        return true
    }

    /**
     * Attempts to submit whatever command is currently inside the visible chat input box:
     * 1. ACTION_IME_ENTER on API 30+ (Android's native IME Send/Enter action).
     * 2. Clicking a visible Send/Отправить button next to the chat input if text remains.
     */
    fun trySubmitVisibleChat(): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString()?.lowercase() ?: return false
        if (pkg == packageName.lowercase() || pkg == "com.android.systemui") return false

        val editable = findEditableNode(root)
        var submitted = false
        if (editable != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            submitted = runCatching {
                editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }.getOrDefault(false)
        }

        if (!submitted) {
            submitted = findSendButtonNode(root)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        } else {
            // Double-check shortly after: if the input still holds a slash command, click Send button too
            mainHandler.postDelayed({
                val freshRoot = rootInActiveWindow ?: return@postDelayed
                val freshEditable = findEditableNode(freshRoot) ?: return@postDelayed
                val currentText = freshEditable.text?.toString()?.trim().orEmpty()
                if (currentText.startsWith("/")) {
                    findSendButtonNode(freshRoot)?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }, 85L)
        }
        return submitted
    }

    private fun findSendButtonNode(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        if (node.isVisibleToUser && node.isClickable && !node.isEditable) {
            val label = buildString {
                node.text?.let { append(it.toString().lowercase()).append(' ') }
                node.contentDescription?.let { append(it.toString().lowercase()).append(' ') }
                node.viewIdResourceName?.let { append(it.lowercase()) }
            }
            if (SEND_BUTTON_HINTS.any { label.contains(it) }) {
                return node
            }
        }
        val count = node.childCount.coerceAtMost(80)
        for (i in 0 until count) {
            val found = findSendButtonNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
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
        depth: Int = 0,
        onNode: (AccessibilityNodeInfo, Boolean, Boolean) -> Unit
    ) {
        if (node == null || depth > 24) return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val inZone = if (scanFullScreen) true else !bounds.isEmpty && Rect.intersects(bounds, zonePx)
        val isEditable = node.isVisibleToUser &&
            (node.isEditable || node.className?.toString()?.contains("EditText", ignoreCase = true) == true)

        onNode(node, inZone, isEditable)

        val count = node.childCount.coerceAtMost(120)
        for (i in 0 until count) {
            traverseNodes(node.getChild(i), zonePx, scanFullScreen, depth + 1, onNode)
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
        private val SEND_BUTTON_HINTS = listOf(
            "отправить", "send", "submit", "enter", "btn_send", "chat_send", "iv_send", "img_send"
        )

        @Volatile
        var instance: BaranAccessibilityService? = null
            private set
    }
}
