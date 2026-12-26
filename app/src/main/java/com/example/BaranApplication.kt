package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.data.BaranDatabase
import com.example.data.BaranSessionEngine
import com.example.data.ReportHistoryEntity
import com.example.data.SettingsStore
import com.example.service.AlertNotifier
import com.example.service.BaranAccessibilityService
import com.example.service.BaranInputMethodService
import com.example.service.SoundFxManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BaranApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingAutoClickRunnable: Runnable? = null

    val database: BaranDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BaranDatabase.getInstance(this)
    }
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var soundFx: SoundFxManager
        private set
    lateinit var alertNotifier: AlertNotifier
        private set
    lateinit var sessionEngine: BaranSessionEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        soundFx = SoundFxManager()
        alertNotifier = AlertNotifier(this, soundFx)

        val initialSettings = settingsStore.load()
        sessionEngine = BaranSessionEngine(
            initialSettings = initialSettings,
            onHistoryRecord = { item ->
                appScope.launch {
                    database.reportHistoryDao().upsert(
                        ReportHistoryEntity(
                            queueId = item.queueId,
                            nick = item.nick,
                            playerId = item.playerId,
                            text = item.text,
                            status = item.status.name,
                            lastCommand = item.lastCommand,
                            timestampMs = item.timestampMs
                        )
                    )
                }
            },
            onNewReportAlert = { report, settings ->
                alertNotifier.notifyNewReport(
                    report = report,
                    playSound = false,
                    vibrate = settings.vibrationEnabled
                )
            },
            onSettingsPersist = { settings ->
                persistScope.launch {
                    settingsStore.save(settings)
                }
            },
            onCommandReadyForGame = { command, tryInject ->
                if (tryInject) {
                    val insertedByIme = BaranInputMethodService.instance
                        ?.insertAndSubmit(command, pressEnter = true) == true
                    if (!insertedByIme) {
                        BaranAccessibilityService.instance?.tryInjectCommand(command)
                    }
                }
            },
            onRequestAutoClickChat = { delayBeforeStartMs ->
                pendingAutoClickRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    pendingAutoClickRunnable = null
                    val st = sessionEngine.state.value
                    if (!st.settings.autoClickEnabled) return@Runnable
                    if (st.chatInputActive) return@Runnable
                    if (st.commandQueue.isEmpty()) return@Runnable
                    BaranAccessibilityService.instance?.performFastChatOpenSequence(
                        chatPoint = st.settings.autoClickChatPoint,
                        inputPoint = st.settings.autoClickInputPoint,
                        delayBetweenMs = st.settings.autoClickDelayMs.toLong()
                    )
                }
                pendingAutoClickRunnable = runnable
                mainHandler.postDelayed(runnable, delayBeforeStartMs.coerceAtLeast(0L))
            },
            onSoundCue = null
        )
    }

    fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Baran Tools Command", text))
    }
}
