# Suite 独立插件重接入
从清理后的 test 起步，不恢复旧的 managed-page 设置摘要、权限试验或开关包。

## 约定
- 独立 APK 包含自己的原业务和 UI，安装、升级、卸载不改变 Suite 的 APK；Suite 不加载插件 DEX。
- 使用 YCommon 的安装发现；需要内嵌的插件另声明应用级 `com.yagay.ysuite.EMBEDDED_PLUGIN_V1=true` 与唯一真实 Activity 的同名动作。普通的老插件仍按原协议打开。
- Suite 只在 Android/OEM 支持跨应用嵌入、双方应用同签名、目标 Activity 明确允许当前 Suite 证书时打开。内嵌插件拒绝普通外部打开；签名或设备不支持时不给独立 App 回退。系统可能短暂显示空页面；不保证不支持设备的外观。
- 管理 Root/LSPosed 意味着 Suite 自己以系统允许的权限执行类型化、明确授权的操作，不是向插件发放 Root、伪造 Android 授权或允许任意命令。不同 Android UID 的权限不因页面嵌入而合并。
- 迁移验收：原界面和业务逐个可操作、重开可保存、回退留在 Suite、卸载只影响相应插件、权限请求可解释且由授权主体执行。只有入口或编译成功不算完整。

## 当前可验证项
YFiles 预览为单独 APK，复用原文件、传输、工具、设置界面和非 Root 文件引擎。以新的预览包名安装，和原 APK 不互相覆盖。授权目录还是 Android SAF 直接授予 YFiles 预览 UID；这项不代表 Suite 已代理目录授权。Root、LSPosed、广泛存储授权和跨应用自动化入口未接入，不计完整迁移。YDownload 预览也以独立 APK 接入，复用原下载工作台、队列、设置和本地引擎；外部浏览器捕获入口与通知授权未接入。其余九个插件不显示为已接入。

先安装同一 CI 批次的三个 APK，确认 Suite 的插件列表发现 YFiles；在 Suite 内检查四个页面、返回/旋转、系统选目录、文件复制、偏好持久化。YDownload 另用一个正常的 HTTPS 文件测试任务入队、暂停和恢复；检查其他插件可单独卸载。签名不同、没有主机、ROM 不支持或关闭嵌入时，均不应显示原工作区。使用临时构建签名，后续各批次不默认覆盖安装。

参考：[Android 可信跨应用嵌入](https://developer.android.com/develop/ui/views/layout/activity-embedding#cross-app-embedding)。
