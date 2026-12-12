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



package com.amamiyakokoro.box.data.store

import com.amamiyakokoro.box.data.model.OverrideMetadata
import com.amamiyakokoro.box.data.model.ProfileBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import timber.log.Timber

class ProfileBindingStore(configStore: OverrideConfigStore) : ProfileBindingProvider {
    private val metadataStore = configStore.metadataStore
    private val bindingsStateFlow = metadataStore.bindings

    init {
        loadBindings()
    }

    override suspend fun getBinding(profileId: String): ProfileBinding? = withContext(Dispatchers.IO) {
        loadBindings()[profileId]
    }

    override fun getBindingFlow(profileId: String): Flow<ProfileBinding?> {
        return bindingsStateFlow.asStateFlow().map { bindings ->
            bindings[profileId]
        }
    }

    override suspend fun setBinding(binding: ProfileBinding) = withContext(Dispatchers.IO) {
        metadataStore.update { it.upsertProfileChain(binding) }
        Unit
    }

    override suspend fun removeBinding(profileId: String) = withContext(Dispatchers.IO) {
        metadataStore.update { it.removeProfileChain(profileId) }
        Unit
    }

    override suspend fun getAllBindings(): List<ProfileBinding> = withContext(Dispatchers.IO) {
        loadBindings().values.toList()
    }

    override fun getAllBindingsFlow(): Flow<List<ProfileBinding>> {
        return bindingsStateFlow.asStateFlow().map { bindings ->
            bindings.values.toList()
        }
    }

    override suspend fun getProfilesUsingOverride(overrideId: String): List<String> = withContext(Dispatchers.IO) {
        loadBindings().values
            .filter { binding ->
                isOverrideApplied(binding, overrideId)
            }
            .map { it.profileId }
    }

    override suspend fun isOverrideInUse(overrideId: String): Boolean = withContext(Dispatchers.IO) {
        loadBindings().values.any { binding ->
            isOverrideApplied(binding, overrideId)
        }
    }

    override suspend fun getOverrideUsageCount(overrideId: String): Int = withContext(Dispatchers.IO) {
        loadBindings().values.count { binding ->
            isOverrideApplied(binding, overrideId)
        }
    }

    override suspend fun enableOverride(profileId: String) {
        val existing = getBinding(profileId)
        if (existing != null) {
            setBinding(existing.setEnabled(true))
        } else {

            setBinding(ProfileBinding(profileId = profileId, enabled = true))
        }
    }

    override suspend fun disableOverride(profileId: String) {
        val existing = getBinding(profileId)
        if (existing != null) {
            setBinding(existing.setEnabled(false))
        } else {
            setBinding(ProfileBinding.disabled(profileId))
        }
    }

    override suspend fun addOverride(profileId: String, overrideId: String, index: Int?) {
        val existing = getBinding(profileId)
        val binding = existing?.addOverride(overrideId, index)
            ?: ProfileBinding.withOverride(profileId, overrideId)
        setBinding(binding)
    }

    override suspend fun removeOverride(profileId: String, overrideId: String) {
        val existing = getBinding(profileId) ?: return
        setBinding(existing.removeOverride(overrideId))
    }

    override suspend fun clearOverrides(profileId: String) {
        val existing = getBinding(profileId) ?: return
        setBinding(existing.clearOverrides())
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        metadataStore.update { it.copy(profileChains = emptyMap()) }
        Unit
    }

    suspend fun setOverrides(profileId: String, overrideIds: List<String>) {
        val existing = getBinding(profileId)
        val binding = if (existing != null) {
            existing.setOverrides(overrideIds)
        } else {
            ProfileBinding.withOverrides(profileId, overrideIds)
        }
        setBinding(binding)
    }

    suspend fun moveOverride(profileId: String, fromIndex: Int, toIndex: Int) {
        val existing = getBinding(profileId) ?: return
        setBinding(existing.moveOverride(fromIndex, toIndex))
    }

    private fun loadBindings(): Map<String, ProfileBinding> {
        return try {
            metadataStore.read().profileChains
        } catch (e: Exception) {
            Timber.w(e, "Failed to load bindings from metadata.json, returning empty map")
            emptyMap()
        }
    }

    private fun isBuiltinPresetOverrideId(overrideId: String): Boolean {
        return overrideId.startsWith(OverrideMetadata.SYSTEM_PREFIX)
    }

    private fun isOverrideApplied(binding: ProfileBinding, overrideId: String): Boolean {
        return if (isBuiltinPresetOverrideId(overrideId)) {
            binding.enabled
        } else {
            binding.overrideIds.contains(overrideId)
        }
    }
}
