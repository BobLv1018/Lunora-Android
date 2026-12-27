package com.lladlam.melox.ui.settings

import com.lladlam.melox.ui.glass.GlassDial
import com.lladlam.melox.ui.glass.GlassStyle

/** Explicit portable fields only. Never copy stores, scripts, file references, grants or consent flags. */
internal enum class ConfigGroup(val id: String) {
    Preferences("preferences"), Modes("playback"), Quality("quality"), Network("networkQuality")
}

internal enum class ConfigType {
    Flag, Text, Integer, Decimal, Millis;

    // JSON drops the distinction between 1, 1L and 1f. Restore the type the reader actually uses.
    fun read(raw: Any?): Any? = when (this) {
        Flag -> raw as? Boolean
        Text -> (raw as? String)?.takeIf { it.length <= 2048 && it.none(Char::isISOControl) }
        Integer -> (raw as? Int)?.takeIf { it in -200_000..200_000 }
        Decimal -> (raw as? Number)?.toFloat()?.takeIf { it.isFinite() && it in -10_000f..10_000f }
        Millis -> when (raw) {
            is Long -> raw
            is Int -> raw.toLong()
            else -> null
        }?.takeIf { it in 0L..180_000L }
    }
}

internal object PortableSettings {
    private val shelfKey = Regex("(shelves|home_order)_v1_[a-zA-Z0-9_-]{1,72}")
    private val bandKey = Regex("equalizer_custom_band_[0-9]{1,2}")

    private fun MutableMap<String, ConfigType>.fields(kind: ConfigType, names: String) {
        for (key in names.trim().split(Regex("\\s+"))) check(put(key, kind) == null)
    }

    private val preferences = buildMap {
        fields(ConfigType.Flag, """
            appearance_spin autosync_word_lyrics_enabled bilibili_lyric_audio_alignment
            bottom_bar_lock_dark_in_dark_mode content_high_quality_playlist content_playlist_play_count
            dock_show_more download_lyrics downloads_auto_cache equalizer_enabled
            experimental_lyric_strong_binding feature_cloud_music feature_downloads feature_history
            feature_podcasts floating_lyrics_high_contrast general_artwork_swipe_tracks
            general_artwork_tap_lyrics general_clipboard_links general_disable_auto_tabbar_shrink
            general_haptic_feedback general_remember_tab general_split_screen home_new_songs home_playlists
            home_quick_actions hyperos_super_island_enabled immersive_playback
            library_playlist_search_hidden library_remember_page lyrics_advance_word_by_word
            festival_greetings lyrics_auto_follow lyrics_auto_select lyrics_cascade_bounce_enabled lyrics_estimate_sides
            lyrics_glow_enabled lyrics_glow_long_tones_only lyrics_interlude_countdown
            lyrics_long_press_share lyrics_non_current_blur lyrics_notification_artwork
            lyrics_notification_background_only lyrics_notification_dismiss_paused
            lyrics_notification_next_line lyrics_notification_progress lyrics_notifications_enabled
            lyrics_pseudo_timing lyrics_qq_bracket_backing lyrics_reduce_motion lyrics_romanization
            lyrics_scale_bounce_enabled lyrics_skyline_enabled lyrics_skyline_keep_awake
            lyrics_skyline_song_info lyrics_tap_seek lyrics_translation lyrics_vocal_layout
            lyrics_word_bounce_enabled lyrics_word_by_word placement_cloud_home placement_cloud_library
            placement_cloud_tab placement_downloads_home placement_downloads_library
            placement_downloads_tab placement_podcasts_home placement_podcasts_library
            placement_podcasts_tab playback_previous_restarts playback_show_volume_slider
            player_artwork_motion player_background_isolation player_flowing_backdrop
            player_flowing_mix_boost player_frosted_glass player_keep_screen_on player_show_quality_tip
            recognition_offline reduce_motion service_home system_lyrics_enabled tab_explore tab_history
            tab_home tab_library tab_swipe transition_ui_enabled
        """)
        fields(ConfigType.Text, """
            lyrics_lookup
            appearance_record bottom_tab_style brand_icon_shape cloud_dock_tabs dock_more_hidden dock_tabs
            downloads_auto_cache_quality equalizer_preset floating_lyrics_secondary_mode
            general_default_tab general_split_mini_player_position general_split_navigation_position
            general_swipe_full_action glass_Liquid_finish glass_Liquid_timing glass_style
            home_section_order library_default_page lyric_language lyrics_font_weight lyrics_lift_mode
            lyrics_long_tone_detection lyrics_rendering_quality lyrics_romanization_display_mode
            lyrics_style lyrics_text_pv_style lyrics_translation_display_mode music_area
            notification_left_action notification_right_action page_appearance playback_output_mode
            playback_volume_mode player_background_mode player_screen_awake_mode player_shell
            recognition_duration settings_collapsed_sections system_font_scope system_lyrics_title_mode
            tab_order theme_accent theme_mode transition_curve
        """)
        fields(ConfigType.Integer, """
            capsule_tab_count cloud_dock_count dock_tab_count downloads_auto_cache_threshold
            floating_lyrics_font_size lyrics_advance_ms lyrics_background_frame_rate
            lyrics_focus_color_lead_ms lyrics_follow_delay_ms lyrics_interface_auto_hide_ms
            lyrics_long_tone_threshold_ms lyrics_refresh_rate lyrics_scale_bounce_duration_ms
            lyrics_scroll_hide_threshold_dp lyrics_skyline_ambient_lines
            lyrics_skyline_ambient_max_characters lyrics_skyline_ambient_max_visible
            player_transition_duration_ms welcome_seconds
        """)
        fields(ConfigType.Decimal, """
            appearance_period equalizer_preamp_db glass_Liquid_ThicknessPct lyrics_blur_strength
            tv_glass_clarity tv_glass_refraction tv_glass_blur tv_glass_light tv_glass_material tv_glass_original_color
            lyrics_cascade_bounce lyrics_cascade_bounce_gradient lyrics_cascade_catch_up_ratio
            lyrics_cascade_chase_gradient lyrics_cascade_delay_increase_ms lyrics_cascade_delay_ms
            lyrics_cascade_duration_ms lyrics_cascade_following_delay_ms lyrics_dim_amount
            lyrics_distance_blur_scale lyrics_focus_position lyrics_focus_scale lyrics_font_scale
            lyrics_glow_strength lyrics_hidden_blur_scale lyrics_highlight_gradient_reduction
            lyrics_highlight_gradient_width lyrics_inactive_opacity lyrics_long_tone_strength
            lyrics_romanization_font_scale lyrics_romanization_opacity lyrics_scale_bounce
            lyrics_skyline_ambient_blur lyrics_skyline_ambient_drift lyrics_skyline_ambient_font_size
            lyrics_skyline_ambient_max_tilt lyrics_skyline_ambient_opacity lyrics_skyline_current_font_size
            lyrics_skyline_current_max_scale lyrics_skyline_current_spacing lyrics_skyline_current_width
            lyrics_skyline_next_font_size lyrics_skyline_next_opacity lyrics_snap_threshold_ms
            lyrics_spacing_scale lyrics_text_pv_animation_speed lyrics_text_pv_motion_intensity
            lyrics_translation_font_scale lyrics_translation_opacity player_flowing_brightness
            player_flowing_saturation player_flowing_speed
        """)
        for (style in GlassStyle.entries) for (dial in GlassDial.entries) {
            if (style == GlassStyle.Liquid || !dial.liquidOnly) put("glass_${style.name}_${dial.name}", ConfigType.Decimal)
        }
        for (scene in BackgroundScene.entries) for (dark in listOf(true, false)) {
            val slot = SceneSlot(scene, dark)
            put(slot.glass, ConfigType.Flag)
            for (key in listOf(slot.opacity, slot.mask, slot.blur)) put(key, ConfigType.Decimal)
        }
    }

