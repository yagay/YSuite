# 独立插件工作区 / Independent plugins

YSuite 负责管理；YCommon 提供公共 SDK。这里的每个子目录都是独立 Gradle 工程、独立应用 ID、
独立 APK、独立版本及签名，不加入旧根工程 settings.gradle，也不编入 plugin-host。
手机端通过 Common manifest 自动发现已安装插件，不从此目录、固定配置名单或网络名单加载。
从这里创建的插件默认启用 YCommon 的 `[plugin] launcherIcons = true`：生成默认隐藏的桌面别名，
可从 YSuite 切换，或在插件内的 Common 设置恢复。不要另外声明一个 MAIN/LAUNCHER。
普通 YCommon 应用不启用此项就保持原有桌面入口；YSuite 仓库不再内置另一套图标协议。


## 创建及构建

需要 Python 3.11+、JDK 17、Gradle 9.4.1、Android API 37 / build-tools 36.0.0。
示例（名称和包名按项目自行选择）：

```sh
python3 tools/plugin_manager.py create yexample --name YExample --package com.yagay.yexample
python3 tools/plugin_manager.py create yhook --name YHook --package com.yagay.yhook --profile hook --scope com.example.target
python3 tools/plugin_manager.py list
python3 tools/plugin_manager.py check
# 将 YCommon checkout 到生成项目 plugin.json 的 common.commit，使用干净的独立工作树
python3 tools/plugin_manager.py prepare yexample --sdk-source ../YCommon
python3 tools/plugin_manager.py build yexample --sdk-repo ../YCommon/common-build/build/sdk-repository
```

六种模板：minimal、standard、hook（API 102 + DexKit）、automation、media、floating。
模板只提供接入、基础状态/语言/日志界面和依赖，业务功能及权限由插件自主实现。
Hook 模板为无行为入口，scope 必须明确指定，不注入 YSuite 或其他无关包。
每个插件可编辑自身 ycommon.toml 中的模块配置，彼此不限制调用。

## 原有 11 个插件按新项目接入

原有功能现在各自拥有 `plugins/<id>/settings.gradle`、独立 `:app`、
`plugin.json` 和标准 `ycommon.toml`，用 `com.yagay.ycommon.android` 生成
发现协议，直接打开原功能 Activity，不经过旧 `standalone/host` 转发器。
功能源码继续在原目录维护，同一份源码也可供旧版兼容构建，避免复制两套。
插件功能不依赖 YSuite 运行。迁移后的 APK 默认隐藏桌面图标；安装后从 YSuite → 插件打开，
在 YSuite → 设置 → 桌面图标管理中，勾选显示、取消勾选隐藏；同签名直接切换，签名不同需在插件内确认。
不需要 Root，也可在插件内 YCommon → 显示桌面图标恢复。只切换本插件的桌面入口，不停用 APK、
Hook 或管理器发现入口。仅保留原功能仍依赖的生命周期/能力桥接，
不把管理器、其他插件或旧壳编入新 APK。

所有迁移插件从同一 Common SDK 接入：语言和同步设置使用标准 Common 功能，
常规 View 页面使用 Common 窗口安全区，Compose 仍由现有单层 Scaffold 管内容边距。
YCommon 入口可打开应用语言或保存诊断 ZIP。ZIP 收集 Common 运行日志及已有的
Hook 状态证据；缺少证据不等同于失败。不主动收集其他应用文件、任意 root 日志、
剪贴板、通知正文、卡片数据，也不改权限或 Hook 作用域。YDiag 的用户发起的
历史会话报告等属于业务功能，继续保留。正式签名必须使用原插件自己的签名。

真机验收：插件独立打开；语言切换回到原页面生效；横屏、三键／手势导航和键盘
不遮挡且没有双重边距；手动导出一次，确认 ZIP 中记录了实际日志和证据覆盖情况。

## 独立版本与发布

```sh
python3 tools/plugin_manager.py version yexample 1.1.0 2
python3 tools/plugin_manager.py update-common yexample --version 0.13.1 --commit 8c6f570c6f3fa12c380453d54976eeab4e2b00c1
# 提交并推送 main 后再创建 tag
python3 tools/plugin_manager.py tag yexample
git push origin plugin/yexample/v1.1.0
```

默认 SDK pin 只在创建时复制，不会自动更新已经存在的插件。
为每个插件创建 GitHub environment `plugin-<id>`，配置独立的
`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。
保持原有应用签名，勿将密钥写入 Git。缺失签名时发布失败，不使用 debug 签名替代。
独立 release tag 为 `plugin/<id>/vX.Y.Z`，不设为整个仓库的 latest；YSuite 仅比较该插件
声明的 tag 命名空间。旧外部独立仓库仍可使用原版本标签规则。
兼容性无法验证时显示未知，不自动安装。超过 300 条 release 扫描窗口时报告检查不可用。
CI 自动发现 plugin.json，按目录变更生成独立矩阵；模板/工具变更触发所有插件和测试模板。
管理器 CI 只响应管理器相关文件。测试模板只在 CI 临时生成，不进入仓库或正式发布。

## 导入已有仓库

```sh
python3 tools/plugin_manager.py import yexample yagay/Example main
python3 tools/plugin_manager.py import yexample yagay/Example main --execute
```

默认预览，显式执行使用 git subtree 保留来源历史。不会删除原仓库、修改其分支或强制改造业务。
导入后按原应用 Gradle/签名及 YCommon 接入实际情况迁移至独立工程规范，确认后再添加 plugin.json；
没有描述文件的导入工程不会参加统一 CI，仍可通过原构建系统独立维护。已有旧版 YSuite apps/libs
保留供手动构建和后续迁移，不会自动装入新管理器。

## Fork 跟随上游

使用 [上游跟踪与同步工具](../upstreams/README.md) 为每个导入插件配置独立 upstream，
支持自动识别 GitHub Fork 来源、定时同步、差异检查、冲突保护、独立编译及 PR。

新建原生插件默认继承 YCommon `YSafeActivity`，状态栏、按键/手势导航、刘海、横屏和键盘安全区由 Common 管理。不要重复添加系统栏 padding；沉浸式界面可以自行选择 inset owner。
