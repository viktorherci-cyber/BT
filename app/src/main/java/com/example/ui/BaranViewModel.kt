package com.example.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BaranApplication
import com.example.data.BaranSessionEngine
import com.example.data.BaranSettings
import com.example.data.NormalizedRect
import com.example.data.PanelPlacement
import com.example.data.ReportHistoryEntity
import com.example.data.SessionUiState
import com.example.service.BaranAccessibilityService
import com.example.service.BaranInputMethodService
import com.example.service.BaranOverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatus(
    val canDrawOverlays: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val notificationsGranted: Boolean = true,
    val customKeyboardEnabled: Boolean = false,
    val customKeyboardSelected: Boolean = false
)

class BaranViewModel(application: Application) : AndroidViewModel(application) {

    private val baranApp = application as BaranApplication
    private val engine: BaranSessionEngine = baranApp.sessionEngine

    val sessionState: StateFlow<SessionUiState> = engine.state

    val history: StateFlow<List<ReportHistoryEntity>> = baranApp.database
        .reportHistoryDao()
        .observeHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        runCatching { refreshPermissions() }
    }

    fun refreshPermissions() {
        val status = runCatching { readPermissions() }.getOrDefault(PermissionStatus())
        _permissions.value = status
        engine.setAccessibilityConnected(
            BaranAccessibilityService.instance != null || status.accessibilityEnabled
        )
        engine.setCustomKeyboardConnected(
            BaranInputMethodService.instance != null || status.customKeyboardSelected
        )
    }

    private fun readPermissions(): PermissionStatus {
        val ctx = getApplication<Application>()
        val overlay = runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                ContextCompat.checkSelfPermission(
                    ctx,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(true)
        } else true
        val access = runCatching { isAccessibilityServiceEnabled() }.getOrDefault(false)
        val imeStatus = runCatching { readCustomKeyboardStatus() }.getOrDefault(false to false)
        return PermissionStatus(
            canDrawOverlays = overlay,
            accessibilityEnabled = access,
            notificationsGranted = notif,
            customKeyboardEnabled = imeStatus.first,
            customKeyboardSelected = imeStatus.second
        )
    }

    private fun readCustomKeyboardStatus(): Pair<Boolean, Boolean> {
        val ctx = getApplication<Application>()
        val serviceName = BaranInputMethodService::class.java.name
        val targetId = ComponentName(ctx, BaranInputMethodService::class.java).flattenToShortString()
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

        val enabled = runCatching {
            imm?.enabledInputMethodList.orEmpty().any { info ->
                info.component.className == serviceName && info.packageName == ctx.packageName ||
                    info.id.equals(targetId, ignoreCase = true) ||
                    info.id.contains(serviceName, ignoreCase = true)
            }
        }.getOrDefault(false) || BaranInputMethodService.instance != null

        val defaultIme = runCatching {
            Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            ).orEmpty()
        }.getOrDefault("")

        val selected = defaultIme.equals(targetId, ignoreCase = true) ||
            defaultIme.contains(serviceName, ignoreCase = true) ||
            BaranInputMethodService.instance != null
        return enabled to selected
    }

    fun openKeyboardSettings() {
        val ctx = getApplication<Application>()
        runCatching {
            val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }.onFailure {
            showMessage("Не удалось открыть настройки клавиатуры")
        }
    }

    fun showKeyboardPicker() {
        val ctx = getApplication<Application>()
        runCatching {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }.onFailure {
            showMessage("Не удалось открыть выбор клавиатуры")
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (BaranAccessibilityService.instance != null) return true
        val ctx = getApplication<Application>()
        val expectedComponent = ComponentName(ctx, BaranAccessibilityService::class.java)
        val enabledByManager = runCatching {
            val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .orEmpty()
                .any { info ->
                    val si = info.resolveInfo?.serviceInfo
                    si != null && si.packageName == expectedComponent.packageName &&
                        si.name == expectedComponent.className
                }
        }.getOrDefault(false)
        if (enabledByManager) return true

        val expected = expectedComponent.flattenToString()
        val enabled = runCatching {
            Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull() ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.equals(expected, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    fun openOverlayPermissionSettings() {
        val ctx = getApplication<Application>()
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }.onFailure {
            showMessage("Не удалось открыть настройки наложения окон")
        }
    }

    fun openAccessibilitySettings() {
        val ctx = getApplication<Application>()
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }.onFailure {
            showMessage("Не удалось открыть специальные возможности")
        }
    }

    fun toggleOverlayService() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (sessionState.value.overlayServiceRunning) {
            BaranOverlayService.stop(ctx)
            showMessage("Плавающие панели остановлены")
        } else {
            if (!Settings.canDrawOverlays(ctx)) {
                showMessage("Сначала разрешите показ поверх других окон")
                openOverlayPermissionSettings()
                return
            }
            BaranOverlayService.start(ctx)
            showMessage("Плавающие панели запущены")
        }
    }

    fun openOnScreenZoneSelector() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (!Settings.canDrawOverlays(ctx)) {
            showMessage("Сначала разрешите показ поверх других окон")
            openOverlayPermissionSettings()
            return
        }
        BaranOverlayService.openZoneSelector(ctx)
        showMessage("Откройте нужное приложение и выделите зону на экране")
    }

    fun testReportLine(rawLine: String) {
        val outcome = engine.ingestRawLine(rawLine, sourceLabel = "Тест-режим")
        when {
            outcome.isDuplicate -> showMessage("Дубликат заблокирован: ${outcome.report?.nick}[${outcome.report?.playerId}]")
            outcome.report != null -> showMessage("Распознан: ${outcome.report.nick} • ID ${outcome.report.playerId}")
            else -> showMessage(outcome.errorReason ?: "Строка не распознана")
        }
    }

    fun loadBatchSampleReports() {
        engine.ingestRawLine("Viktor_Baran[38]: помогите, меня убивают", "Тест-очередь")
        engine.ingestRawLine("Alex_Miller[125]: застрял в текстурах", "Тест-очередь")
        engine.ingestRawLine("Player_Test[7]: здравствуйте, нужна помощь", "Тест-очередь")
        showMessage("В очередь добавлены 3 репорта (ID: 38, 125, 7)")
    }

    fun acceptReport(queueId: String? = null, presetId: String? = null) {
        engine.acceptReport(queueId, presetId)
    }

    fun selectReplyPreset(presetId: String) {
        engine.selectReplyPreset(presetId)
    }

    fun addReplyPreset(title: String, text: String, enterSpec: Boolean) {
        val created = engine.addReplyPreset(title, text, enterSpec)
        if (created != null) {
            val specLabel = if (enterSpec) "со входом в спек" else "без спека"
            showMessage("Ответ добавлен: «${created.title}» ($specLabel)")
        } else {
            showMessage("Заполните название и текст ответа")
        }
    }

    fun toggleReplyPresetSpec(presetId: String, enterSpec: Boolean) {
        engine.updateReplyPresetSpec(presetId, enterSpec)
    }

    fun deleteReplyPreset(presetId: String) {
        engine.deleteReplyPreset(presetId)
    }

    fun skipReport(queueId: String? = null) {
        engine.skipReport(queueId)
    }

    fun completeActiveReport(queueId: String? = null) {
        engine.completeActiveReport(queueId)
    }

    fun confirmAnsSent() {
        engine.confirmAnsSent()
    }

    fun simulateChatOpen() {
        engine.onChatInputOpened(sessionState.value.settings.reliableChatDetection)
    }

    fun simulateChatClose() {
        engine.onChatInputClosed()
    }

    fun prepareAndConfirmSp() {
        engine.prepareAndConfirmSp()
    }

    fun triggerSlap() {
        val cmd = engine.triggerSlap()
        if (cmd != null) showMessage("Сформирована команда: $cmd")
    }

    fun triggerSpawn() {
        val cmd = engine.triggerSpawn()
        if (cmd != null) showMessage("Сформирована команда: $cmd")
    }

    fun copyCommand(cmd: String) {
        baranApp.copyToClipboard(cmd)
        showMessage("Скопировано: $cmd")
    }

    fun updateDetectionZone(zone: NormalizedRect) = engine.updateDetectionZone(zone)
    fun updatePanel1Placement(placement: PanelPlacement) = engine.updatePanel1Placement(placement)
    fun updatePanel2Placement(placement: PanelPlacement) = engine.updatePanel2Placement(placement)
    fun togglePanel1Collapsed() = engine.togglePanel1Collapsed()
    fun cyclePanel1Size() = engine.cyclePanel1Size()
    fun dismissOverlapWarning() = engine.dismissOverlapWarning()
    fun resetLayout() {
        engine.resetLayout()
        showMessage("Расположение панелей и зоны сброшено")
    }

    fun updateSettings(transform: (BaranSettings) -> BaranSettings) {
        engine.updateSettings(transform)
    }

    fun clearQueue() {
        engine.clearQueue()
        showMessage("Очередь очищена")
    }

    fun clearLog() {
        engine.clearLog()
    }

    fun clearHistory() {
        viewModelScope.launch {
            baranApp.database.reportHistoryDao().clearAll()
            showMessage("История очищена")
        }
    }

    fun showMessage(text: String) {
        _toastMessage.value = text
    }

    fun clearMessage() {
        _toastMessage.value = null
    }
}
