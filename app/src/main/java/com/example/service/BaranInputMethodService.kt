package com.example.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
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
        if (isChatOpenForExternalApp) {
            isChatOpenForExternalApp = false
            engine?.onChatInputClosed()
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        if (isChatOpenForExternalApp) {
            isChatOpenForExternalApp = false
            engine?.onChatInputClosed()
        }
    }

    /**
     * Inserts a command directly into the currently open chat field and submits it
     * via IME Send action or Enter key — NEVER uses the clipboard.
     */
    fun insertAndSubmit(command: String, pressEnter: Boolean = true): Boolean {
        val ic = currentInputConnection ?: return false
        val pkg = currentInputEditorInfo?.packageName?.lowercase()
        if (pkg == packageName.lowercase()) return false

        return runCatching {
            ic.beginBatchEdit()
            // Ensure no leftover selected text corrupts the command
            ic.commitText(command, 1)
            ic.endBatchEdit()

            if (pressEnter) {
                val actionId = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
                val handledByAction = when (actionId) {
                    EditorInfo.IME_ACTION_SEND,
                    EditorInfo.IME_ACTION_DONE,
                    EditorInfo.IME_ACTION_GO,
                    EditorInfo.IME_ACTION_SEARCH -> ic.performEditorAction(actionId)
                    else -> ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
                }
                if (!handledByAction) {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
            }
            true
        }.getOrDefault(false)
    }

    override fun onDestroy() {
        super.onDestroy()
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
