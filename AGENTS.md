# AGENTS.md — NPU 监视器接手说明

> 给后续接手的 Agent / 开发者：读完本文件即可直接开工。所有命令都在本仓库根目录执行。

## 1. 项目是什么

原生 Android 监控 App，**用 Root 或 Shizuku / Sui** 读取高通内核节点
`/sys/kernel/debug/sysmon_subsystem_stats/master_cdsp_stats`（debugfs 挂载点动态探测），
在**主界面**与 **Scene 风格悬浮窗** 实时显示 NPU（HMX/HVX/Q6/CDSP）利用率，以及 CPU（整机 + 各核心）、GPU 及频率、内存、温度、本应用自身占用，并提供多条历史曲线、CSV 导出、GitHub + 镜像自动更新、配置备份/恢复、权限诊断。

- 目标设备：OnePlus 13 / 骁龙 8 Elite (SM8750) / Android 15+，包名 `com.yykkxx.npumonitor`
- 仓库：https://github.com/yykkxx/NpuMonitor
- 当前版本：**1.7.1（versionCode 19）**
- 技术栈：Kotlin + Jetpack Compose + **Material Design 3**（默认亮色，可切暗色），minSdk 26 / targetSdk 34，AGP 8.3.1，Gradle 8.4，JDK 17

## 2. 构建环境（沙箱内已装好，直接可用）

```bash
export JAVA_HOME=/opt/jdk17
export ANDROID_HOME=/opt/android-sdk
export ANDROID_SDK_ROOT=/opt/android-sdk

cd /workspace/NpuMonitor
/opt/gradle-8.4/bin/gradle :app:testDebugUnitTest :app:assembleRelease --no-daemon --console=plain
```

- JDK 17：`/opt/jdk17`；Android SDK 34：`/opt/android-sdk`；Gradle 8.4：`/opt/gradle-8.4`
- 产物：`app/build/outputs/apk/release/app-release.apk`
- 校验：`/opt/android-sdk/build-tools/34.0.0/apksigner verify <apk>`、
  `/opt/android-sdk/build-tools/34.0.0/aapt2 dump badging <apk> | grep '^package:'`
- 单测 4 个类 8 项：`SamplerTest / CsvExporterTest / DaemonTest / UpdateCheckerTest`
- 本地交付副本命名：`/workspace/NpuMonitor-v<版本>.apk`、`/workspace/NpuMonitor-src.zip`（zip 时排除 `.gradle/ app/build/ build/ local.properties .git/`）

## 3. 代码地图（`app/src/main/java/com/yykkxx/npumonitor/`）

