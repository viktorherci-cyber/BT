package com.example.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.BaranApplication
import com.example.data.BaranSessionEngine

/**
 * Custom completely transparent, buttonless keyboard (InputMethodService).
 *
 * Why:
 * 1. Other keyboards block the game screen and can't tell Baran Tools reliably when chat opens/closes.
 * 2. When active over Grand Mobile (or Google/Chrome/any external app), the input view is 100%
 *    transparent with NO buttons — the game chat remains fully open and unobstructed.
 * 3. `onStartInputView` / `onFinishInputView` give instant, rock-solid chat open/close events.
 * 4. Commands (/ans, /sp, /slap, /spawn) are inserted directly via `InputConnection.commitText`
 *    and submitted via EditorInfo send action / Enter — ZERO clipboard copying!
 *
 * Note: inside Baran Tools' own package, shows a tiny switcher bar so the user can easily pick
 * their regular keyboard to type custom reply presets without getting stuck.
 */
class BaranInputMethodService : InputMethodService() {

    private var isChatOpenForExternalApp = false
    private var activeExternalPackage: String? = null
    private var rootContainer: FrameLayout? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingSubmitRunnables = mutableListOf<Runnable>()

    private val engine: BaranSessionEngine?
        get() = (application as? BaranApplication)?.sessionEngine

