package com.yagay.ysuite.extension.yparam

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.yagay.suite.api.extensions.SuiteExtensionProtocol as Protocol
import com.yagay.suite.api.extensions.YParamExtensionContract as Contract

/** Independent form definition. The host's typed adapter changes actual LSPosed configuration. */
class YParamExtensionService : Service() {
    private val endpoint by lazy {
        Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what != Protocol.PAGE_REQUEST || !isSuiteCaller(message.sendingUid)) return@Handler true
            val nonce = message.data.getString(Protocol.KEY_NONCE)
            if (nonce.isNullOrBlank() || nonce.length > 64) return@Handler true
            val zh = message.data.getString(Contract.KEY_LOCALE).orEmpty().startsWith("zh")
            val fields = arrayListOf<String>()
            fun field(key: String, en: String, cn: String, hint: String = "") {
                fields.add(key); fields.add(if (zh) cn else en); fields.add(hint)
            }
            field("densityDpi", "Density DPI", "显示 DPI", "72–1000")
            field("widthPixels", "Width in pixels", "屏幕宽度（像素）", "100–16384")
            field("heightPixels", "Height in pixels", "屏幕高度（像素）", "100–16384")
            field("smallestWidthDp", "Smallest width dp", "最小宽度 dp")
            field("screenWidthDp", "Screen width dp", "屏幕宽度 dp")
            field("screenHeightDp", "Screen height dp", "屏幕高度 dp")
            field("fontScale", "Font scale", "字体缩放", "0.1–10")
            field("xdpi", "Horizontal DPI", "水平 DPI")
            field("ydpi", "Vertical DPI", "垂直 DPI")
            field("refreshRate", "Refresh rate", "刷新率")
            field("localeTag", "Locale", "语言", "en-GB / zh-CN")
            field("timeZoneId", "Time zone", "时区", "Europe/London")
            field("nightMode", "Night mode", "深色模式", "light / dark")
            field("orientation", "Orientation", "屏幕方向", "portrait / landscape / sensor / locked")
            field("userAgent", "User agent", "浏览器标识")
            field("allowScreenshots", "Screenshot setting", "截图设置", "true / false")
            field("keepScreenOn", "Keep screen on", "保持亮屏", "true / false")
            field("locationMode", "Location mode", "位置模式", "fixed / random")
            field("latitude", "Latitude", "纬度", "-90–90")
            field("longitude", "Longitude", "经度", "-180–180")
            field("altitude", "Altitude", "海拔")
            field("accuracy", "Accuracy", "精度")
            field("speed", "Speed", "速度")
            field("bearing", "Bearing", "方向", "0–360")
            field("randomRadiusMeters", "Random radius (m)", "随机半径（米）")
            field("locationUpdateIntervalMs", "Update interval (ms)", "更新间隔（毫秒）")
            val response = Message.obtain(null, Protocol.PAGE_RESPONSE).apply {
                data = Bundle().apply {
                    putString(Protocol.KEY_NONCE, nonce)
                    putString(Protocol.KEY_TITLE, "YParam")
                    putString(Protocol.KEY_BODY, if (zh) "选择应用并修改参数。权限及 Hook 均由 Suite 执行。" else "Select an app and edit its parameters. Suite owns permissions and Hooks.")
                    putString(Protocol.KEY_ACTION, Contract.ACTION)
                    putStringArrayList(Contract.KEY_FIELDS, fields)
                }
            }
            runCatching { message.replyTo?.send(response) }
            true
        })
    }
    override fun onBind(intent: Intent?): IBinder? = if (intent?.action == Protocol.ACTION) endpoint.binder else null
    private fun isSuiteCaller(uid: Int): Boolean =
        uid >= 0 && packageManager.getPackagesForUid(uid).orEmpty().contains("com.yagay.YSuite") &&
            packageManager.checkSignatures(packageName, "com.yagay.YSuite") == PackageManager.SIGNATURE_MATCH
}