| 文件 | 职责 |
| --- | --- |
| `Models.kt` | `NpuMetrics / CoreCpu / SysMetrics / Sample / HistoryPoint / MonitorState` |
| `Sampler.kt` | 采样脚本生成（`buildScript` / `buildLoopScript`，温度段每 10 轮一次）+ 解析 `parse()`；`findDebugfs()` 从 `/proc/mounts` 找 debugfs 并缓存；各核心 CPU 差分、GPU 频率 |
| `MetricDocs.kt` | 指标说明表（key/name/desc），主状态卡点击弹窗 + 概览「指标说明」卡片共用 |
| `RecordStore.kt` | 详细记录：按天写入 `filesDir/records/npu_records_YYYYMMDD.csv`（只追加、不轮转）；会话存 `records/sessions.txt`（每次打开应用/开始记录一段，距上次最后记录 <5s 视为同一会话）；内存保留最近 2000 条供列表展示（`snapshot()`）；`sessionsSnapshot()`、`beginSession()`、`deleteAll(ctx)`、`deleteOlderThan(ctx, cutoff)`（整天文件直接删、边界文件逐行过滤、会话清理）；`exportAllTo(ctx, out)` 流式导出全部历史；`deleteOlderThanInDir/deleteAllInDir` 为纯文件操作可单测 |
| `Privilege.kt` | Root（`su`，识别 Magisk/KernelSU/APatch）与 Shizuku/Sui 双通道；`run()` 自动选路；Shizuku `newProcess` 是私有方法，靠反射调用；`buildDiagnostics()` 生成诊断报告 |
| `ShellSession.kt` | **守护采样进程**：`start(backend, script)` 只起一次 `su -c` 或 Shizuku 远程 shell，读取线程逐行喂给 `MarkerBlockReader`，按 `@@BEGIN@@ … @@SAMPLE_END@@` 切块回调 |
| `MonitorService.kt` | 前台服务：`monitorLoop()` 主循环、`ensureSession()` 维护守护进程（动态模式下按负载重建间隔）、`handleDaemonBlock()` 解析提交、`oneShotCycle()` 逐次采样回退、`dynamicIntervalMs()`、健康检查（9s 首包 / 7s 心跳）、通知（点击开关悬浮窗） |
| `MonitorRepository.kt` | 全局 `StateFlow<MonitorState>`；图表历史只保留最近 120 秒（`WINDOW_MS = 120_000`，上限 1500 点）；每次采样同时调用 `RecordStore.add()` 做后台详细记录 |
| `MainActivity.kt` | 全部 Compose UI：顶栏（标题 + 悬浮窗/主题圆形图标按钮）+ 圆环仪表主状态卡（迷你曲线含 NPU/HMX/HVX/Q6 标量，Q6 按 `q6Scale` 归一化到 0~100%）+ 底部三栏 NavigationBar（概览 / 图表 / 控制）；「详细记录」二级全屏 Dialog；自绘图标 `OverlayGlyph / ThemeGlyph / NavGlyph / InfoGlyph`；自动开始监控、自动检测权限、自动检查更新、CSV 导出、备份恢复、诊断 |
| `Charts.kt` | `LineChartCard`、`CompactLineChart`、`historySeries()`；x 轴按 `timestamps` 真实时间映射：数据不足 `windowMs`（120s）按实际跨度铺满，达到后固定窗口左移。绘制前先 `bucketize()` 聚合成绝对时间 250ms 网格（过去桶固定不变），再 `smoothSeries()` 做 [1,2,3,2,1] 加权滑动平均，最后 `smoothPath()` 单调三次插值；`showPoints = false`（只描曲线不画点）；统计用原始值 |
| `SparklineView.kt` | 悬浮窗用的轻量自定义 View 曲线（不依赖 Compose） |
| `OverlayManager.kt` | `TYPE_APPLICATION_OVERLAY` 悬浮窗，纯 View 构建；窗口宽度必须写成**像素值 = 屏宽 × 30%**（`WindowManager.LayoutParams.width` 不能用 `WRAP_CONTENT`，否则 MATCH_PARENT 子视图会被按屏宽测量撑满屏幕），折叠态仅标题 + 大数字 + 22dp 曲线，展开显示系统/温度迷你曲线；250ms 节流刷新 |
| `OwnUsage.kt` | 本应用自身 CPU%（`/proc/self/stat` 差分）与内存 MB |
| `CsvExporter.kt` | CSV 导出（UTF-8 BOM，动态 `coreN_pct / coreN_mhz` 列） |
| `UpdateChecker.kt` | 更新检查与下载安装：元数据源依次 `raw.githubusercontent.com/…/master/update.json` → jsDelivr → gh-proxy → ghfast → GitHub Releases API；APK 依次 GitHub 原址 + gh-proxy / ghfast / ghproxy 镜像；校验包名、versionCode、签名一致后经 FileProvider 安装 |
| `Prefs.kt` | SharedPreferences：`intervalMs`（0=动态，范围 100~10000）、`backend`(auto/root/shizuku)、`darkMode`、`showOverlay`、悬浮窗位置/展开态；JSON 导入导出 |
| `NpuApp.kt` | Application：注册 Shizuku 权限回调 `ShizukuPermissionEvents` |

## 4. 关键行为约定（改代码前必读）

- **权限**：自动模式 = Root 优先，否则已授权的 Shizuku/Sui；两者互为回退。Root 只自动探测一次，避免反复弹授权框；用户在「控制」页点「检测 Root」刷新缓存。Shizuku 须以 root 身份启动（或装 Sui 模块）才能读 debugfs。
- **记录会话**：`RecordStore.beginSession()` 在 Application 初始化与 Activity ON_RESUME 调用（阈值 `SESSION_GAP_MS=5s`）；删除只能由「记录管理」页的二次确认触发，不要静默清理历史文件。
- **图表窗口**：所有界面曲线显示最近 2 分钟（`DEFAULT_WINDOW_MS = 120_000`）；数据不足 2 分钟时用实际跨度铺满，满 2 分钟后固定窗口、旧点从左移出。曲线只描线不画数据点（`showPoints = false`），改回画点会被用户否决。**禁止按“当前点数”动态分桶降采样**（会让左移中的曲线反复变形），必须用按 epoch 对齐的固定 250ms 网格 `bucketize()`；平滑只作用于绘图副本，统计/CSV 用原始值。详细记录走 `RecordStore`（二级页面查看/导出），不要塞进 `history`。
- **采样**：默认「动态」档在 **2000ms ~ 100ms** 浮动：
  `≥60% 或跳变≥15% → 100ms；≥40%/≥10% → 200ms；≥20%/≥5% → 500ms；≥8% → 1s；否则 2s`。
  固定档可选 0.1s / 0.2s / 0.5s / 1s / 2s / 5s。守护进程按当前目标间隔重建，不必为每个样本重启进程。
