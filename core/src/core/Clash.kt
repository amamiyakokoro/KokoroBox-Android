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

package com.amamiyakokoro.box.core

import com.amamiyakokoro.box.core.bridge.*
import com.amamiyakokoro.box.core.model.*
import com.amamiyakokoro.box.core.util.parseInetSocketAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import timber.log.Timber
import java.io.File
import java.net.InetSocketAddress

object Clash {
    private const val TRAFFIC_NOW_QUERY_CACHE_MILLIS = 500L
    private const val TRAFFIC_TOTAL_QUERY_CACHE_MILLIS = 1_000L
    private const val CONNECTION_QUERY_CACHE_MILLIS = 500L

    private val RootTunConfigJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val ConnectionJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        // Mihomo returns `connections: null` while no connection list is available.
        // Treat that value as absent so ConnectionSnapshot's empty-list default is used.
        coerceInputValues = true
    }
    private val trafficNowCache = TimedQueryCache<Long>()
    private val trafficTotalCache = TimedQueryCache<Long>()
    private val connectionsCache = TimedQueryCache<ConnectionSnapshot>()

    fun compilePreview(request: CompileRequest): CompileResult {
        val payload = Bridge.nativeCompilePreview(Json.encodeToString(CompileRequest.serializer(), request))
        return Json.decodeFromString(CompileResult.serializer(), payload)
    }

    fun compileToFile(request: CompileRequest): CompileResult {
        val payload = Bridge.nativeCompileToFile(Json.encodeToString(CompileRequest.serializer(), request))
        return Json.decodeFromString(CompileResult.serializer(), payload)
    }

    fun validateGeoFile(path: File, type: GeoFileType): GeoValidationResult {
        return runCatching {
            Json.decodeFromString(
                GeoValidationResult.serializer(),
                Bridge.nativeValidateGeoFile(path.absolutePath, type.name),
            )
        }.getOrElse { error ->
            GeoValidationResult(valid = false, message = error.message)
        }
    }

    fun reset() {
        clearRuntimeQueryCache()
        Bridge.nativeReset()
    }

    fun forceGc() {
        Bridge.nativeForceGc()
    }

    fun suspendCore(suspended: Boolean) {
        Bridge.nativeSuspend(suspended)
    }

    fun queryTunnelState(): TunnelState {
        val json = Bridge.nativeQueryTunnelState()
        return Json.decodeFromString(TunnelState.serializer(), json)
    }

    fun setTunnelMode(mode: TunnelState.Mode): Boolean {
        return Bridge.nativeSetTunnelMode(mode.serialName)
    }

    fun queryTrafficNow(): Traffic {
        return trafficNowCache.getOrQuery(TRAFFIC_NOW_QUERY_CACHE_MILLIS) {
            Bridge.nativeQueryTrafficNow()
        }
    }

    fun queryTrafficTotal(): Traffic {
        return trafficTotalCache.getOrQuery(TRAFFIC_TOTAL_QUERY_CACHE_MILLIS) {
            Bridge.nativeQueryTrafficTotal()
        }
    }

    fun queryConnectionCount(): Int = Bridge.nativeQueryConnectionCount().coerceAtLeast(0)

    fun queryConnections(): ConnectionSnapshot {
        return connectionsCache.getOrQuery(CONNECTION_QUERY_CACHE_MILLIS) {
            decodeConnectionSnapshot(Bridge.nativeQueryConnections())
        }
    }

    internal fun decodeConnectionSnapshot(payload: String): ConnectionSnapshot =
        ConnectionJson.decodeFromString(ConnectionSnapshot.serializer(), payload)

    fun closeConnection(id: String): Boolean {
        return Bridge.nativeCloseConnection(id).also { closed ->
            if (closed) connectionsCache.clear()
        }
    }

    fun closeAllConnections() {
        Bridge.nativeCloseAllConnections()
        connectionsCache.clear()
    }

    private fun clearRuntimeQueryCache() {
        trafficNowCache.clear()
        trafficTotalCache.clear()
        connectionsCache.clear()
    }

    fun notifyDnsChanged(dns: List<String>) {
        Bridge.nativeNotifyDnsChanged(dns.toSet().joinToString(separator = ","))
    }

    fun notifyTimeZoneChanged(name: String, offset: Int) {
        Bridge.nativeNotifyTimeZoneChanged(name, offset)
    }

    fun startTun(
        fd: Int,
        stack: String,
        gateway: String,
        portal: String,
        dns: String,
        markSocket: (Int) -> Boolean,
        querySocketOwner: (protocol: Int, source: InetSocketAddress, target: InetSocketAddress) -> String,
    ) {
        val failure = Bridge.nativeStartTunWithError(
            fd, stack, gateway, portal, dns,
            object : TunInterface {
                override fun markSocket(fd: Int) {
                    markSocket(fd)
                }

                override fun querySocketOwner(protocol: Int, source: String, target: String): String {
                    return querySocketOwner(
                        protocol,
                        parseInetSocketAddress(source),
                        parseInetSocketAddress(target),
                    )
                }
            },
        )
        check(failure == null) { "Failed to start VPN TUN: $failure" }
    }

    fun stopTun() {
        Bridge.nativeStopTun()
    }

    fun startRootTun(config: RootTunConfig): String? {
        return Bridge.nativeStartRootTun(
            RootTunConfigJson.encodeToString(RootTunConfig.serializer(), config),
        )
    }

    fun stopRootTun() {
        Bridge.nativeStopRootTun()
    }

    fun startHttp(listenAt: String): String? {
        return Bridge.nativeStartHttp(listenAt)
    }

    fun stopHttp() {
        Bridge.nativeStopHttp()
    }

    fun queryGroupNames(excludeNotSelectable: Boolean): List<String> {
        val names = Json.decodeFromString(
            JsonArray.serializer(),
            Bridge.nativeQueryGroupNames(excludeNotSelectable),
        )

        return names.map {
            require(it.jsonPrimitive.isString)
            it.jsonPrimitive.content
        }
    }

    fun inspectCompiledConfig(yamlText: String): ConfigurationOverride? {
        val configJson = Bridge.nativeInspectCompiledConfig(yamlText) ?: return null
        return runCatching {
            Json.decodeFromString(ConfigurationOverride.serializer(), configJson)
        }.getOrElse { error ->
            Timber.w(error, "Failed to inspect override result")
            null
        }
    }

    fun inspectCompiledConfigElement(yamlText: String): JsonObject? {
        val configJson = Bridge.nativeInspectCompiledConfig(yamlText) ?: return null
        return runCatching {
            Json.decodeFromString(JsonObject.serializer(), configJson)
        }.getOrElse { error ->
            Timber.w(error, "Failed to inspect compiled config element")
            null
        }
    }

    fun inspectCompiledGroups(yamlText: String, profileDir: File, excludeNotSelectable: Boolean): List<ProxyGroup> {
        val groupsJson = Bridge.nativeInspectCompiledGroups(
            yamlText,
            profileDir.absolutePath,
            excludeNotSelectable,
        ) ?: return emptyList()
        val groups = runCatching {
            Json.decodeFromString(JsonArray.serializer(), groupsJson)
        }.getOrElse {
            return emptyList()
        }
        return List(groups.size) {
            runCatching {
                Json.decodeFromJsonElement(ProxyGroup.serializer(), groups[it])
            }.getOrDefault(ProxyGroup(type = Proxy.Type.Unknown, proxies = emptyList(), now = ""))
        }
    }

    fun queryGroup(name: String, sort: ProxySort): ProxyGroup {
        return Bridge.nativeQueryGroup(name, sort.name)
            ?.let { Json.decodeFromString(ProxyGroup.serializer(), it) }
            ?: ProxyGroup(name = name, type = Proxy.Type.Unknown, proxies = emptyList(), now = "")
    }

    fun healthCheck(name: String): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeHealthCheck(this, name)
        }
    }

    fun healthCheckProxy(proxyName: String): CompletableDeferred<String> {
        return CompletableDeferred<String>().apply {
            Bridge.nativeHealthCheckProxy(this, proxyName)
        }
    }

    suspend fun diagnoseConnection(host: String, proxyName: String): ConnectionDiagnostic {
        val payload = CompletableDeferred<String>().apply {
            Bridge.nativeDiagnoseConnection(this, host, proxyName)
        }.await()
        return Json.decodeFromString(ConnectionDiagnostic.serializer(), payload)
    }

    fun healthCheckAll() {
        Bridge.nativeHealthCheckAll()
    }

    fun patchSelector(selector: String, name: String): Boolean {
        return Bridge.nativePatchSelector(selector, name)
    }

    fun fetchAndValid(
        path: File,
        url: String,
        force: Boolean,
        downloadProviders: Boolean = true,
        reportStatus: (FetchStatus) -> Unit,
    ): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeFetchAndValid(
                object : FetchCallback {
                    override fun report(statusJson: String) {
                        reportStatus(
                            Json.decodeFromString(
                                FetchStatus.serializer(),
                                statusJson,
                            ),
                        )
                    }

                    override fun complete(error: String?) {
                        if (error != null)
                            completeExceptionally(ClashException(error))
                        else
                            complete(Unit)
                    }
                },
                path.absolutePath,
                url,
                force,
                downloadProviders,
            )
        }
    }

    fun load(path: File): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeLoad(this, path.absolutePath)
        }
    }

    fun loadCompiledConfig(path: File): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeLoadCompiledConfig(this, path.absolutePath)
        }
    }

    fun queryProviders(): List<Provider> {
        val providers =
            Json.decodeFromString(JsonArray.serializer(), Bridge.nativeQueryProviders())

        return List(providers.size) {
            Json.decodeFromJsonElement(Provider.serializer(), providers[it])
        }
    }

    fun updateProvider(type: Provider.Type, name: String): CompletableDeferred<Unit> {
        return CompletableDeferred<Unit>().apply {
            Bridge.nativeUpdateProvider(this, type.toString(), name)
        }
    }

    fun queryConfiguration(): UiConfiguration {
        return Json.decodeFromString(
            UiConfiguration.serializer(),
            Bridge.nativeQueryConfiguration(),
        )
    }

    fun subscribeLogcat(): ReceiveChannel<LogMessage> {
        return Channel<LogMessage>(32).apply {
            Bridge.nativeSubscribeLogcat(
                object : LogcatInterface {
                    override fun received(jsonPayload: String) {
                        trySend(Json.decodeFromString(LogMessage.serializer(), jsonPayload))
                    }
                },
            )
        }
    }

    private val TunnelState.Mode.serialName: String
        get() = when (this) {
            TunnelState.Mode.Direct -> "direct"
            TunnelState.Mode.Global -> "global"
            TunnelState.Mode.Rule -> "rule"
            TunnelState.Mode.Script -> "script"
        }

    fun setCustomUserAgent(userAgent: String) {
        Bridge.nativeSetCustomUserAgent(userAgent)
    }

    fun setAgeSecretKey(key: String?) {
        Bridge.nativeSetAgeSecretKey(key?.trim()?.takeIf { it.isNotEmpty() })
    }

    fun genX25519KeyPair(): AgeKeyPair? =
        Bridge.nativeGenX25519KeyPair()?.let { Json.decodeFromString(AgeKeyPair.serializer(), it) }

    fun genHybridKeyPair(): AgeKeyPair? =
        Bridge.nativeGenHybridKeyPair()?.let { Json.decodeFromString(AgeKeyPair.serializer(), it) }

    fun verifySecretKeys(secretKeys: String): Boolean =
        Bridge.nativeVerifySecretKeys(secretKeys.trim())

    fun toPublicKeys(secretKeys: String): List<String>? =
        Bridge.nativeToPublicKeys(secretKeys.trim())?.let {
            Json.decodeFromString(ListSerializer(String.serializer()), it)
        }

    fun verifyPublicKeys(publicKeys: String): Boolean =
        Bridge.nativeVerifyPublicKeys(publicKeys.trim())
}
