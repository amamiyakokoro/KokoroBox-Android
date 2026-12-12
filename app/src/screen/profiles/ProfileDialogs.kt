/*
 * This file is part of KokoroBox.
 *
 * KokoroBox is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (c)  AmamiyaKokoro 2025 - Present
 *
 */



package com.amamiyakokoro.box.screen.profiles

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amamiyakokoro.box.data.model.OverrideConfig
import com.amamiyakokoro.box.core.locale.R as LocaleR
import com.amamiyakokoro.box.data.integration.kokoro.KokoroApi as KokoroBackendApi
import com.amamiyakokoro.box.data.model.ProfileBinding
import com.amamiyakokoro.box.presentation.component.AppActionBottomSheet
import com.amamiyakokoro.box.presentation.component.AppBottomSheetCloseAction
import com.amamiyakokoro.box.presentation.component.AppBottomSheetConfirmAction
import com.amamiyakokoro.box.presentation.component.AppDialog
import com.amamiyakokoro.box.presentation.component.AppDialogDefaults
import com.amamiyakokoro.box.presentation.component.AppTextFieldDialog
import com.amamiyakokoro.box.presentation.component.Card
import com.amamiyakokoro.box.presentation.component.DialogButtonRow
import com.amamiyakokoro.box.presentation.component.PreferenceListItem
import com.amamiyakokoro.box.presentation.component.PreferenceSwitchItem
import com.amamiyakokoro.box.presentation.component.md3.YumeMd3OutlinedTextField
import com.amamiyakokoro.box.presentation.theme.AppTheme
import com.amamiyakokoro.box.service.runtime.entity.Profile

private const val PROFILE_SETTINGS_MIN_HEIGHT_FRACTION = 0.5f
private const val PROFILE_SETTINGS_MAX_HEIGHT_FRACTION = 0.7f
private const val SYSTEM_OVERRIDE_PREFIX = "preset-"

@Composable
internal fun EditProfileNameDialog(
    show: Boolean,
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var editName by remember { mutableStateOf(currentName) }

    AppTextFieldDialog(
        show = show,
        title = stringResource(LocaleR.string.profiles_page_edit_dialog_title),
        value = editName,
        onValueChange = { editName = it },
        onDismissRequest = onDismiss,
        onConfirm = { onConfirm(editName) },
        label = stringResource(LocaleR.string.profiles_page_input_profile_name),
        singleLine = true,
    )
}

@Composable
internal fun DeleteConfirmDialog(
    show: Boolean,
    profileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
) {
    AppDialog(
        show = show,
        modifier = Modifier,
        title = stringResource(LocaleR.string.profiles_page_delete_dialog_title),
        titleColor = AppDialogDefaults.titleColor(),
        summary = stringResource(LocaleR.string.profiles_page_delete_dialog_message).format(profileName),
        summaryColor = AppDialogDefaults.summaryColor(),
        backgroundColor = AppDialogDefaults.backgroundColor(),
        enableWindowDim = true,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
        outsideMargin = AppDialogDefaults.outsideMargin,
        insideMargin = AppDialogDefaults.insideMargin,
        defaultWindowInsetsPadding = true,
        content = {
            DialogButtonRow(
                onCancel = onDismiss,
                onConfirm = onConfirm,
                cancelText = stringResource(LocaleR.string.profiles_page_button_cancel),
                confirmText = stringResource(LocaleR.string.profiles_page_delete_dialog_confirm),
                confirmDestructive = true,
            )
        })
}

@Composable
internal fun ShareOptionsDialog(
    show: Boolean,
    profile: Profile,
    onDismiss: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    onShareFile: (Profile) -> Unit,
    onShareLink: (Profile) -> Unit
) {
    val spacing = AppTheme.spacing

    AppDialog(
        show = show,
        modifier = Modifier,
        title = stringResource(LocaleR.string.profiles_page_share_dialog_title),
        titleColor = AppDialogDefaults.titleColor(),
        summary = null,
        summaryColor = AppDialogDefaults.summaryColor(),
        backgroundColor = AppDialogDefaults.backgroundColor(),
        enableWindowDim = true,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
        outsideMargin = AppDialogDefaults.outsideMargin,
        insideMargin = AppDialogDefaults.insideMargin,
        defaultWindowInsetsPadding = true,
        content = {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.space12)
            ) {
                if (profile.type == Profile.Type.Url && !KokoroApi.isManagedConfigUrl(profile.source)) {
                    Button(
                        onClick = { onShareLink(profile) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(LocaleR.string.profiles_page_share_dialog_share_link))
                    }
                }
                OutlinedButton(
                    onClick = { onShareFile(profile) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(LocaleR.string.profiles_page_share_dialog_share_file))
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(LocaleR.string.profiles_page_button_cancel))
                }
            }
        })
}