- **温度**：守护脚本每 10 轮才扫 `/sys/class/thermal`，缺失时 `Sampler.lastTemps` 复用上一轮，保证曲线连续。
- **采样脚本禁止 fork 外部命令**：`Sampler.sampleBody` / `buildLoopScript` 必须用 shell 内建 `read` 重定向读文件（`[ -r ]` 守卫），否则 0.1s 档每轮十几个 `cat` + 温度轮几十个 `cat` 会导致周期性停顿；`DaemonTest` 有 `!contains("cat ")` 断言。
- **节流**：悬浮窗 250ms、通知 1s；通知主体点击 = 开关悬浮窗（`ACTION_TOGGLE_OVERLAY`）。
- **自动更新**：启动后 1.5s 静默检查，**发现新版本只提示、不自动下载**（用户明确要求手动下载）；用户在「控制 → 应用更新」点「下载更新」后才下载，下载后须通过包名 + 版本 + 签名校验，再手动点「安装更新」。发版必须同步改 `update.json`。
- **主题**：默认亮色 Material 3，顶栏圆形按钮切暗色，悬浮窗 `recreate()` 同步换肤；颜色一律取 `MaterialTheme.colorScheme`，不写死色值。卡片统一 `Card` + `shapes.extraLarge` + `surfaceContainerLow` + 淡描边；`LightColors/DarkColors` 已显式定义 surfaceContainer* 系列，不要删。

## 5. 改动的同步清单（每次发版）

1. `app/build.gradle.kts`：`versionCode` +1、`versionName` 更新
2. `Privilege.kt` 诊断报告里的版本字符串（`vX.Y.Z`）
3. `README.md`：顶部说明、版本号、文件路径、对应章节
4. `RELEASE_NOTES_v<新版本>.md`：新建，删掉旧版 notes 文件
5. `.github/workflows/release.yml`：`body_path` 指向新 notes 文件
6. `update.json`：`versionCode / versionName / tag / apkUrls`（4 个地址：GitHub 原址 + gh-proxy + ghfast + ghproxy）
7. 跑 `:app:testDebugUnitTest :app:assembleRelease`，复制 APK 到 `/workspace/NpuMonitor-v<版本>.apk`，重建 `/workspace/NpuMonitor-src.zip`
8. 提交 + 打 tag `v<版本>` + 推送（见下节）

## 6. 发布流程（GitHub + CI）

- 仓库自带 `.github/workflows/release.yml`：推送 `v*` tag 时自动跑单测、构建 Release、创建 GitHub Release 并上传 `app-release.apk`（release notes 取自 `RELEASE_NOTES_v<当前版本>.md`，发版前务必确认文件名与 workflow 一致）。
- 推送需要用户提供的 GitHub Token，**只放在环境变量/临时文件 `/tmp/.gh_token`（chmod 600），用完立即删除**：

```bash
printf '%s' '<token>' > /tmp/.gh_token && chmod 600 /tmp/.gh_token
export GH_TOKEN=$(cat /tmp/.gh_token)
git -c credential.helper= -c credential.helper='!f() { echo username=yykkxx; echo password=$GH_TOKEN; }; f' push origin master
git -c credential.helper= -c credential.helper='!f() { echo username=yykkxx; echo password=$GH_TOKEN; }; f' push origin vX.Y.Z
gh run list -R yykkxx/NpuMonitor -L 3
rm -f /tmp/.gh_token
```

