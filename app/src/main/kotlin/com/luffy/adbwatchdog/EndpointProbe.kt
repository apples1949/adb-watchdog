package com.luffy.adbwatchdog

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.coroutines.resume

/**
 * 用 mDNS 确认「本机真的在广播 _adb-tls-connect._tcp 并带端口」。
 *
 * Android 17（adb Wi-Fi 2.0）起，adb_wifi_enabled=1 只代表开关；系统还要完成可信网络
 * 校验并让 adbd 分配 TLS 端口（dumpsys adb: adb_wifi.tls_port）。端口没分配时系统页面
 * 只显示 IP 不显示端口，adb 也连不上——这就是「半启动」状态。看门狗用这个探针区分
 * 「真的起来了」和「只有 flag」。
 */
object EndpointProbe {

    sealed class Result {
        data class Found(val endpoint: String) : Result()
        object NotFound : Result()
        object Unknown : Result()
    }

    private const val SERVICE_TYPE = "_adb-tls-connect._tcp."

    /**
     * @return Found(ip:port) — 本机无线调试已真正在监听；
     *         NotFound — 探测正常但没有发现本机的带端口服务（半启动 / 未启动）；
     *         Unknown — 探测本身不可用（NSD 初始化/启动失败），调用方不应据此误判。
     */
    suspend fun probe(ctx: Context, timeoutMs: Long = 3000): Result {
        var failedToStart = false
        val found = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<String?> { cont ->
                val nm = try {
                    ctx.applicationContext.getSystemService(NsdManager::class.java)
                } catch (t: Throwable) {
                    null
                }
                if (nm == null) {
                    failedToStart = true
                    cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                val local = localAddresses()
                var done = false
                lateinit var listener: NsdManager.DiscoveryListener
                fun finish(result: String?) {
                    if (done) return
                    done = true
                    runCatching { nm.stopServiceDiscovery(listener) }
                    if (cont.isActive) cont.resume(result)
                }
                listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String?) {}

                    override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                        if (serviceInfo == null || done) return
                        try {
                            nm.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                                override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {}

                                override fun onServiceResolved(info: NsdServiceInfo?) {
                                    if (info == null || done) return
                                    val host = info.hostAddresses.firstOrNull()?.hostAddress
                                    val port = info.port
                                    if (host != null && host.isNotBlank() && port > 0 && host in local) {
                                        finish("$host:$port")
                                    }
                                }
                            })
                        } catch (t: Throwable) {
                            // resolve 失败不影响继续等待其它结果或超时
                        }
                    }

                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
                    override fun onDiscoveryStopped(serviceType: String?) {}

                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                        failedToStart = true
                        finish(null)
                    }

                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
                }
                cont.invokeOnCancellation {
                    done = true
                    runCatching { nm.stopServiceDiscovery(listener) }
                }
                try {
                    nm.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
                } catch (t: Throwable) {
                    failedToStart = true
                    finish(null)
                }
            }
        }
        return when {
            found != null -> Result.Found(found)
            failedToStart -> Result.Unknown
            else -> Result.NotFound
        }
    }

    /** 本机 IPv4 地址，用来把别的设备的 adb 广播过滤掉。 */
    private fun localAddresses(): Set<String> = runCatching {
        val out = mutableSetOf<String>()
        val en = NetworkInterface.getNetworkInterfaces() ?: return@runCatching out
        for (nif in en) {
            for (addr in nif.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    addr.hostAddress?.let { out.add(it) }
                }
            }
        }
        out
    }.getOrDefault(emptySet())
}