    private val modes = buildMap {
        fields(ConfigType.Flag, """
            auto_mix autoplay shuffle smart_queue automix_loop automix_tempo_matching
            automix_skip_quiet_opening automix_analyze_streaming
        """)
        fields(ConfigType.Text, "automix_mode automix_fade_curve automix_fallback")
        fields(ConfigType.Integer, "repeat_mode automix_transition_bars automix_tail_cut_bars automix_smart_queue_analysis_limit")
        fields(ConfigType.Decimal, "automix_max_tempo_adjustment automix_minimum_confidence")
        fields(ConfigType.Millis, "automix_fixed_duration_ms automix_preload_lead_ms")
    }

    private fun type(group: ConfigGroup, key: String): ConfigType? = when (group) {
        ConfigGroup.Preferences -> preferences[key] ?: when {
            shelfKey.matches(key) -> ConfigType.Text
            bandKey.matches(key) -> ConfigType.Decimal
            else -> null
        }
        ConfigGroup.Modes -> modes[key]
        ConfigGroup.Quality -> if (key == "music_quality") ConfigType.Text else null
        ConfigGroup.Network -> when (key) {
            "enabled" -> ConfigType.Flag
            "wifi_quality", "mobile_quality" -> ConfigType.Text
            else -> null
        }
    }

    fun value(group: ConfigGroup, key: String, raw: Any?): Any? {
        if (group == ConfigGroup.Preferences && key.startsWith("glass_")) {
            val base = key.removeSuffix("_light").removeSuffix("_dark")
            if (base != key && base in preferences) return value(group, base, raw)
        }
        val value = type(group, key)?.read(raw) ?: return null
        val valid = when (key) {
            "theme_mode" -> MeloXThemeMode.entries.any { it.name == value }
            "page_appearance" -> MeloXPageAppearance.entries.any { it.name == value }
            "bottom_tab_style" -> BottomTabStyle.entries.any { it.name == value }
            "theme_accent" -> value == "" || (value as String).matches(Regex("#[0-9a-fA-F]{6}"))
            "player_shell" -> MeloXPlayerShell.entries.any { it.name == value }
            "player_background_mode" -> MeloXPlayerBackgroundMode.entries.any { it.name == value }
            "glass_style" -> GlassStyle.entries.any { it.name == value }
            "repeat_mode" -> value as Int in 0..2
            "lyrics_advance_ms" -> value as Int in -5_000..5_000
            "welcome_seconds" -> value as Int in 0..5
            "dock_tab_count", "cloud_dock_count", "capsule_tab_count" -> value == 0 || value as Int in 2..6
            "automix_fixed_duration_ms" -> value as Long in 3_000L..20_000L
            "automix_preload_lead_ms" -> value as Long in 30_000L..180_000L
            else -> true
        }
        return value.takeIf { valid }
    }
}
