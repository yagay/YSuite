# 独立插件上游跟踪

每个已导入的 Fork 单独拥有 `upstreams/<plugin-id>.json`。配置放在导入子树之外，
避免被上游覆盖；没有中央插件名单，也不影响 YCommon 接入。
未配置上游的原创插件不参加同步。

## 首次导入或关联

```sh
# 仅查看 Fork 的直接上游和默认分支
python3 tools/upstream_manager.py discover yagay/Example
# 导入自己的 Fork，保留完整 Git 历史，并自动识别 GitHub parent
python3 tools/plugin_manager.py import yexample yagay/Example main --execute --track-upstream
# 已经导入的 Fork：单独关联上游（不需要再次导入）
python3 tools/upstream_manager.py track yexample yagay/Example
# 或手动指定上游
python3 tools/upstream_manager.py track yexample yagay/Example --repository upstream-owner/Example --branch main
git add upstreams/yexample.json
git commit -m "Track yexample upstream"
```

导入使用 Git subtree 等价的 Git plumbing，保留两个父提交和标准 subtree provenance，不依赖
可选的 git-subtree 命令。不接受无共享历史或 squash 导入作为自动同步基线。
若网络/自动发现失败，导入内容仍保留，可单独重新运行 track。
自动发现默认使用 GitHub 公开 API；私有上游需要可用的本地 Git 凭据和手动指定仓库，
托管自动同步默认面向公开上游。

## 日常维护

```sh
python3 tools/upstream_manager.py list
python3 tools/upstream_manager.py status
python3 tools/upstream_manager.py status yexample
python3 tools/upstream_manager.py sync yexample            # 仅预览
python3 tools/upstream_manager.py sync yexample --execute  # 创建独立候选分支
python3 tools/upstream_manager.py sync-all --execute
python3 tools/upstream_manager.py log yexample
python3 tools/upstream_manager.py configure yexample --interval-hours 12 --enabled true
python3 tools/upstream_manager.py configure yexample --enabled false
python3 tools/upstream_manager.py switch yexample upstream-owner/Example stable
python3 tools/upstream_manager.py rollback yexample FULL_SYNC_COMMIT_SHA
```

- 同步使用该插件自己的上游基线做精确三方合并，即使多个插件源于同一上游也不会串改。
- 本地功能与上游无冲突时正常合并；冲突会中止并输出路径，不使用 ours/theirs 强行覆盖。
- 不直接修改 main、其他插件或当前工作区。结果在 `upstream-sync/<id>` 分支，审阅后合并。
- 上游重写历史 / 切换到非后继分支会中止；需手动核对基线，禁止自动丢失修改。
- rollback 形成独立 `upstream-rollback/<id>` 分支，恢复上一次同步差异，保留无冲突的后续本地修改。
  有更新的同步时按倒序处理；有冲突时不自动覆盖。
- GitHub PR 必须使用 **Create a merge commit**（不可 squash/rebase），否则上游对象可能不再是
  main 的祖先，之后的同步安全检查将拒绝执行。合并后可删除候选分支，未删除则只允许快进更新。
- 定时工作流每小时检查是否到达每个插件独立的间隔（1–168 小时，UTC 小时对齐）；GitHub
  调度可能延迟或跳过，亦支持手动触发单个插件/全部启用插件。暂停的插件仅可手动指定。
- 有更新才创建候选；已接入的插件先独立编译 ARM64 Debug 并检查 APK。未接入的导入工程只做
  Git 合并及历史完整性检查，PR 会标识未验证编译。编译失败不会推送候选分支。
- 同步和构建在只读权限的任务中执行；写权限任务只导入已验证的 Git bundle、推送分支、创建 PR，
  不 checkout 或执行上游源码，不持有发布密钥。不自动合并、不自动发布。
- GitHub 仓库 Actions 设置需允许创建 pull requests。若不允许，推送候选后 PR 创建会报错；
  可以手动创建 PR，不会自动覆盖候选。

配置文件包含来源 Fork、原始导入提交、上游仓库、上游分支、最近合并提交、启用状态及同步周期。
不自动迁移任何外部仓库，也不删除原有 Fork。
