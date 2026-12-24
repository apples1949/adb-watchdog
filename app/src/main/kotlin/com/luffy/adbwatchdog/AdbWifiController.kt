package com.luffy.adbwatchdog

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.delay

object AdbWifiController {
    private const val TAG = "AdbWatchdog"
    const val KEY_ADB_WIFI = "adb_wifi_enabled"
    private const val SECURE_SETTINGS_PERM = "android.permission.WRITE_SECURE_SETTINGS"

    fun isEnabled(ctx: Context): Boolean =
        Settings.Global.getInt(ctx.contentResolver, KEY_ADB_WIFI, 0) == 1

    fun hasSecureSettingsPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(SECURE_SETTINGS_PERM) == PackageManager.PERMISSION_GRANTED

    /**
     * True when the phone currently has a Wi-Fi network as its active network.
     * Wireless debugging is bound to Wi-Fi; recovering while no Wi-Fi is
     * connected is pointless (the toggle would be forced on without a network
     * to serve), so callers should pause instead.
     *
     * Never throws: if anything goes wrong (missing permission on exotic ROMs,
     * etc.) we report "no Wi-Fi" so the watchdog pauses instead of crashing.
     */
    fun isWifiConnected(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false)

    /**
     * Try to enable wireless ADB. Returns the strategy that succeeded, or null if all failed.
     *
     * Android 17 / adb Wi-Fi 2.0: `adb_wifi_enabled=1` alone no longer means wireless
     * debugging is usable — the system must also bind the adbd TLS listener and assign a
     * port (dumpsys adb → adb_wifi.tls_port). Writing the flag and stopping when the flag
     * reads 1 can leave a half-started state (toggle ON, IP shown without port, cannot
     * connect). So after writing we verify the mDNS advertisement; if the flag is ON but no
     * endpoint is advertised we toggle 0 → 1 to make the system run the full sequence
     * (same effect as the user turning wireless debugging off and on again).
     */
    suspend fun recover(ctx: Context): Strategy? {
        if (!isWifiConnected(ctx)) return Strategy.PausedNoWifi

        if (isEnabled(ctx)) {
            when (EndpointProbe.probe(ctx, 2500)) {
                is EndpointProbe.Result.Found -> return Strategy.AlreadyOn
                // 探针不可用时退回旧逻辑：相信 flag（避免误触发 0→1 断掉现有连接）
                EndpointProbe.Result.Unknown -> return Strategy.AlreadyOn
                EndpointProbe.Result.NotFound ->
                    Log.w(TAG, "Flag is ON but no ADB TLS endpoint advertised — half-started state")
            }
        }

        if (hasSecureSettingsPermission(ctx)) {
            repeat(2) { round ->
                // 半启动：先把开关写回 0，让系统停干净，再写 1 重新走一遍完整流程
                if (isEnabled(ctx)) {
                    Log.i(TAG, "Reset half-started wireless debugging (round ${round + 1})")
                    runCatching { Settings.Global.putInt(ctx.contentResolver, KEY_ADB_WIFI, 0) }
                    delay(1200)
                }
                val ok = runCatching {
                    Settings.Global.putInt(ctx.contentResolver, KEY_ADB_WIFI, 1)
                }.isSuccess
                if (ok) {
                    when (EndpointProbe.probe(ctx, 5000)) {
                        is EndpointProbe.Result.Found -> return Strategy.SecureSettings
                        EndpointProbe.Result.Unknown -> {
                            // 探测不可用（个别 ROM 限制 NSD）：退回"只看 flag"的旧判定
                            Log.w(TAG, "Endpoint probe unavailable — trusting flag state")
                            if (isEnabled(ctx)) return Strategy.SecureSettings
                        }
                        EndpointProbe.Result.NotFound ->
                            Log.w(TAG, "Round ${round + 1}: flag written but no TLS endpoint advertised yet")
                    }
                } else {
                    Log.w(TAG, "Secure settings write threw")
                }
                delay(800)
            }
        } else {
            Log.w(TAG, "WRITE_SECURE_SETTINGS not granted; using UI fallback.")
        }

        // 无障碍兜底：只在「flag 起不来」且无障碍服务已绑定时尝试
        // （flag 已为 1 时去点开关反而会把它关掉；未绑定则广播没人接）
        if (!isEnabled(ctx) && WatchdogAccessibilityService.isBound()) {
            ctx.sendBroadcast(Intent(ACTION_RECOVER).setPackage(ctx.packageName))
            var waited = 0
            while (waited < 12_000) {
                delay(200)
                waited += 200
                if (isEnabled(ctx)) return Strategy.Accessibility
            }
        } else {
            Log.i(TAG, "Accessibility fallback skipped (flag=${isEnabled(ctx)}, bound=${WatchdogAccessibilityService.isBound()})")
        }

        return null
    }

    enum class Strategy { AlreadyOn, SecureSettings, Accessibility, PausedNoWifi }

    const val ACTION_RECOVER = "com.luffy.adbwatchdog.RECOVER"
}