    override fun onCreate() {
        super.onCreate()
        instance = this
        engine?.setCustomKeyboardConnected(true)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onCreateInputView(): View {
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        rootContainer = container
        renderTransparentOrSwitcher(isOwnApp = false)
        return container
    }

    private fun renderTransparentOrSwitcher(isOwnApp: Boolean) {
        val container = rootContainer ?: return
        container.removeAllViews()

        if (!isOwnApp) {
            // Completely transparent, buttonless 1dp anchor view over the game/app.
            val invisible = View(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                )
            }
            container.addView(invisible)
            return
        }

        // Inside Baran Tools itself, offer a compact keyboard-switcher strip so typing presets works.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#E613182B"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        bar.addView(TextView(this).apply {
            text = "Прозрачная клавиатура Baran активна"
            setTextColor(Color.parseColor("#FFBCC6E0"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        bar.addView(Button(this).apply {
            text = "Сменить"
            isAllCaps = false
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFFFFFFF"))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#FF8B5CF6"))
            }
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            }
        })
        container.addView(bar)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val pkg = info?.packageName?.lowercase()
        val isOwnApp = pkg == packageName.lowercase()
        renderTransparentOrSwitcher(isOwnApp = isOwnApp)

        if (isOwnApp || pkg == null) {
            isChatOpenForExternalApp = false
            activeExternalPackage = null
            return
        }

        activeExternalPackage = pkg
        isChatOpenForExternalApp = true
        engine?.setCustomKeyboardConnected(true)
        engine?.updateForegroundContext(packageName = pkg, chatNodeCount = engine?.state?.value?.detectedChatNodeCount ?: 0)
        // Instant, 100%-reliable chat open signal -> automatically inserts /ans or /sp if queued!
        engine?.onChatInputOpened(reliableDetection = true)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        cancelPendingSubmits()
        if (isChatOpenForExternalApp) {
            isChatOpenForExternalApp = false
            engine?.onChatInputClosed()
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        cancelPendingSubmits()
        if (isChatOpenForExternalApp) {
            isChatOpenForExternalApp = false
            engine?.onChatInputClosed()
        }
    }

    /**
     * Inserts a command directly into the currently open chat field and reliably SUBMITS it:
     * 1. Commits text (finishing any pending composing text first).
     * 2. After 60ms, invokes the editor's Send/Done/Go action (giving games time to sync buffer).
     * 3. If chat stays open and text is still present after 90ms, sends hardware-style KEYCODE_ENTER.
     * 4. If chat still holds the text after another 90ms, asks Accessibility to invoke ACTION_IME_ENTER
     *    or click the visible Send button.
     * All follow-up steps auto-cancel the moment the game closes the chat input!
     */
    fun insertAndSubmit(command: String, pressEnter: Boolean = true): Boolean {
        val ic = currentInputConnection ?: return false
        val pkg = currentInputEditorInfo?.packageName?.lowercase()
        if (pkg == packageName.lowercase()) return false

        cancelPendingSubmits()

        val inserted = runCatching {
            ic.beginBatchEdit()
            ic.finishComposingText()
            ic.commitText(command, 1)
            ic.endBatchEdit()
            true
        }.getOrDefault(false)

        if (!inserted) return false
        if (!pressEnter) return true

        val actionId = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val primaryAction = when (actionId) {
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_NEXT -> actionId
            else -> EditorInfo.IME_ACTION_SEND
        }

        // Step 1: Wait briefly for the game's EditText buffer to receive commitText, then trigger editor action.
        scheduleSubmitStep(60L) {
            val activeIc = currentInputConnection ?: return@scheduleSubmitStep
            if (!isChatOpenForExternalApp) return@scheduleSubmitStep
            runCatching {
                activeIc.performEditorAction(primaryAction)
            }

            // Step 2: Many Android/Unity games return true from performEditorAction without sending.
            // Check if the command is still sitting unsent in the field; if so, fire KEYCODE_ENTER.
            scheduleSubmitStep(90L) {
                val enterIc = currentInputConnection ?: return@scheduleSubmitStep
                if (!isChatOpenForExternalApp) return@scheduleSubmitStep
                if (!isCommandLikelyStillUnsent(enterIc, command)) return@scheduleSubmitStep
                sendEnterKeyEvent(enterIc)

                // Step 3: Final fallback via Accessibility (ACTION_IME_ENTER / click visible Send button).
                scheduleSubmitStep(90L) {
                    val finalIc = currentInputConnection
                    if (!isChatOpenForExternalApp || finalIc == null) return@scheduleSubmitStep
                    if (!isCommandLikelyStillUnsent(finalIc, command)) return@scheduleSubmitStep
                    BaranAccessibilityService.instance?.trySubmitVisibleChat()
                }
            }
        }
        return true
    }

    private fun isCommandLikelyStillUnsent(ic: InputConnection, command: String): Boolean {
        if (!isChatOpenForExternalApp) return false
        val before = runCatching { ic.getTextBeforeCursor(command.length + 8, 0)?.toString() }.getOrNull()
        val after = runCatching { ic.getTextAfterCursor(16, 0)?.toString() }.getOrNull()
        // If neither can be queried (null from game wrapper), treat open chat as still needing Enter.
        if (before == null && after == null) return true
        val combined = (before.orEmpty() + after.orEmpty()).trim()
        return combined.isNotEmpty()
    }

    private fun sendEnterKeyEvent(ic: InputConnection) {
        val now = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        runCatching {
            ic.sendKeyEvent(
                KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags)
            )
            ic.sendKeyEvent(
                KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags)
            )
        }
    }

    private fun scheduleSubmitStep(delayMs: Long, action: () -> Unit) {
        val runnable = object : Runnable {
            override fun run() {
                pendingSubmitRunnables.remove(this)
                action()
            }
        }
        pendingSubmitRunnables.add(runnable)
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingSubmits() {
        pendingSubmitRunnables.forEach { mainHandler.removeCallbacks(it) }
        pendingSubmitRunnables.clear()
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelPendingSubmits()
        if (instance === this) {
            instance = null
        }
        isChatOpenForExternalApp = false
        engine?.setCustomKeyboardConnected(false)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    companion object {
        @Volatile
        var instance: BaranInputMethodService? = null
            private set

        fun isChatInputCurrentlyOpen(): Boolean {
            return instance?.isChatOpenForExternalApp == true && instance?.currentInputConnection != null
        }
    }
}
