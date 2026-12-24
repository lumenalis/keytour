package io.github.cherycontrol.jetourble

/**
 * 0x0e（A 认证被车端拒绝）时自动重拉离线钥匙的扩展点。
 *
 * `jetour-ble` 模块不依赖官方 SDK；由 app 层在启动时注册 [handler]：
 * 用当前已登录的本人账号调用官方 `getPullOfflineVk`，在本地派生并与本机材料比较，有变化才覆盖保存。
 * 未注册（如未接入官方账号）或拉取失败时，上层只提示并按常规重连。
 */
object OfflineKeyRefresh {
    data class Result(
        val ok: Boolean,
        val changed: Boolean,
        val keyId: String = "",
        val message: String = ""
    )

    fun interface Handler {
        /**
         * 拉取 [vin] 对应的本车离线钥匙并完成本地派生/保存。可在任意工作线程调用，可抛异常。
         * [Result.changed] 表示与重拉前本机保存的材料相比是否有变化。
         */
        fun pull(vin: String): Result
    }

    @Volatile
    var handler: Handler? = null
}
