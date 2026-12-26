package com.example.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): BaranSettings {
        val zone = NormalizedRect(
            left = prefs.getFloat(KEY_ZONE_LEFT, BaranSettings.DEFAULT_DETECTION_ZONE.left),
            top = prefs.getFloat(KEY_ZONE_TOP, BaranSettings.DEFAULT_DETECTION_ZONE.top),
            width = prefs.getFloat(KEY_ZONE_WIDTH, BaranSettings.DEFAULT_DETECTION_ZONE.width),
            height = prefs.getFloat(KEY_ZONE_HEIGHT, BaranSettings.DEFAULT_DETECTION_ZONE.height)
        ).clamped()

        val myIdZone = NormalizedRect(
            left = prefs.getFloat(KEY_MY_ID_ZONE_LEFT, BaranSettings.DEFAULT_MY_ID_ZONE.left),
            top = prefs.getFloat(KEY_MY_ID_ZONE_TOP, BaranSettings.DEFAULT_MY_ID_ZONE.top),
            width = prefs.getFloat(KEY_MY_ID_ZONE_WIDTH, BaranSettings.DEFAULT_MY_ID_ZONE.width),
            height = prefs.getFloat(KEY_MY_ID_ZONE_HEIGHT, BaranSettings.DEFAULT_MY_ID_ZONE.height)
        ).clampedSmall()

        val presets = loadPresets()
        val selectedPresetId = prefs.getString(KEY_SELECTED_PRESET_ID, null)
            ?.takeIf { id -> presets.any { it.id == id } }
            ?: presets.firstOrNull()?.id

        val autoChatPt = NormalizedPoint(
            x = prefs.getFloat(KEY_AC_CHAT_X, BaranSettings.DEFAULT_AUTOCLICK_CHAT_POINT.x),
            y = prefs.getFloat(KEY_AC_CHAT_Y, BaranSettings.DEFAULT_AUTOCLICK_CHAT_POINT.y)
        ).clamped()
        val autoInputPt = NormalizedPoint(
            x = prefs.getFloat(KEY_AC_INPUT_X, BaranSettings.DEFAULT_AUTOCLICK_INPUT_POINT.x),
            y = prefs.getFloat(KEY_AC_INPUT_Y, BaranSettings.DEFAULT_AUTOCLICK_INPUT_POINT.y)
        ).clamped()

        return BaranSettings(
            replyTemplate = presets.firstOrNull { it.id == selectedPresetId }?.text.orEmpty(),
            replyPresets = presets,
            selectedPresetId = selectedPresetId,
            punishmentTemplates = loadPunishments(),
            myPlayerId = prefs.getString(KEY_MY_PLAYER_ID, "").orEmpty(),
            soundEnabled = false,
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION, true),
            autoSendWhenChatActive = prefs.getBoolean(KEY_AUTO_SEND, true),
            reliableChatDetection = prefs.getBoolean(KEY_RELIABLE_CHAT, true),
            duplicateWindowSec = prefs.getInt(KEY_DUP_WINDOW, 90).coerceIn(10, 600),
            scanAllApps = prefs.getBoolean(KEY_SCAN_ALL_APPS, true),
            scanFullScreen = prefs.getBoolean(KEY_SCAN_FULL_SCREEN, false),
            targetPackageFilter = prefs.getString(KEY_PACKAGES, BaranSettings.DEFAULT_TARGET_PACKAGES)
                ?: BaranSettings.DEFAULT_TARGET_PACKAGES,
            showZoneOverlay = prefs.getBoolean(KEY_SHOW_ZONE, false),
            autoClickEnabled = prefs.getBoolean(KEY_AC_ENABLED, false),
            autoClickChatPoint = autoChatPt,
            autoClickInputPoint = autoInputPt,
            autoClickDelayMs = prefs.getInt(KEY_AC_DELAY_MS, BaranSettings.DEFAULT_AUTOCLICK_DELAY_MS).coerceIn(40, 400),
            mePanelVisible = prefs.getBoolean(KEY_ME_VISIBLE, false),
            adminPanelVisible = prefs.getBoolean(KEY_ADMIN_VISIBLE, false),
            myIdZone = myIdZone,
            myIdZoneConfigured = prefs.getBoolean(KEY_MY_ID_ZONE_CONFIGURED, false),
            detectionZone = zone,
            panel1Placement = loadPanel("p1", BaranSettings.DEFAULT_PANEL_1),
            panel2Placement = loadPanel("p2", BaranSettings.DEFAULT_PANEL_2),
            mePanelPlacement = loadPanel("me", BaranSettings.DEFAULT_ME_PANEL),
            adminPanelPlacement = loadPanel("adm", BaranSettings.DEFAULT_ADMIN_PANEL)
        )
    }

    fun save(settings: BaranSettings) {
        val editor = prefs.edit()
            .putBoolean(KEY_PRESETS_V2_CLEAN, true)
            .putString(KEY_REPLY_TEMPLATE, settings.replyTemplate)
            .putString(KEY_PRESETS_JSON, serializePresets(settings.replyPresets))
            .putString(KEY_SELECTED_PRESET_ID, settings.selectedPresetId)
            .putString(KEY_PUNISHMENTS_JSON, serializePunishments(settings.punishmentTemplates))
            .putString(KEY_MY_PLAYER_ID, settings.myPlayerId)
            .putBoolean(KEY_SOUND, false)
            .putBoolean(KEY_VIBRATION, settings.vibrationEnabled)
            .putBoolean(KEY_AUTO_SEND, settings.autoSendWhenChatActive)
            .putBoolean(KEY_RELIABLE_CHAT, settings.reliableChatDetection)
            .putInt(KEY_DUP_WINDOW, settings.duplicateWindowSec)
            .putBoolean(KEY_SCAN_ALL_APPS, settings.scanAllApps)
            .putBoolean(KEY_SCAN_FULL_SCREEN, settings.scanFullScreen)
            .putString(KEY_PACKAGES, settings.targetPackageFilter)
            .putBoolean(KEY_SHOW_ZONE, settings.showZoneOverlay)
            .putBoolean(KEY_AC_ENABLED, settings.autoClickEnabled)
            .putFloat(KEY_AC_CHAT_X, settings.autoClickChatPoint.x)
            .putFloat(KEY_AC_CHAT_Y, settings.autoClickChatPoint.y)
            .putFloat(KEY_AC_INPUT_X, settings.autoClickInputPoint.x)
            .putFloat(KEY_AC_INPUT_Y, settings.autoClickInputPoint.y)
            .putInt(KEY_AC_DELAY_MS, settings.autoClickDelayMs)
            .putBoolean(KEY_ME_VISIBLE, settings.mePanelVisible)
            .putBoolean(KEY_ADMIN_VISIBLE, settings.adminPanelVisible)
            .putBoolean(KEY_MY_ID_ZONE_CONFIGURED, settings.myIdZoneConfigured)
            .putFloat(KEY_MY_ID_ZONE_LEFT, settings.myIdZone.left)
            .putFloat(KEY_MY_ID_ZONE_TOP, settings.myIdZone.top)
            .putFloat(KEY_MY_ID_ZONE_WIDTH, settings.myIdZone.width)
            .putFloat(KEY_MY_ID_ZONE_HEIGHT, settings.myIdZone.height)
            .putFloat(KEY_ZONE_LEFT, settings.detectionZone.left)
            .putFloat(KEY_ZONE_TOP, settings.detectionZone.top)
            .putFloat(KEY_ZONE_WIDTH, settings.detectionZone.width)
            .putFloat(KEY_ZONE_HEIGHT, settings.detectionZone.height)

        savePanel(editor, "p1", settings.panel1Placement)
        savePanel(editor, "p2", settings.panel2Placement)
        savePanel(editor, "me", settings.mePanelPlacement)
        savePanel(editor, "adm", settings.adminPanelPlacement)
        editor.apply()
    }

    private fun loadPanel(prefix: String, default: PanelPlacement): PanelPlacement {
        val size = PanelSize.entries.firstOrNull {
            it.name == prefs.getString("${prefix}_size", default.size.name)
        } ?: default.size
        return PanelPlacement(
            x = prefs.getFloat("${prefix}_x", default.x),
            y = prefs.getFloat("${prefix}_y", default.y),
            width = prefs.getFloat("${prefix}_w", default.width),
            height = prefs.getFloat("${prefix}_h", default.height),
            collapsed = prefs.getBoolean("${prefix}_collapsed", default.collapsed),
            size = size,
            scale = prefs.getFloat("${prefix}_scale", default.scale).coerceIn(0.75f, 1.65f),
            locked = prefs.getBoolean("${prefix}_locked", default.locked),
            widthDp = prefs.getInt("${prefix}_wdp", default.widthDp),
            heightDp = prefs.getInt("${prefix}_hdp", default.heightDp)
        )
    }

    private fun savePanel(editor: SharedPreferences.Editor, prefix: String, p: PanelPlacement) {
        editor
            .putFloat("${prefix}_x", p.x)
            .putFloat("${prefix}_y", p.y)
            .putFloat("${prefix}_w", p.width)
            .putFloat("${prefix}_h", p.height)
            .putBoolean("${prefix}_collapsed", p.collapsed)
            .putString("${prefix}_size", p.size.name)
            .putFloat("${prefix}_scale", p.scale)
            .putBoolean("${prefix}_locked", p.locked)
            .putInt("${prefix}_wdp", p.widthDp)
            .putInt("${prefix}_hdp", p.heightDp)
    }

    private fun loadPresets(): List<ReplyPreset> {
        val raw = prefs.getString(KEY_PRESETS_JSON, null) ?: return emptyList()
        val migrated = prefs.getBoolean(KEY_PRESETS_V2_CLEAN, false)
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<ReplyPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title").trim()
                val text = obj.optString("text").trim()
                val id = obj.optString("id").trim()
                if (!migrated && id in BaranSettings.LEGACY_DEFAULT_PRESET_IDS) continue
                if (id.isNotEmpty() && title.isNotEmpty() && text.isNotEmpty()) {
                    result += ReplyPreset(
                        id = id,
                        title = title,
                        text = text,
                        enterSpec = obj.optBoolean("enterSpec", true)
                    )
                }
            }
            if (!migrated) {
                prefs.edit()
                    .putBoolean(KEY_PRESETS_V2_CLEAN, true)
                    .putString(KEY_PRESETS_JSON, serializePresets(result))
                    .apply()
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun serializePresets(presets: List<ReplyPreset>): String {
        val arr = JSONArray()
        presets.forEach { preset ->
            arr.put(
                JSONObject().apply {
                    put("id", preset.id)
                    put("title", preset.title)
                    put("text", preset.text)
                    put("enterSpec", preset.enterSpec)
                }
            )
        }
        return arr.toString()
    }

    private fun loadPunishments(): List<PunishmentTemplate> {
        val raw = prefs.getString(KEY_PUNISHMENTS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<PunishmentTemplate>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id").trim()
                val type = PunishmentType.entries.firstOrNull { it.name == obj.optString("type") } ?: continue
                val reason = obj.optString("reason").trim()
                val duration = if (obj.has("duration") && !obj.isNull("duration")) obj.optInt("duration") else null
                if (id.isNotEmpty() && reason.isNotEmpty()) {
                    result += PunishmentTemplate(id = id, type = type, duration = duration, reason = reason)
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun serializePunishments(list: List<PunishmentTemplate>): String {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type.name)
                    if (item.duration != null) put("duration", item.duration) else put("duration", JSONObject.NULL)
                    put("reason", item.reason)
                }
            )
        }
        return arr.toString()
    }

    companion object {
        private const val PREFS_NAME = "baran_tools_prefs"
        private const val KEY_PRESETS_V2_CLEAN = "presets_v2_clean"
        private const val KEY_REPLY_TEMPLATE = "reply_template"
        private const val KEY_PRESETS_JSON = "reply_presets_json"
        private const val KEY_SELECTED_PRESET_ID = "selected_preset_id"
        private const val KEY_PUNISHMENTS_JSON = "punishments_json"
        private const val KEY_MY_PLAYER_ID = "my_player_id"
        private const val KEY_SOUND = "sound_enabled"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_AUTO_SEND = "auto_send"
        private const val KEY_RELIABLE_CHAT = "reliable_chat"
        private const val KEY_DUP_WINDOW = "dup_window_sec"
        private const val KEY_SCAN_ALL_APPS = "scan_all_apps"
        private const val KEY_SCAN_FULL_SCREEN = "scan_full_screen"
        private const val KEY_PACKAGES = "target_packages"
        private const val KEY_SHOW_ZONE = "show_zone_overlay"
        private const val KEY_AC_ENABLED = "autoclick_enabled"
        private const val KEY_AC_CHAT_X = "autoclick_chat_x"
        private const val KEY_AC_CHAT_Y = "autoclick_chat_y"
        private const val KEY_AC_INPUT_X = "autoclick_input_x"
        private const val KEY_AC_INPUT_Y = "autoclick_input_y"
        private const val KEY_AC_DELAY_MS = "autoclick_delay_ms"
        private const val KEY_ME_VISIBLE = "me_panel_visible"
        private const val KEY_ADMIN_VISIBLE = "admin_panel_visible"
        private const val KEY_MY_ID_ZONE_CONFIGURED = "my_id_zone_configured"
        private const val KEY_MY_ID_ZONE_LEFT = "my_id_zone_left"
        private const val KEY_MY_ID_ZONE_TOP = "my_id_zone_top"
        private const val KEY_MY_ID_ZONE_WIDTH = "my_id_zone_width"
        private const val KEY_MY_ID_ZONE_HEIGHT = "my_id_zone_height"
        private const val KEY_ZONE_LEFT = "zone_left"
        private const val KEY_ZONE_TOP = "zone_top"
        private const val KEY_ZONE_WIDTH = "zone_width"
        private const val KEY_ZONE_HEIGHT = "zone_height"
    }
}
