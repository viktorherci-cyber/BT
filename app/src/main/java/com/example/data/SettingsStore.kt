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

        val p1Size = PanelSize.entries.firstOrNull {
            it.name == prefs.getString(KEY_P1_SIZE, PanelSize.MEDIUM.name)
        } ?: PanelSize.MEDIUM

        val p2Size = PanelSize.entries.firstOrNull {
            it.name == prefs.getString(KEY_P2_SIZE, PanelSize.MEDIUM.name)
        } ?: PanelSize.MEDIUM

        val p1Raw = NormalizedRect(
            left = prefs.getFloat(KEY_P1_X, BaranSettings.DEFAULT_PANEL_1.x),
            top = prefs.getFloat(KEY_P1_Y, BaranSettings.DEFAULT_PANEL_1.y),
            width = prefs.getFloat(KEY_P1_W, BaranSettings.DEFAULT_PANEL_1.width),
            height = prefs.getFloat(KEY_P1_H, BaranSettings.DEFAULT_PANEL_1.height)
        )
        val p1Safe = DetectionZoneGeometry.clampOutsideZone(p1Raw, zone).rect

        val p2Raw = NormalizedRect(
            left = prefs.getFloat(KEY_P2_X, BaranSettings.DEFAULT_PANEL_2.x),
            top = prefs.getFloat(KEY_P2_Y, BaranSettings.DEFAULT_PANEL_2.y),
            width = prefs.getFloat(KEY_P2_W, BaranSettings.DEFAULT_PANEL_2.width),
            height = prefs.getFloat(KEY_P2_H, BaranSettings.DEFAULT_PANEL_2.height)
        )
        val p2Safe = DetectionZoneGeometry.clampOutsideZone(p2Raw, zone).rect

        val presets = loadPresets()
        val selectedPresetId = prefs.getString(KEY_SELECTED_PRESET_ID, presets.first().id)
            ?.takeIf { id -> presets.any { it.id == id } }
            ?: presets.first().id

        return BaranSettings(
            replyTemplate = prefs.getString(KEY_REPLY_TEMPLATE, BaranSettings.DEFAULT_REPLY_TEMPLATE)
                ?: BaranSettings.DEFAULT_REPLY_TEMPLATE,
            replyPresets = presets,
            selectedPresetId = selectedPresetId,
            soundEnabled = prefs.getBoolean(KEY_SOUND, true),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION, true),
            autoSendWhenChatActive = prefs.getBoolean(KEY_AUTO_SEND, true),
            reliableChatDetection = prefs.getBoolean(KEY_RELIABLE_CHAT, true),
            duplicateWindowSec = prefs.getInt(KEY_DUP_WINDOW, 90).coerceIn(10, 600),
            scanAllApps = prefs.getBoolean(KEY_SCAN_ALL_APPS, true),
            scanFullScreen = prefs.getBoolean(KEY_SCAN_FULL_SCREEN, false),
            targetPackageFilter = prefs.getString(KEY_PACKAGES, BaranSettings.DEFAULT_TARGET_PACKAGES)
                ?: BaranSettings.DEFAULT_TARGET_PACKAGES,
            showZoneOverlay = prefs.getBoolean(KEY_SHOW_ZONE, false),
            detectionZone = zone,
            panel1Placement = PanelPlacement(
                x = p1Safe.left,
                y = p1Safe.top,
                width = p1Safe.width,
                height = p1Safe.height,
                collapsed = prefs.getBoolean(KEY_P1_COLLAPSED, false),
                size = p1Size
            ),
            panel2Placement = PanelPlacement(
                x = p2Safe.left,
                y = p2Safe.top,
                width = p2Safe.width,
                height = p2Safe.height,
                collapsed = prefs.getBoolean(KEY_P2_COLLAPSED, false),
                size = p2Size
            )
        )
    }

    fun save(settings: BaranSettings) {
        prefs.edit()
            .putString(KEY_REPLY_TEMPLATE, settings.replyTemplate)
            .putString(KEY_PRESETS_JSON, serializePresets(settings.replyPresets))
            .putString(KEY_SELECTED_PRESET_ID, settings.selectedPresetId)
            .putBoolean(KEY_SOUND, settings.soundEnabled)
            .putBoolean(KEY_VIBRATION, settings.vibrationEnabled)
            .putBoolean(KEY_AUTO_SEND, settings.autoSendWhenChatActive)
            .putBoolean(KEY_RELIABLE_CHAT, settings.reliableChatDetection)
            .putInt(KEY_DUP_WINDOW, settings.duplicateWindowSec)
            .putBoolean(KEY_SCAN_ALL_APPS, settings.scanAllApps)
            .putBoolean(KEY_SCAN_FULL_SCREEN, settings.scanFullScreen)
            .putString(KEY_PACKAGES, settings.targetPackageFilter)
            .putBoolean(KEY_SHOW_ZONE, settings.showZoneOverlay)
            .putFloat(KEY_ZONE_LEFT, settings.detectionZone.left)
            .putFloat(KEY_ZONE_TOP, settings.detectionZone.top)
            .putFloat(KEY_ZONE_WIDTH, settings.detectionZone.width)
            .putFloat(KEY_ZONE_HEIGHT, settings.detectionZone.height)
            .putFloat(KEY_P1_X, settings.panel1Placement.x)
            .putFloat(KEY_P1_Y, settings.panel1Placement.y)
            .putFloat(KEY_P1_W, settings.panel1Placement.width)
            .putFloat(KEY_P1_H, settings.panel1Placement.height)
            .putBoolean(KEY_P1_COLLAPSED, settings.panel1Placement.collapsed)
            .putString(KEY_P1_SIZE, settings.panel1Placement.size.name)
            .putFloat(KEY_P2_X, settings.panel2Placement.x)
            .putFloat(KEY_P2_Y, settings.panel2Placement.y)
            .putFloat(KEY_P2_W, settings.panel2Placement.width)
            .putFloat(KEY_P2_H, settings.panel2Placement.height)
            .putBoolean(KEY_P2_COLLAPSED, settings.panel2Placement.collapsed)
            .putString(KEY_P2_SIZE, settings.panel2Placement.size.name)
            .apply()
    }

    private fun loadPresets(): List<ReplyPreset> {
        val raw = prefs.getString(KEY_PRESETS_JSON, null) ?: return BaranSettings.DEFAULT_REPLY_PRESETS
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<ReplyPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title").trim()
                val text = obj.optString("text").trim()
                val id = obj.optString("id").trim()
                if (id.isNotEmpty() && title.isNotEmpty() && text.isNotEmpty()) {
                    result += ReplyPreset(
                        id = id,
                        title = title,
                        text = text,
                        enterSpec = obj.optBoolean("enterSpec", true)
                    )
                }
            }
            result.ifEmpty { BaranSettings.DEFAULT_REPLY_PRESETS }
        }.getOrDefault(BaranSettings.DEFAULT_REPLY_PRESETS)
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

    companion object {
        private const val PREFS_NAME = "baran_tools_prefs"
        private const val KEY_REPLY_TEMPLATE = "reply_template"
        private const val KEY_PRESETS_JSON = "reply_presets_json"
        private const val KEY_SELECTED_PRESET_ID = "selected_preset_id"
        private const val KEY_SOUND = "sound_enabled"
        private const val KEY_VIBRATION = "vibration_enabled"
        private const val KEY_AUTO_SEND = "auto_send"
        private const val KEY_RELIABLE_CHAT = "reliable_chat"
        private const val KEY_DUP_WINDOW = "dup_window_sec"
        private const val KEY_SCAN_ALL_APPS = "scan_all_apps"
        private const val KEY_SCAN_FULL_SCREEN = "scan_full_screen"
        private const val KEY_PACKAGES = "target_packages"
        private const val KEY_SHOW_ZONE = "show_zone_overlay"
        private const val KEY_ZONE_LEFT = "zone_left"
        private const val KEY_ZONE_TOP = "zone_top"
        private const val KEY_ZONE_WIDTH = "zone_width"
        private const val KEY_ZONE_HEIGHT = "zone_height"
        private const val KEY_P1_X = "p1_x"
        private const val KEY_P1_Y = "p1_y"
        private const val KEY_P1_W = "p1_w"
        private const val KEY_P1_H = "p1_h"
        private const val KEY_P1_COLLAPSED = "p1_collapsed"
        private const val KEY_P1_SIZE = "p1_size"
        private const val KEY_P2_X = "p2_x"
        private const val KEY_P2_Y = "p2_y"
        private const val KEY_P2_W = "p2_w"
        private const val KEY_P2_H = "p2_h"
        private const val KEY_P2_COLLAPSED = "p2_collapsed"
        private const val KEY_P2_SIZE = "p2_size"
    }
}
