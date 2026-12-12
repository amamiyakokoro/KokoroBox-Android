@file:Suppress("SpellCheckingInspection")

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

package com.amamiyakokoro.box.data.controller

import android.util.Base64
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import com.amamiyakokoro.box.core.model.RootTunDnsMode
import com.amamiyakokoro.box.core.model.DnsPresetMode
import com.amamiyakokoro.box.core.model.TunnelState
import com.amamiyakokoro.box.data.model.AccessControlMode
import com.amamiyakokoro.box.data.model.AppColorTheme
import com.amamiyakokoro.box.data.model.AppLanguage
import com.amamiyakokoro.box.data.model.AppUpdateChannel
import com.amamiyakokoro.box.data.model.MonetContrast
import com.amamiyakokoro.box.data.model.MonetStyle
import com.amamiyakokoro.box.data.model.ProxyDisplayMode
import com.amamiyakokoro.box.data.model.ProxyMode
import com.amamiyakokoro.box.data.model.ProxySortMode
import com.amamiyakokoro.box.data.model.ThemeMode
import com.amamiyakokoro.box.data.model.TunStack
import com.amamiyakokoro.box.data.store.AppSettingsStore
import com.amamiyakokoro.box.data.store.DEFAULT_HEALTH_CHECK_CONCURRENCY
import com.amamiyakokoro.box.data.store.SUPPORTED_HEALTH_CHECK_CONCURRENCY
import com.amamiyakokoro.box.data.store.LinkOpenMode
import com.amamiyakokoro.box.data.store.NetworkSettingsStore
import com.amamiyakokoro.box.data.store.ProfileLink
import com.amamiyakokoro.box.data.store.ProfileLinksStore
import com.amamiyakokoro.box.data.store.ProxyDisplaySettingsStore
import com.amamiyakokoro.box.data.store.OverrideConfigBackupEntry
import com.amamiyakokoro.box.data.store.OverrideConfigStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@Serializable
private data class UserSettingsBackup(
    val format: String = UserSettingsBackupController.BACKUP_FORMAT,
    val version: Int = UserSettingsBackupController.BACKUP_VERSION,
    val createdAt: Long = System.currentTimeMillis(),
    val stores: JsonObject,
    val assets: JsonObject = buildJsonObject { },
)