- **绝对红线**：Token、密码等凭据不得写入仓库任何文件、工作流、README、APK、Release 或提交历史；提交前 `git log --all -p | grep -cE 'gh[p]_[A-Za-z0-9]{20,}'` 必须为 0。`.git/config` 里也不保留凭据。
- 发布密钥 `keystore/npu-monitor.jks`（alias / storePassword / keyPassword 均为 `npumonitor`）**按用户要求入库**，用于后续版本覆盖安装；改签名会导致老版本无法覆盖安装，不要随意更换。
- 推送后用 `gh run view <id> --json status,conclusion` 轮询直到 `success`，并确认 `gh release view vX.Y.Z` 有资产、`update.json` 线上可读。

## 7. 已知坑与雷区

- **Compose 崩溃**：`Column { ... }` 等可组合 lambda 内**禁止提前 `return@Column`**，会触发 `SlotTableKt.key` 越界（`ArrayIndexOutOfBoundsException: length=0; index=-5`）。必须写成完整 `if/else`。新增图表/卡片时注意。
- **Compose 状态**：`updateUi.info` 等可空字段在 Compose 里先取局部变量（如 `val bannerInfo = updateUi.info`）再判空，避免智能转换编译失败。
- **Shizuku**：13.1.5 的 `Shizuku.newProcess` 是 private，`Privilege.newShizukuProcess()` 用反射调用；Sui 识别靠 `/data/adb/modules/sui`、`/data/adb/sui`、包 `rikka.sui`。
- **debugfs 路径**：不同 ROM 挂载点可能不同，必须走 `Sampler.findDebugfs()`，不要写死 `/sys/kernel/debug`。
- **Material 3 API**：material3 1.2.0 没有 `ElevatedCardDefaults`，用 `CardDefaults.elevatedCardColors(...)`；分段选择用 `SingleChoiceSegmentedButtonRow + SegmentedButton`（需 `@OptIn(ExperimentalMaterial3Api::class)`）。
- **纯 View 悬浮窗**：`OverlayManager` 改动要保持屏宽 30% 宽度下不截断，字号 7.5~20sp，别引入 Compose；窗口宽度是 `WindowManager.LayoutParams.width` 上的像素值，改 `root.layoutParams` 无效。
- **轻量化**：不要加常驻轮询、不要恢复每次采样起进程；新增采样项优先放进 `Sampler.sampleBody()` 的批量脚本里，并考虑是否降频。
- **真机未验证**：本沙箱没有连接设备，所有版本只通过了单测、编译、签名校验与 CI，**从未在 OnePlus 13 上实跑**。涉及系统行为（通知、悬浮窗、Shizuku、安装器）的改动，交付时要提醒用户真机验证，并请用户回传「诊断信息 / 权限检测」报告。

## 8. 常见改动入口

- **加一个新采样指标**：`Sampler.sampleBody()` 加段 → `Sampler.parse()` 解析 → `Models.kt` 字段 → `MonitorRepository.onSample()` 写入 `HistoryPoint` → `CsvExporter.buildCsv()` 加列 →（可选）`MainActivity` 图表 / `OverlayManager` 展示；同步更新 `SamplerTest` / `CsvExporterTest`。
- **改悬浮窗尺寸/内容**：只改 `OverlayManager.kt`（宽度在 `showInternal()` 的 `cardW = (screenW * 0.30f)…`，高度在各控件 `LayoutParams` 与 `topMargin`）。
- **改采样策略**：`MonitorService.dynamicIntervalMs()` 与 `Prefs.intervalMs` 范围、`MainActivity` 的 `SegmentedButton` 选项、`README` 说明。
- **检查更新/镜像**：`UpdateChecker.kt` 顶部 URL 常量与 `mirrorUrls()`；`update.json` 同步。
- **UI 风格**：全部在 `MainActivity.kt` 的 `MonitorApp()` 与复用组件（`SectionCard / CompactMetric / StatusPill / InfoRow / NpuRing / NavGlyph / ThemeGlyph / RoundIconButton`）；图表卡在 `Charts.kt`。当前布局：顶栏 → 主状态卡 → 更新横幅 → 可滚动内容区 → 底部 `NavigationBar`，外层 Column 不要再加 `navigationBarsPadding`（交由 NavigationBar 自己处理）。

## 9. 交付时的固定动作

1. 更新版本号与所有同步文件（第 5 节）
2. 单测 + Release 构建 + `apksigner verify` 全通过
3. 提交、打 tag、推送、等待 CI success、确认 Release 与 `update.json`
4. 清理 `/tmp/.gh_token`，复查仓库无令牌
5. 向用户汇报：改了什么、版本号、Release/CI 链接、本地 APK 路径、以及「未经真机实测」的提醒