@Composable
internal fun ProfileSettingsDialog(
    show: Boolean,
    profile: Profile,
    userConfigs: List<OverrideConfig>,
    binding: ProfileBinding?,
    subscriptionOptions: KokoroSubscriptionOptions,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onSaveProfileMeta: (String, String, Long, String, Boolean) -> Unit,
    onSaveOverrideSettings: (Boolean, List<String>) -> Unit,
) {
    val spacing = AppTheme.spacing
    val opacity = AppTheme.opacity
    val componentSizes = AppTheme.sizes

    val initialSystemPresetEnabled = binding?.enabled ?: false
    val initialOverrideIds = binding
        ?.overrideIds
        .orEmpty()
        .filterNot(::isBuiltinPresetOverrideId)
    val initialSubscriptionSettings = KokoroApi.parseConfigSettings(profile.source)
    val isKokoroSubscription = KokoroApi.isManagedConfigUrl(profile.source)
    var editName by remember { mutableStateOf(profile.name) }
    var editSource by remember { mutableStateOf("") }
    var editUserAgent by remember { mutableStateOf(profile.userAgent) }
    var subscriptionSettings by remember(profile.uuid, profile.source) {
        mutableStateOf(initialSubscriptionSettings)
    }
    var systemPresetSelected by remember { mutableStateOf(initialSystemPresetEnabled) }
    var pendingSelectedUserOverrideIds by remember { mutableStateOf(emptyList<String>()) }

    LaunchedEffect(
        show,
        profile.uuid,
        profile.name,
        profile.userAgent,
        binding?.overrideIds,
        binding?.enabled,
    ) {
        if (show) {
            editName = profile.name
            editSource = ""
            editUserAgent = profile.userAgent
            subscriptionSettings = initialSubscriptionSettings
            systemPresetSelected = initialSystemPresetEnabled
            pendingSelectedUserOverrideIds = initialOverrideIds
        }
    }

    val toggleUserOverrideSelection: (String, Boolean) -> Unit = { overrideId, isSelected ->
        pendingSelectedUserOverrideIds =
            toggleOverrideIdSelection(pendingSelectedUserOverrideIds, overrideId, isSelected)
    }
    val saveSettings = {
        val trimmedName = editName.trim()
        val trimmedSource = editSource.trim()
        val normalizedSubscriptionSettings = subscriptionSettings
            ?.takeIf { it != initialSubscriptionSettings }
            ?.let(subscriptionOptions::normalize)
        val targetSource = when {
            isKokoroSubscription -> KokoroBackendApi.editedSubscriptionUrl(
                profile.source,
                normalizedSubscriptionSettings?.let(KokoroApi::buildConfigUrl),
            )
            profile.type == Profile.Type.Url && trimmedSource.isNotEmpty() -> trimmedSource
            else -> profile.source
        }
        val targetInterval = normalizedSubscriptionSettings?.let(KokoroApi::intervalMillis)
            ?: profile.interval
        val targetUserAgent = if (isKokoroSubscription) {
            KokoroApi.subscriptionUserAgent
        } else {
            editUserAgent.trim()
        }
        val shouldRefresh = normalizedSubscriptionSettings != null && targetSource != profile.source
        if (trimmedName.isNotEmpty() && targetSource.isNotEmpty() &&
            (trimmedName != profile.name || targetSource != profile.source ||
                targetInterval != profile.interval || targetUserAgent != profile.userAgent)
        ) {
            onSaveProfileMeta(trimmedName, targetSource, targetInterval, targetUserAgent, shouldRefresh)
        }

        val finalSelectedOverrideIds = buildFinalOverrideIds(pendingSelectedUserOverrideIds)
        onSaveOverrideSettings(systemPresetSelected, finalSelectedOverrideIds)
        onDismiss()
    }

    AppActionBottomSheet(
        show = show,
        modifier = Modifier,
        title = stringResource(LocaleR.string.profiles_page_settings_dialog_title),
        startAction = {
            AppBottomSheetCloseAction(
                onClick = onDismiss,
                contentDescription = stringResource(LocaleR.string.profiles_page_button_cancel),
            )
        },
        endAction = {
            AppBottomSheetConfirmAction(
                onClick = saveSettings,
                contentDescription = stringResource(LocaleR.string.profiles_page_button_confirm),
            )
        },
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
        enableNestedScroll = true,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
        ) {
            val minimumSheetHeight = maxHeight * PROFILE_SETTINGS_MIN_HEIGHT_FRACTION
            val maximumSheetHeight = maxHeight * PROFILE_SETTINGS_MAX_HEIGHT_FRACTION

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minimumSheetHeight, max = maximumSheetHeight)
                    .padding(bottom = spacing.space16),
                verticalArrangement = Arrangement.spacedBy(spacing.space16),
            ) {
                YumeMd3OutlinedTextField(
                    value = editName,
                    onValueChange = { editName = it },
                    label = stringResource(LocaleR.string.profiles_page_input_profile_name),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (profile.type == Profile.Type.Url) {
                    if (subscriptionSettings != null) {
                        MihomoSubscriptionSettingsContent(
                            settings = subscriptionOptions.normalize(subscriptionSettings!!),
                            availableOptions = subscriptionOptions,
                            onSettingsChange = { subscriptionSettings = it },
                        )
                    } else {
                        YumeMd3OutlinedTextField(
                            value = editSource,
                            onValueChange = { editSource = it },
                            label = stringResource(LocaleR.string.profiles_page_settings_dialog_change_link),
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                        )
                    }

                    if (!isKokoroSubscription) {
                        YumeMd3OutlinedTextField(
                            value = editUserAgent,
                            onValueChange = { editUserAgent = it },
                            label = stringResource(LocaleR.string.profiles_page_input_subscription_user_agent),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Card {
                    PreferenceSwitchItem(
                        title = stringResource(LocaleR.string.profiles_page_settings_dialog_system_preset),
                        summary = stringResource(LocaleR.string.profiles_page_settings_dialog_system_preset_summary),
                        checked = systemPresetSelected,
                        onCheckedChange = { systemPresetSelected = it },
                    )
                }

                if (userConfigs.isNotEmpty()) {
                    Card {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            userConfigs.forEachIndexed { index, config ->
                                val isSelected = config.id in pendingSelectedUserOverrideIds
                                PreferenceListItem(
                                    title = config.name,
                                    summary = config.description?.takeIf { it.isNotBlank() }
                                        ?: stringResource(LocaleR.string.profiles_page_settings_dialog_no_description),
                                    endActions = {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = {
                                                toggleUserOverrideSelection(config.id, isSelected)
                                            },
                                        )
                                    },
                                    onClick = {
                                        toggleUserOverrideSelection(config.id, isSelected)
                                    },
                                )
                                if (index < userConfigs.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = spacing.space16),
                                        thickness = componentSizes.thinDividerThickness,
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = opacity.outline),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun toggleOverrideIdSelection(
    selectedOverrideIds: List<String>,
    overrideId: String,
    isSelected: Boolean,
): List<String> {
    return if (isSelected) {
        selectedOverrideIds - overrideId
    } else {
        (selectedOverrideIds + overrideId).distinct()
    }
}

private fun buildFinalOverrideIds(
    selectedUserOverrideIds: List<String>,
): List<String> {
    return selectedUserOverrideIds
        .filterNot(::isBuiltinPresetOverrideId)
        .distinct()
}

private fun isBuiltinPresetOverrideId(overrideId: String): Boolean {
    return overrideId.startsWith(SYSTEM_OVERRIDE_PREFIX)
}