@OptIn(ExperimentalSerializationApi::class)
class UserSettingsBackupController(
    private val appSettingsStore: AppSettingsStore,
    private val networkSettingsStore: NetworkSettingsStore,
    private val profileLinksStore: ProfileLinksStore,
    private val proxyDisplaySettingsStore: ProxyDisplaySettingsStore,
    private val acgWallpaperStorage: AcgWallpaperStorage,
    private val overrideConfigStore: OverrideConfigStore,
) {
    companion object {
        const val BACKUP_FORMAT = "KokoroBoxUserSettingsBackup"
        const val BACKUP_VERSION = 3
        private const val MAX_BACKUP_BYTES = 32L * 1024 * 1024
    }

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportToStream(output: OutputStream) = withContext(Dispatchers.IO) {
        val backup = UserSettingsBackup(
            stores = buildJsonObject {
                put("app", exportAppSettings())
                put("feature", exportFeatureSettings())
                put("network", exportNetworkSettings())
                put("profileLinks", exportProfileLinks())
                put("proxyDisplay", exportProxyDisplaySettings())
                put("overrideConfigs", exportOverrideConfigs())
            },
            assets = exportAssets(),
        )
        json.encodeToStream(UserSettingsBackup.serializer(), backup, SizeLimitedOutputStream(output, MAX_BACKUP_BYTES))
    }

    suspend fun importFromStream(input: InputStream): Unit = withContext(Dispatchers.IO) {
        val backup = json.decodeFromStream(
            UserSettingsBackup.serializer(),
            SizeLimitedInputStream(input, MAX_BACKUP_BYTES, "Backup"),
        )
        require(backup.format == BACKUP_FORMAT) { "Unsupported backup format" }
        require(backup.version in 1..BACKUP_VERSION) { "Unsupported backup version" }
        val stores = decodeBackupStores(backup.stores, json)
        val wallpaperBytes = decodeWallpaper(backup.assets)
        val plan = BackupRestorePlan()
        stores.app?.let { plan.importAppSettings(it, wallpaperBytes != null) }
        stores.feature?.let { plan.importFeatureSettings(it) }
        stores.network?.let { plan.importNetworkSettings(it) }
        stores.profileLinks?.let { plan.importProfileLinks(it) }
        stores.proxyDisplay?.let { plan.importProxyDisplaySettings(it) }
        val commitOverrides = overrideConfigStore.prepareUserConfigBackup(stores.overrideConfigs)
        if (wallpaperBytes == null) {
            plan.commit(commitOverrides)
        } else {
            acgWallpaperStorage.restoreBackupBytes(wallpaperBytes) { uri ->
                plan.set(appSettingsStore.acgWallpaperUri, uri)
                plan.commit(commitOverrides)
            }
        }
    }

    private fun exportAssets(): JsonObject = buildJsonObject {
        val wallpaperBytes = acgWallpaperStorage.readBytes(appSettingsStore.acgWallpaperUri.value)
        if (wallpaperBytes != null) {
            put(
                "acgWallpaper",
                buildJsonObject {
                    put("encoding", "base64")
                    put("data", Base64.encodeToString(wallpaperBytes, Base64.NO_WRAP))
                },
            )
        }
    }

    private fun decodeWallpaper(assets: JsonObject): ByteArray? {
        val wallpaperObject = assets["acgWallpaper"]?.jsonObject ?: return null
        require((wallpaperObject.string("encoding") ?: "base64") == "base64") { "Unsupported wallpaper encoding" }
        val encodedData = requireNotNull(wallpaperObject.string("data")) { "Missing wallpaper data" }
        require(encodedData.isNotBlank()) { "Empty wallpaper data" }
        val maxBytes = AcgWallpaperStorage.MAX_BACKUP_WALLPAPER_BYTES
        require(encodedData.length <= ((maxBytes + 2) / 3) * 4) { "Backup wallpaper exceeds the 8 MiB limit" }
        return Base64.decode(encodedData, Base64.DEFAULT).also {
            require(it.size <= maxBytes) { "Backup wallpaper exceeds the 8 MiB limit" }
        }
    }

    private fun exportAppSettings(): JsonObject = buildJsonObject {
        put("themeMode", appSettingsStore.themeMode.value.name)
        put("appLanguage", appSettingsStore.appLanguage.value.name)
        put("colorTheme", appSettingsStore.colorTheme.value.name)
        put("monetStyle", appSettingsStore.monetStyle.value.name)
        put("monetContrast", appSettingsStore.monetContrast.value.name)
        put("monetColorIntensity", appSettingsStore.monetColorIntensity.value)
        put("themeAccentColorArgb", appSettingsStore.themeAccentColorArgb.value)
        put("acgWallpaperSeedColorArgb", appSettingsStore.acgWallpaperSeedColorArgb.value)
        put("invertOnPrimaryColors", appSettingsStore.invertOnPrimaryColors.value)
        put("automaticRestart", appSettingsStore.automaticRestart.value)
        put("autoUpdateCurrentProfileOnStart", appSettingsStore.autoUpdateCurrentProfileOnStart.value)
        put("automaticUpdateCheckEnabled", appSettingsStore.automaticUpdateCheckEnabled.value)
        put("appUpdateChannel", appSettingsStore.appUpdateChannel.value.name)
        put("hideAppIcon", appSettingsStore.hideAppIcon.value)
        put("excludeFromRecents", appSettingsStore.excludeFromRecents.value)
        put("showTrafficNotification", appSettingsStore.showTrafficNotification.value)
        put("bottomBarAutoHide", appSettingsStore.bottomBarAutoHide.value)
        put("bottomBarUseLegacyStyle", appSettingsStore.bottomBarUseLegacyStyle.value)
        put("acgMainUiEnabled", appSettingsStore.acgMainUiEnabled.value)
        put("acgWallpaperUri", appSettingsStore.acgWallpaperUri.value)
        put("acgWallpaperZoom", appSettingsStore.acgWallpaperZoom.value)
        put("acgWallpaperBiasX", appSettingsStore.acgWallpaperBiasX.value)
        put("acgWallpaperBiasY", appSettingsStore.acgWallpaperBiasY.value)
        put("acgSidebarExpanded", appSettingsStore.acgSidebarExpanded.value)
        put("pageScale", appSettingsStore.pageScale.value)
        put("singleNodeTest", appSettingsStore.singleNodeTest.value)
        put("healthCheckConcurrency", appSettingsStore.healthCheckConcurrency.value)
        put("screenshotProtectionEnabled", appSettingsStore.screenshotProtectionEnabled.value)
        put("biometricUnlockEnabled", appSettingsStore.biometricUnlockEnabled.value)
        put("customUserAgent", appSettingsStore.customUserAgent.value)
    }

    private fun BackupRestorePlan.importAppSettings(obj: JsonObject, hasWallpaper: Boolean) {
        set(appSettingsStore.themeMode, obj.enumValue<ThemeMode>("themeMode"))
        set(appSettingsStore.appLanguage, obj.enumValue<AppLanguage>("appLanguage"))
        set(appSettingsStore.colorTheme, obj.enumValue<AppColorTheme>("colorTheme"))
        set(appSettingsStore.monetStyle, obj.enumValue<MonetStyle>("monetStyle"))
        set(appSettingsStore.monetContrast, obj.enumValue<MonetContrast>("monetContrast"))
        set(appSettingsStore.monetColorIntensity, obj.float("monetColorIntensity"))
        set(appSettingsStore.themeAccentColorArgb, obj.long("themeAccentColorArgb"))
        set(appSettingsStore.acgWallpaperSeedColorArgb, obj.long("acgWallpaperSeedColorArgb"))
        set(appSettingsStore.invertOnPrimaryColors, obj.bool("invertOnPrimaryColors"))
        set(appSettingsStore.automaticRestart, obj.bool("automaticRestart"))
        set(appSettingsStore.autoUpdateCurrentProfileOnStart, obj.bool("autoUpdateCurrentProfileOnStart"))
        set(appSettingsStore.automaticUpdateCheckEnabled, obj.bool("automaticUpdateCheckEnabled"))
        set(appSettingsStore.appUpdateChannel, obj.enumValue<AppUpdateChannel>("appUpdateChannel"))
        set(appSettingsStore.hideAppIcon, obj.bool("hideAppIcon"))
        set(appSettingsStore.excludeFromRecents, obj.bool("excludeFromRecents"))
        set(appSettingsStore.showTrafficNotification, obj.bool("showTrafficNotification"))
        set(appSettingsStore.bottomBarAutoHide, obj.bool("bottomBarAutoHide"))
        set(appSettingsStore.bottomBarUseLegacyStyle, obj.bool("bottomBarUseLegacyStyle"))
        set(appSettingsStore.acgMainUiEnabled, obj.bool("acgMainUiEnabled"))
        if (!hasWallpaper) set(appSettingsStore.acgWallpaperUri, obj.string("acgWallpaperUri"))
        set(appSettingsStore.acgWallpaperZoom, obj.float("acgWallpaperZoom"))
        set(appSettingsStore.acgWallpaperBiasX, obj.float("acgWallpaperBiasX"))
        set(appSettingsStore.acgWallpaperBiasY, obj.float("acgWallpaperBiasY"))
        set(appSettingsStore.acgSidebarExpanded, obj.bool("acgSidebarExpanded"))
        set(appSettingsStore.pageScale, obj.float("pageScale"))
        set(appSettingsStore.singleNodeTest, obj.bool("singleNodeTest"))
        obj.int("healthCheckConcurrency")?.let { concurrency ->
            set(
                appSettingsStore.healthCheckConcurrency,
                concurrency.takeIf { it in SUPPORTED_HEALTH_CHECK_CONCURRENCY } ?: DEFAULT_HEALTH_CHECK_CONCURRENCY,
            )
        }
        set(appSettingsStore.screenshotProtectionEnabled, obj.bool("screenshotProtectionEnabled"))
        set(appSettingsStore.biometricUnlockEnabled, obj.bool("biometricUnlockEnabled"))
        set(appSettingsStore.customUserAgent, obj.string("customUserAgent"))
    }

    private fun exportFeatureSettings(): JsonObject = buildJsonObject {
        put("exitUiWhenBackground", appSettingsStore.exitUiWhenBackground.value)
    }

    private fun BackupRestorePlan.importFeatureSettings(obj: JsonObject) {
        set(appSettingsStore.exitUiWhenBackground, obj.bool("exitUiWhenBackground"))
    }

    private fun exportNetworkSettings(): JsonObject = buildJsonObject {
        put("proxyMode", networkSettingsStore.proxyMode.value.name)
        put("bypassPrivateNetwork", networkSettingsStore.bypassPrivateNetwork.value)
        put("dnsHijack", networkSettingsStore.dnsHijack.value)
        put("antiPollutionDns", networkSettingsStore.antiPollutionDns.value)
        put("overseasDns", networkSettingsStore.overseasDns.value)
        put("allowBypass", networkSettingsStore.allowBypass.value)
        put("enableIPv6", networkSettingsStore.enableIPv6.value)
        put("systemProxy", networkSettingsStore.systemProxy.value)
        put("tunStack", networkSettingsStore.tunStack.value.name)
        put("tunRouteExcludeAddress", networkSettingsStore.tunRouteExcludeAddress.value.toStringJsonArray())
        put("rootTunIfName", networkSettingsStore.rootTunIfName.value)
        put("rootTunMtu", networkSettingsStore.rootTunMtu.value)
        put("rootTunAutoRoute", networkSettingsStore.rootTunAutoRoute.value)
        put("rootTunStrictRoute", networkSettingsStore.rootTunStrictRoute.value)
        put("rootTunAutoRedirect", networkSettingsStore.rootTunAutoRedirect.value)
        put("rootTunIncludeAndroidUser", networkSettingsStore.rootTunIncludeAndroidUser.value.toIntJsonArray())
        put("rootTunRouteExcludeAddress", networkSettingsStore.rootTunRouteExcludeAddress.value.toStringJsonArray())
        put("rootTunDnsMode", networkSettingsStore.rootTunDnsMode.value.name)
        put("rootTunFakeIpRange", networkSettingsStore.rootTunFakeIpRange.value)
        put("rootTunFakeIpRange6", networkSettingsStore.rootTunFakeIpRange6.value)
        put("accessControlMode", networkSettingsStore.accessControlMode.value.name)
        put("accessControlPackages", networkSettingsStore.accessControlPackages.value.sorted().toStringJsonArray())
    }

    private fun BackupRestorePlan.importNetworkSettings(obj: JsonObject) {
        set(networkSettingsStore.proxyMode, obj.enumValue<ProxyMode>("proxyMode"))
        set(networkSettingsStore.bypassPrivateNetwork, obj.bool("bypassPrivateNetwork"))
        set(networkSettingsStore.dnsHijack, obj.bool("dnsHijack"))
        val antiPollutionDns = obj.bool("antiPollutionDns")
        val overseasDns = obj.bool("overseasDns")
        if (antiPollutionDns != null || overseasDns != null) {
            fun currentPreset() = DnsPresetMode.fromFlags(
                networkSettingsStore.antiPollutionDns.value,
                networkSettingsStore.overseasDns.value,
            )
            change(currentPreset(), DnsPresetMode.fromFlags(antiPollutionDns == true, overseasDns == true)) {
                networkSettingsStore.selectDnsPreset(it)
                check(currentPreset() == it) { "Unable to restore DNS preset" }
            }
        }
        set(networkSettingsStore.allowBypass, obj.bool("allowBypass"))
        set(networkSettingsStore.enableIPv6, obj.bool("enableIPv6"))
        set(networkSettingsStore.systemProxy, obj.bool("systemProxy"))
        set(networkSettingsStore.tunStack, obj.enumValue<TunStack>("tunStack"))
        set(networkSettingsStore.tunRouteExcludeAddress, obj.stringList("tunRouteExcludeAddress"))
        set(networkSettingsStore.rootTunIfName, obj.string("rootTunIfName"))
        set(networkSettingsStore.rootTunMtu, obj.int("rootTunMtu"))
        val routing = networkSettingsStore.rootTunAutoRoute.value to networkSettingsStore.rootTunAutoRedirect.value
        val autoRoute = obj.bool("rootTunAutoRoute") ?: routing.first
        val autoRedirect = obj.bool("rootTunAutoRedirect") ?: routing.second
        change(routing, autoRoute to (autoRoute && autoRedirect)) { (route, redirect) ->
            networkSettingsStore.setRootTunRouting(route, redirect)
            check(networkSettingsStore.rootTunAutoRoute.value == route &&
                networkSettingsStore.rootTunAutoRedirect.value == redirect) { "Unable to restore Root TUN routing" }
        }
        set(networkSettingsStore.rootTunStrictRoute, obj.bool("rootTunStrictRoute"))
        set(networkSettingsStore.rootTunIncludeAndroidUser, obj.intList("rootTunIncludeAndroidUser"))
        set(networkSettingsStore.rootTunRouteExcludeAddress, obj.stringList("rootTunRouteExcludeAddress"))
        set(networkSettingsStore.rootTunDnsMode, obj.enumValue<RootTunDnsMode>("rootTunDnsMode"))
        set(networkSettingsStore.rootTunFakeIpRange, obj.string("rootTunFakeIpRange"))
        set(networkSettingsStore.rootTunFakeIpRange6, obj.string("rootTunFakeIpRange6"))
        set(networkSettingsStore.accessControlMode, obj.enumValue<AccessControlMode>("accessControlMode"))
        set(networkSettingsStore.accessControlPackages, obj.stringList("accessControlPackages")?.toSet())
    }

    private fun exportProfileLinks(): JsonObject = buildJsonObject {
        put("linkOpenMode", profileLinksStore.linkOpenMode.value.name)
        put("links", json.encodeToJsonElement(ListSerializer(ProfileLink.serializer()), profileLinksStore.links.value))
        put("defaultLinkId", profileLinksStore.defaultLinkId.value)
    }

    private fun BackupRestorePlan.importProfileLinks(obj: BackupProfileLinks) {
        set(profileLinksStore.linkOpenMode, obj.linkOpenMode)
        set(profileLinksStore.links, obj.links)
        set(profileLinksStore.defaultLinkId, obj.defaultLinkId)
    }

    private suspend fun exportOverrideConfigs(): JsonObject = buildJsonObject {
        put(
            "configs",
            json.encodeToJsonElement(
                ListSerializer(OverrideConfigBackupEntry.serializer()),
                overrideConfigStore.exportUserConfigBackup(),
            ),
        )
    }

    private fun exportProxyDisplaySettings(): JsonObject = buildJsonObject {
        put("sortMode", proxyDisplaySettingsStore.sortMode.value.name)
        put("displayMode", proxyDisplaySettingsStore.displayMode.value.name)
        put("proxyMode", proxyDisplaySettingsStore.proxyMode.value.name)
        put("ruleProfileUuid", proxyDisplaySettingsStore.ruleProfileUuid)
        put("globalProfileUuid", proxyDisplaySettingsStore.globalProfileUuid)
        put("directProfileUuid", proxyDisplaySettingsStore.directProfileUuid)
        put("sheetHeightFraction", proxyDisplaySettingsStore.sheetHeightFraction.value)
    }

    private fun BackupRestorePlan.importProxyDisplaySettings(obj: JsonObject) {
        set(proxyDisplaySettingsStore.sortMode, obj.enumValue<ProxySortMode>("sortMode"))
        set(proxyDisplaySettingsStore.displayMode, obj.enumValue<ProxyDisplayMode>("displayMode"))
        set(proxyDisplaySettingsStore.proxyMode, obj.enumValue<TunnelState.Mode>("proxyMode"))
        obj.string("ruleProfileUuid")?.let { value ->
            change(proxyDisplaySettingsStore.ruleProfileUuid, value) {
                proxyDisplaySettingsStore.ruleProfileUuid = it
                check(proxyDisplaySettingsStore.ruleProfileUuid == it)
            }
        }
        obj.string("globalProfileUuid")?.let { value ->
            change(proxyDisplaySettingsStore.globalProfileUuid, value) {
                proxyDisplaySettingsStore.globalProfileUuid = it
                check(proxyDisplaySettingsStore.globalProfileUuid == it)
            }
        }
        obj.string("directProfileUuid")?.let { value ->
            change(proxyDisplaySettingsStore.directProfileUuid, value) {
                proxyDisplaySettingsStore.directProfileUuid = it
                check(proxyDisplaySettingsStore.directProfileUuid == it)
            }
        }
        set(proxyDisplaySettingsStore.sheetHeightFraction, obj.float("sheetHeightFraction"))
    }

    private fun List<String>.toStringJsonArray(): JsonArray = JsonArray(map(::JsonPrimitive))
    private fun List<Int>.toIntJsonArray(): JsonArray = JsonArray(map(::JsonPrimitive))

    private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.let {
        require(it.isString) { "Invalid string for $key" }
        it.content
    }

    private inline fun <T> JsonObject.numberOrBoolean(key: String, read: (JsonPrimitive) -> T?): T? =
        this[key]?.jsonPrimitive?.let {
            require(!it.isString) { "Invalid value for $key" }
            requireNotNull(read(it)) { "Invalid value for $key" }
        }

    private fun JsonObject.bool(key: String) = numberOrBoolean(key) { it.booleanOrNull }
    private fun JsonObject.int(key: String) = numberOrBoolean(key) { it.intOrNull }
    private fun JsonObject.long(key: String) = numberOrBoolean(key) { it.longOrNull }
    private fun JsonObject.float(key: String) = numberOrBoolean(key) { it.floatOrNull?.takeIf(Float::isFinite) }

    private inline fun <reified T : Enum<T>> JsonObject.enumValue(key: String): T? =
        string(key)?.let { enumValueOf<T>(it) }

    private fun JsonObject.stringList(key: String) = this[key]?.jsonArray?.map {
        require(it.jsonPrimitive.isString) { "Invalid string in $key" }
        it.jsonPrimitive.content
    }

    private fun JsonObject.intList(key: String) = this[key]?.jsonArray?.map {
        require(!it.jsonPrimitive.isString) { "Invalid integer in $key" }
        requireNotNull(it.jsonPrimitive.intOrNull) { "Invalid integer in $key" }
    }
}

