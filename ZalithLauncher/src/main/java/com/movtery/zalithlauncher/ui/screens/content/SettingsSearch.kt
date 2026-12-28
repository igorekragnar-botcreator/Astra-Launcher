/*
 * Astra Launcher
 * Copyright (C) 2026 Astra Launcher contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.movtery.zalithlauncher.ui.screens.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.screens.NormalNavKey
import com.movtery.zalithlauncher.ui.screens.TitledNavKey

private val searchIndex = listOf(
    R.string.settings_renderer_global_renderer_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_config_title to NormalNavKey.Settings.Renderer,
    R.string.generic_download to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_global_vulkan_driver_title to NormalNavKey.Settings.Renderer,
    R.string.settings_game_graphics_api_title to NormalNavKey.Settings.Renderer,
    R.string.settings_game_graphics_api_default to NormalNavKey.Settings.Renderer,
    R.string.settings_game_graphics_api_default_opengl to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_resolution_rule_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_resolution_scale_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_full_screen_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_sustained_performance_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_vulkan_driver_system_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_zink_driver_adreno to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_vsync_in_zink_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_surface_title to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_shader_dump_title to NormalNavKey.Settings.Renderer,
    R.string.renderer_version_support to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_resolution_custom_width to NormalNavKey.Settings.Renderer,
    R.string.settings_renderer_resolution_custom_height to NormalNavKey.Settings.Renderer,
    R.string.settings_game_version_isolation_title to NormalNavKey.Settings.Game,
    R.string.settings_game_skip_game_integrity_check_title to NormalNavKey.Settings.Game,
    R.string.settings_game_version_custom_info_title to NormalNavKey.Settings.Game,
    R.string.settings_game_java_runtime_title to NormalNavKey.Settings.Game,
    R.string.settings_game_auto_pick_java_runtime_title to NormalNavKey.Settings.Game,
    R.string.generic_download to NormalNavKey.Settings.Game,
    R.string.settings_game_native_lib_plugin_title to NormalNavKey.Settings.Game,
    R.string.settings_game_java_memory_title to NormalNavKey.Settings.Game,
    R.string.settings_game_java_memory_used_text to NormalNavKey.Settings.Game,
    R.string.settings_game_java_memory_allocation_text to NormalNavKey.Settings.Game,
    R.string.settings_game_jvm_args_title to NormalNavKey.Settings.Game,
    R.string.settings_game_show_log_automatic_title to NormalNavKey.Settings.Game,
    R.string.settings_game_log_text_size_title to NormalNavKey.Settings.Game,
    R.string.settings_game_log_buffer_flush_interval_title to NormalNavKey.Settings.Game,
    R.string.settings_renderer_from_plugins to NormalNavKey.Settings.Game,
    R.string.renderer_version_support to NormalNavKey.Settings.Game,
    R.string.settings_control_mouse_physical_mouse_mode_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_arrow_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_link_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_ibeam_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_crosshair_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_resize_ns_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_resize_ew_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_resize_all_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_not_allowed_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_size_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_hide_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_enable_click_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_control_mode_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_sensitivity_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_capture_sensitivity_title to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_long_press_delay_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gesture_control_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gesture_tap_action_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gesture_long_press_action_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gesture_long_press_delay_title to NormalNavKey.Settings.Control,
    R.string.settings_control_opacity_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_unsupported to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_sensitivity_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_sample_rate_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_smoothing_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_smoothing_window_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_invert_x_title to NormalNavKey.Settings.Control,
    R.string.settings_control_gyroscope_invert_y_title to NormalNavKey.Settings.Control,
    R.string.settings_control_physical_key_bind_ime_title to NormalNavKey.Settings.Control,
    R.string.control_keyboard_bind_title to NormalNavKey.Settings.Control,
    R.string.settings_control_physical_key_bind_ime_un_bind to NormalNavKey.Settings.Control,
    R.string.generic_reset to NormalNavKey.Settings.Control,
    R.string.settings_control_physical_key_bind_ime_bound to NormalNavKey.Settings.Control,
    R.string.settings_control_mouse_pointer_hotspot to NormalNavKey.Settings.Control,
    R.string.settings_gamepad_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_input_mode_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_remapping_reset_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_remapping_reset_finished to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_deadzone_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_cursor_sensitivity_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_camera_sensitivity_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_joystick_mode_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_config_title to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_config_delete to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_config_create to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_mapping_in_game to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_mapping_in_menu to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_mapping_bound to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_mapping_unbound to NormalNavKey.Settings.Gamepad,
    R.string.generic_reset to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_config_create_name to NormalNavKey.Settings.Gamepad,
    R.string.settings_gamepad_config_create_contains to NormalNavKey.Settings.Gamepad,
    R.string.generic_cannot_empty to NormalNavKey.Settings.Gamepad,
    R.string.settings_launcher_color_theme_title to NormalNavKey.Settings.Launcher,
    R.string.theme_color_dynamic to NormalNavKey.Settings.Launcher,
    R.string.theme_color_astra to NormalNavKey.Settings.Launcher,
    R.string.theme_color_embermire to NormalNavKey.Settings.Launcher,
    R.string.theme_color_velvet_rose to NormalNavKey.Settings.Launcher,
    R.string.theme_color_mistwave to NormalNavKey.Settings.Launcher,
    R.string.theme_color_glacier to NormalNavKey.Settings.Launcher,
    R.string.theme_color_verdant_field to NormalNavKey.Settings.Launcher,
    R.string.theme_color_urban_ash to NormalNavKey.Settings.Launcher,
    R.string.theme_color_verdant_dawn to NormalNavKey.Settings.Launcher,
    R.string.generic_custom to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_dark_mode_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_language to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_festivals_effects_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_full_screen_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_background_opacity_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_background_video_volume_title to NormalNavKey.Settings.Launcher,
    R.string.settings_title_blur to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_animate_speed_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_animate_extent_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_swap_animate_type_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_mirror_game_source_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_mirror_asset_platform_source_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_log_retention_days_title to NormalNavKey.Settings.Launcher,
    R.string.unit_day to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_log_share_title to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_log_share_packing to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_color_theme_style to NormalNavKey.Settings.Launcher,
    R.string.theme_color_picker_edit_hex to NormalNavKey.Settings.Launcher,
    R.string.generic_cancel to NormalNavKey.Settings.Launcher,
    R.string.generic_confirm to NormalNavKey.Settings.Launcher,
    R.string.theme_color_picker_edit_hex_invalid to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_background_importing to NormalNavKey.Settings.Launcher,
    R.string.settings_launcher_background_title to NormalNavKey.Settings.Launcher,
    R.string.generic_reset to NormalNavKey.Settings.Launcher,
    R.string.generic_refresh to NormalNavKey.Settings.JavaManager,
    R.string.multirt_no_java_8 to NormalNavKey.Settings.JavaManager,
    R.string.execute_jar_title to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_deleting to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_provided_by_launcher to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_version_name to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_corrupt to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_version_code to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_version_arch to NormalNavKey.Settings.JavaManager,
    R.string.multirt_runtime_incompatible_arch to NormalNavKey.Settings.JavaManager,
    R.string.generic_delete to NormalNavKey.Settings.JavaManager,
    R.string.generic_cancel to NormalNavKey.Settings.JavaManager,
    R.string.control_manage_create_new_name to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new_author to NormalNavKey.Settings.ControlManager,
    R.string.generic_save to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_info_description to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new_version_name to NormalNavKey.Settings.ControlManager,
    R.string.generic_input_length to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_list_empty to NormalNavKey.Settings.ControlManager,
    R.string.generic_refresh to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_info_unsupport to NormalNavKey.Settings.ControlManager,
    R.string.generic_copy to NormalNavKey.Settings.ControlManager,
    R.string.generic_delete to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_info_empty to NormalNavKey.Settings.ControlManager,
    R.string.generic_unspecified to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_info_description_empty to NormalNavKey.Settings.ControlManager,
    R.string.generic_share to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_info_edit to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new_field_blank to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new_field_long to NormalNavKey.Settings.ControlManager,
    R.string.control_manage_create_new_title to NormalNavKey.Settings.ControlManager,
    R.string.generic_cancel to NormalNavKey.Settings.ControlManager,
    R.string.about_launcher_title to NormalNavKey.Settings.AboutInfo,
    R.string.about_launcher_version to NormalNavKey.Settings.AboutInfo,
    R.string.upgrade_title to NormalNavKey.Settings.AboutInfo,
    R.string.about_launcher_project_link to NormalNavKey.Settings.AboutInfo,
    R.string.about_launcher_author_movtery_title to NormalNavKey.Settings.AboutInfo,
    R.string.about_launcher_author_movtery_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_sponsor to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_title to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_bangbang93_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_fcl_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_hmcl_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_mcmod to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_mcmod_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_mcim_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_pcl_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_pojav_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_github_community to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_github_community_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_weblate_community to NormalNavKey.Settings.AboutInfo,
    R.string.about_acknowledgements_weblate_community_text to NormalNavKey.Settings.AboutInfo,
    R.string.about_library_title to NormalNavKey.Settings.AboutInfo,
    R.string.about_plugin_title to NormalNavKey.Settings.AboutInfo,
    R.string.generic_open_link to NormalNavKey.Settings.AboutInfo
)

/** Searches localized setting labels; results open the section owning the setting. */
@Composable
fun SettingsSearch(onNavigate: (TitledNavKey) -> Unit, content: @Composable () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = query, onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 4.dp),
        singleLine = true, label = { Text(stringResource(R.string.horizon_search_settings)) },
        trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) {
            Text(stringResource(R.string.generic_cancel)) } }
    )
    if (query.isBlank()) content() else {
        val labels = searchIndex.map { (res, key) -> stringResource(res) to key }
            .filter { (label, _) -> label.contains(query.trim(), ignoreCase = true) }
            .distinct().take(40)
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 36.dp)) {
            if (labels.isEmpty()) item { Text(stringResource(R.string.horizon_search_empty),
                Modifier.padding(vertical = 16.dp)) }
            items(labels) { (label, key) ->
                ListItem(headlineContent = { Text(label) },
                    supportingContent = { Text(stringResource(R.string.horizon_open_section)) },
                    modifier = Modifier.heightIn(min = 56.dp).clickable {
                        query = ""; onNavigate(key)
                    })
            }
        }
    }
}
