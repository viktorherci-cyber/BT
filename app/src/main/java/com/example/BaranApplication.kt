package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.example.data.BaranDatabase
import com.example.data.BaranSessionEngine
import com.example.data.ReportHistoryEntity
import com.example.data.SettingsStore
import com.example.data.SoundCue
import com.example.service.AlertNotifier
import com.example.service.BaranAccessibilityService
import com.example.service.SoundFxManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BaranApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: BaranDatabase
        private set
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
        database = BaranDatabase.getInstance(this)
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
                    playSound = settings.soundEnabled,
                    vibrate = settings.vibrationEnabled
                )
            },
            onSettingsPersist = { settings ->
                settingsStore.save(settings)
            },
            onCommandReadyForGame = { command, tryInject ->
                if (tryInject) {
                    val insertedByIme = com.example.service.BaranInputMethodService.instance
                        ?.insertAndSubmit(command, pressEnter = true) == true
                    if (!insertedByIme) {
                        BaranAccessibilityService.instance?.tryInjectCommand(command)
                    }
                }
            },
            onSoundCue = { cue, settings ->
                if (settings.soundEnabled) {
                    when (cue) {
                        SoundCue.NEW_REPORT -> soundFx.playNewReport()
                        SoundCue.ACCEPT -> soundFx.playAccept()
                        SoundCue.SKIP -> soundFx.playSkip()
                        SoundCue.COMMAND -> soundFx.playCommand()
                        SoundCue.SUCCESS -> soundFx.playSuccess()
                        SoundCue.ERROR -> soundFx.playError()
                    }
                }
            }
        )
    }

    fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Baran Tools Command", text))
    }
}
