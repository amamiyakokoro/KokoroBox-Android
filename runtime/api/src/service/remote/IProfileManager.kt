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



package com.amamiyakokoro.box.service.remote

import com.amamiyakokoro.box.service.runtime.entity.Profile
import java.util.*

/** Applied only after the proposed subscription has been downloaded and validated. */
data class ProfileUpdateSettings(
    val name: String,
    val source: String,
    val interval: Long,
    val userAgent: String,
)

interface IProfileManager {
    suspend fun create(type: Profile.Type, name: String, source: String = "", userAgent: String = ""): UUID
    suspend fun clone(uuid: UUID): UUID
    suspend fun delete(uuid: UUID)
    suspend fun patch(uuid: UUID, name: String, source: String, interval: Long, userAgent: String)
    suspend fun update(
        uuid: UUID,
        callback: IFetchObserver? = null,
        settings: ProfileUpdateSettings? = null,
    )
    suspend fun queryByUUID(uuid: UUID): Profile?
    suspend fun queryAll(): List<Profile>
    suspend fun queryActive(): Profile?
    suspend fun setActive(profile: Profile)
    suspend fun clearActive(profile: Profile)
    suspend fun reorder(uuids: List<UUID>)
}