@Serializable
internal data class BackupProfileLinks(
    val linkOpenMode: LinkOpenMode? = null,
    val links: List<ProfileLink>? = null,
    val defaultLinkId: String? = null,
)

internal data class BackupStores(
    val app: JsonObject?,
    val feature: JsonObject?,
    val network: JsonObject?,
    val profileLinks: BackupProfileLinks?,
    val proxyDisplay: JsonObject?,
    val overrideConfigs: List<OverrideConfigBackupEntry>,
)

internal fun decodeBackupStores(stores: JsonObject, json: Json): BackupStores = BackupStores(
    app = stores["app"]?.jsonObject,
    feature = stores["feature"]?.jsonObject,
    network = stores["network"]?.jsonObject,
    profileLinks = stores["profileLinks"]?.jsonObject?.let { section ->
        val links = json.decodeFromJsonElement(BackupProfileLinks.serializer(), section)
        require("links" !in section || links.links != null) { "Invalid profile link list" }
        links
    },
    proxyDisplay = stores["proxyDisplay"]?.jsonObject,
    overrideConfigs = stores["overrideConfigs"]?.jsonObject?.let {
        json.decodeFromJsonElement(ListSerializer(OverrideConfigBackupEntry.serializer()), it.getValue("configs"))
    }.orEmpty(),
)
