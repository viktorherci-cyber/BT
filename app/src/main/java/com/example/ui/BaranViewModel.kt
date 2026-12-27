package com.example.ui

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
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
import com.example.data.ReportHistoryEntity
import com.example.data.SessionUiState
import com.example.service.BaranAccessibilityService
import com.example.service.BaranInputMethodService
import com.example.service.BaranOverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    val history: StateFlow<List<ReportHistoryEntity>> = flow {
        val dao = withContext(Dispatchers.IO) { baranApp.database.reportHistoryDao() }
        emitAll(dao.observeHistory())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _permissions = MutableStateFlow(PermissionStatus())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var refreshJob: Job? = null

    fun refreshPermissions() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                runCatching { readPermissions() }.getOrDefault(PermissionStatus())
            }
            _permissions.value = status
            engine.setAccessibilityConnected(
                BaranAccessibilityService.instance != null || status.accessibilityEnabled
            )
            engine.setCustomKeyboardConnected(
                BaranInputMethodService.instance != null || status.customKeyboardSelected
            )
        }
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
                (info.component.className == serviceName && info.packageName == ctx.packageName) ||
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
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    fun openOverlayPermissionSettings() {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { showMessage("Не удалось открыть настройки наложения окон") }
    }

    fun openAccessibilitySettings() {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { showMessage("Не удалось открыть специальные возможности") }
    }

    fun openKeyboardSettings() {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { showMessage("Не удалось открыть настройки клавиатуры") }
    }

    fun showKeyboardPicker() {
        val ctx = getApplication<Application>()
        runCatching {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }.onFailure { showMessage("Не удалось открыть выбор клавиатуры") }
    }

    fun toggleOverlayService() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (sessionState.value.overlayServiceRunning) {
            BaranOverlayService.stop(ctx)
            showMessage("Панели остановлены")
        } else {
            if (!runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)) {
                showMessage("Сначала разрешите показ поверх окон")
                openOverlayPermissionSettings()
                return
            }
            BaranOverlayService.start(ctx)
            showMessage("Панели запущены")
        }
    }

    fun openOnScreenZoneSelector() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (!runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)) {
            showMessage("Сначала разрешите показ поверх окон")
            openOverlayPermissionSettings()
            return
        }
        BaranOverlayService.openZoneSelector(ctx)
        showMessage("Выделите зону чата прямо поверх игры")
    }

    fun openMyIdZoneSelector() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (!runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)) {
            showMessage("Сначала разрешите показ поверх окон")
            openOverlayPermissionSettings()
            return
        }
        BaranOverlayService.openMyIdZoneSelector(ctx)
        showMessage("Выделите маленькую зону, где написан ваш ID")
    }

    fun openAutoClickSetup() {
        val ctx = getApplication<Application>()
        refreshPermissions()
        if (!runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)) {
            showMessage("Сначала разрешите показ поверх окон")
            openOverlayPermissionSettings()
            return
        }
        BaranOverlayService.openAutoClickSetup(ctx)
        showMessage("Передвиньте точки: 1 — ЧАТ, 2 — ПОЛЕ")
    }

    fun testReportLine(rawLine: String) {
        val outcome = engine.ingestRawLine(rawLine, sourceLabel = "проверка")
        when {
            outcome.isDuplicate -> showMessage("Дубликат заблокирован")
            outcome.isFilteredOut -> showMessage("Отсеяно: ${outcome.errorReason ?: "не репорт"}")
            outcome.report != null -> showMessage("Пойман репорт: ${outcome.report.nick}[${outcome.report.playerId}]")
            else -> showMessage(outcome.errorReason ?: "Строка не распознана")
        }
    }

    fun followReport(queueId: String? = null) = engine.followReport(queueId)
    fun enterSpecForReport(queueId: String? = null) = engine.enterSpecForReport(queueId)
    fun sendCustomReply(presetId: String, queueId: String? = null) {
        engine.sendCustomReply(presetId, queueId)
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для отправки ответа")
    }
    fun skipReport(queueId: String? = null) = engine.skipReport(queueId)
    fun completeActiveReport(queueId: String? = null) = engine.completeActiveReport(queueId)

    fun toggleMePanel() = engine.toggleMePanelVisible()
    fun toggleAdminPanel() = engine.toggleAdminPanelVisible()
    fun setMyPlayerId(id: String) = engine.setMyPlayerId(id)

    fun triggerSlap() {
        val cmd = engine.triggerSlap() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerSpawn() {
        val cmd = engine.triggerSpawn() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerActivePunishments() {
        val cmd = engine.triggerActivePunishments() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerGotoTarget() {
        val cmds = engine.triggerGotoTarget() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для ${cmds.first()}")
    }

    fun triggerUnjail() {
        val cmd = engine.triggerUnjail() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerUnmute() {
        val cmd = engine.triggerUnmute() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerSpoff() {
        val cmd = engine.triggerSpoff() ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun triggerPunishment(template: com.example.data.PunishmentTemplate) {
        val cmd = engine.triggerPunishment(template) ?: return
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $cmd")
    }

    fun sendQuickCommand(
        command: String,
        type: com.example.data.CommandType,
        playerId: Int? = null,
        openSpecPlayerId: Int? = null
    ) {
        engine.sendQuickCommand(command, type, playerId, openSpecPlayerId)
        if (!sessionState.value.chatInputActive) showMessage("Открой чат для $command")
    }

    fun addReplyPreset(title: String, text: String, enterSpec: Boolean) {
        val created = engine.addReplyPreset(title, text, enterSpec)
        if (created != null) {
            showMessage("Ответ добавлен: «${created.title}»")
        } else {
            showMessage("Заполните название и текст ответа")
        }
    }

    fun selectReplyPreset(presetId: String) = engine.selectReplyPreset(presetId)
    fun toggleReplyPresetSpec(presetId: String, enterSpec: Boolean) = engine.updateReplyPresetSpec(presetId, enterSpec)
    fun deleteReplyPreset(presetId: String) = engine.deleteReplyPreset(presetId)

    fun addPunishmentTemplate(type: com.example.data.PunishmentType, durationText: String, reason: String) {
        val created = engine.addPunishmentTemplate(type, durationText, reason)
        if (created != null) {
            showMessage("Шаблон добавлен: ${type.label} (${created.displayLabel()})")
        } else {
            showMessage(if (type.requiresDuration) "Укажите срок и причину" else "Укажите причину")
        }
    }

    fun deletePunishmentTemplate(id: String) = engine.deletePunishmentTemplate(id)

    fun resetLayout() {
        engine.resetLayout()
        showMessage("Расположение сброшено")
    }

    fun updateSettings(transform: (BaranSettings) -> BaranSettings) {
        engine.updateSettings(transform)
    }

    fun clearQueue() {
        engine.clearQueue()
        showMessage("Очередь очищена")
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
