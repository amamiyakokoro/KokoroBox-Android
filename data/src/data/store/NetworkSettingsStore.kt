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

import com.amamiyakokoro.box.core.model.RootTunDnsMode
import com.amamiyakokoro.box.core.model.DnsPresetMode
import com.amamiyakokoro.box.data.model.AccessControlMode
import com.amamiyakokoro.box.data.model.ProxyMode
import com.amamiyakokoro.box.data.model.TunStack
import com.tencent.mmkv.MMKV

class NetworkSettingsStore(externalMmkv: MMKV) : MMKVPreference(externalMmkv = externalMmkv) {

    val proxyMode by enumFlow(ProxyMode.Tun)

    val bypassPrivateNetwork by boolFlow(true)
    val dnsHijack by boolFlow(true)
    val antiPollutionDns by boolFlow(false)
    val overseasDns by boolFlow(false)
    val allowBypass by boolFlow(true)
    val enableIPv6 by boolFlow(false)
    val systemProxy by boolFlow(true)

    val tunStack by enumFlow(TunStack.System)
    val tunRouteExcludeAddress by stringListFlow(emptyList())
    val rootTunIfName by strFlow("Yume")
    val rootTunMtu by intFlow(1500)
    val rootTunAutoRoute by boolFlow(true)
    val rootTunStrictRoute by boolFlow(true)
    val rootTunAutoRedirect by boolFlow(true)
    val rootTunIncludeAndroidUser by intListFlow(listOf(0, 10))
    val rootTunRouteExcludeAddress by stringListFlow(emptyList())
    val rootTunDnsMode by enumFlow(RootTunDnsMode.RedirHost)
    val rootTunFakeIpRange by strFlow("198.18.0.1/16")
    val rootTunFakeIpRange6 by strFlow("fc00::/18")
    val accessControlMode by enumFlow(AccessControlMode.ALLOW_ALL)
    val accessControlPackages by stringSetFlow(emptySet())

    init {
        selectDnsPreset(DnsPresetMode.fromFlags(antiPollutionDns.value, overseasDns.value))
        setRootTunRouting(rootTunAutoRoute.value, rootTunAutoRedirect.value)
    }

    fun setRootTunRouting(autoRoute: Boolean, autoRedirect: Boolean): Boolean =
        setRootTunRoutingPreferences(rootTunAutoRoute, rootTunAutoRedirect, autoRoute, autoRedirect)

    fun selectDnsPreset(mode: DnsPresetMode): Boolean =
        setDnsPresetPreferences(antiPollutionDns, overseasDns, mode)
}

internal fun setRootTunRoutingPreferences(
    route: Preference<Boolean>,
    redirect: Preference<Boolean>,
    autoRoute: Boolean,
    autoRedirect: Boolean,
): Boolean {
    val enableRedirect = autoRoute && autoRedirect
    if (route.value == autoRoute && redirect.value == enableRedirect) return false
    // Mihomo requires routes whenever redirect is enabled, including between writes.
    if (!enableRedirect && redirect.value) redirect.set(false)
    if (route.value != autoRoute) route.set(autoRoute)
    if (enableRedirect && !redirect.value) redirect.set(true)
    return true
}

internal fun setDnsPresetPreferences(
    antiPollution: Preference<Boolean>,
    overseas: Preference<Boolean>,
    mode: DnsPresetMode,
): Boolean {
    val antiEnabled = mode == DnsPresetMode.AntiPollution
    val overseasEnabled = mode == DnsPresetMode.Overseas
    if (antiPollution.value == antiEnabled && overseas.value == overseasEnabled) return false
    // Disable the old preset before enabling the new one, including across service reads.
    if (!antiEnabled) antiPollution.set(false)
    if (!overseasEnabled) overseas.set(false)
    if (antiEnabled) antiPollution.set(true)
    if (overseasEnabled) overseas.set(true)
    return true
}
