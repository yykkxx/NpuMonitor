<p align="center">
  <img src="icon_src/npu_icon.png" width="220" alt="NPU 监视器应用图标" />
</p>

# NPU 监视器（OnePlus 13 / 骁龙 8 Elite）

一个原生 Android 监控 App：用 **Root 或 Shizuku** 读取高通内核暴露的 CDSP/Hexagon NPU 统计节点，在应用内和 **Scene 风格悬浮窗** 中实时显示 NPU 利用率、HMX/HVX/Q6、CDSP 频率，以及 CPU（整机 + 各核心）、GPU 占用与频率、内存、温度等系统占用，并提供多条历史曲线（最近 2 分钟滑动窗口）、指标说明、本应用自身占用曲线、后台持续保存的详细记录与 CSV 导出。

- **默认亮色主题，遵循 Material Design 3**；顶栏开关可切换亮/暗主题，悬浮窗同步换肤。
- **进入应用自动开始监控**，并自动检测 Root 与 Shizuku / Sui 状态，无需手动点击“开始监控”。
- **权限通道支持 Root 与 Shizuku / Sui**：Sui 是 Magisk 模块形态的 Shizuku 实现，App 通过同一套 Shizuku API 连接并在界面显示当前是 Shizuku 还是 Sui、root/shell 身份与授权状态。
- **主界面紧凑布局（参考 KernelSU / BakaSU）**：顶部大标题 + 右上角圆形图标按钮（悬浮窗 / 主题切换）；固定主状态卡为圆环仪表 + 5 个指标块 + 迷你曲线；底部三栏 NavigationBar 切换「概览 / 图表 / 控制」，卡片统一 extraLarge 圆角、M3 色调表面与淡描边。
- **二次元风格自适应启动图标**：原创二次元少女 + NPU 芯片线稿图标（`icon_src/npu_icon.png` 为原图，README 顶部展示）。
- **自动检测并更新**：启动后自动检查 `update.json`（GitHub raw / jsDelivr / gh-proxy / ghfast 镜像）与 GitHub Releases API；发现新版本**只提示、不自动下载**，由用户在「控制」Tab 的「应用更新」卡片手动点击「下载更新」；下载后校验包名、版本与签名再手动点击「安装更新」调起系统安装器。需要网络与「安装未知应用」权限。


- 包名：`com.yykkxx.npumonitor`
- 版本：`1.7.1`（versionCode 19）
- 最低系统：Android 8.0（API 26），目标 API 34
- 技术栈：Kotlin 1.9.22 + Jetpack Compose（Material3）+ 前台服务 + 原生 WindowManager 悬浮窗
- 依赖权限：Root（`su`）或 Shizuku；悬浮窗权限；通知权限

> **验证边界**：本工程在构建环境内完成 Gradle 编译、APK 签名校验与 JVM 单元测试（`SamplerTest`），**未在真机上运行验证**（构建环境未连接手机）。你提供的 `master_cdsp_stats` 实测脚本已验证该数据源存在，安装后请先点「诊断信息」确认节点与通道输出。

---

## 1. 数据来源与指标

内核驱动 `drivers/soc/qcom/sysmon_subsystem_stats.c` 会创建 debugfs 节点：

```
<debugfs>/sysmon_subsystem_stats/master_cdsp_stats
```

App 每次采样只拉起一次 shell，批量读取：

| 指标 | 来源/字段 | 说明 |
| --- | --- | --- |
| NPU 利用率 | `HMX utilization in percentage` / `HVX utilization in percentage` | 取两者较大值，已由内核换算为百分比 |
| HMX / HVX | 同上 | 张量核（矩阵）/ 向量扩展利用率 |
| Q6 负载 | `Average Q6 load in KCPS` | 标量 DSP 负载 |
| CDSP 频率 | `Current core clock(KHz)` | 当前核心频率 |
| HMX 频率 | `HMX Clock(KHz)` | 张量核频率 |
| HMX 电源 | `HMX Power state` | ON / OFF |
| LPM 次数 | `LPM stats` 下的 `Count` | 低功耗模式累计进入次数 |
| CPU | `/proc/stat` 两次差分 | 整机 CPU 占用 |
| CPU 各核心 | `/proc/stat` 的 `cpu0…cpuN` 行 + `/sys/devices/system/cpu/cpuN/cpufreq/scaling_cur_freq` | 每核心利用率与当前频率 |
| GPU | `/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage`、`/sys/class/kgsl/kgsl-3d0/gpuclk` | Adreno 占用与频率（节点不存在则显示 —） |
| 内存 | `/proc/meminfo` | `MemAvailable / MemTotal` |
| 温度 | `/sys/class/thermal/thermal_zone*`、`/sys/class/power_supply/battery/temp` | SoC 最高温与电池温度 |

debugfs 挂载点从 `/proc/mounts` 中按 `fstype=debugfs` 动态查找（默认回退 `/sys/kernel/debug`），避免个别 ROM 挂载点变化导致读不到。

---

## 2. 功能

### 主界面（Material 3 · KernelSU / BakaSU 风格）
- **顶部**：24sp 大标题「NPU 监视器」+ 副标题；右上角两个 36dp 圆形图标按钮（悬浮窗开关、亮/暗主题切换），自绘图标不依赖图标库。
- **主状态卡（固定）**：68dp 圆环仪表（NPU 利用率、进度弧）、状态胶囊（Root / Shizuku / Sui + 当前采样间隔）、HMX/HVX/Q6/CDSP/电源 5 个指标块、NPU/HMX/HVX/Q6 标量迷你曲线（Q6 按窗口峰值向上取整到 1000 的满量程归一化到 0~100%，图例旁标注当前满量程）。
- **底部导航栏**：三栏 NavigationBar（概览 / 图表 / 控制），带自绘图标与 M3 选中指示器。
- **概览**：Root / Shizuku/Sui 权限状态、**指标说明**（逐条解释每个监测量的含义与作用）、系统占用（CPU/GPU/内存/温度）、CPU 各核心卡片、运行信息（右对齐值）。主状态卡圆环与 5 个指标块也可点击弹出对应说明。
- **图表**：NPU、CPU 各核心、Q6、频率、系统占用、温度、本应用占用共 7 张曲线卡片；顶部「详细记录表 ›」进入二级页面查看完整记录。
- **控制**：应用更新、开始/停止监控、悬浮窗、采样间隔、权限通道、导出 CSV、备份/恢复、诊断、权限操作。
- **配色**：补齐 M3 `surfaceContainerLowest…Highest / surfaceDim / surfaceBright / surfaceTint` 角色，卡片（surfaceContainerLow）与背景层次协调，亮/暗双主题均如此。
- **历史曲线**：
  1. NPU 利用率曲线（NPU / HMX / HVX）
  2. CPU 各核心曲线（最多 8 核）
  3. Q6 标量负载曲线（KCPS）
  4. 频率曲线（CDSP / HMX / GPU MHz）
  5. 系统占用曲线（CPU / GPU / 内存）
  6. 温度曲线（SoC / 电池）
  7. 本应用占用曲线（监视器自身 CPU% 与内存 MB）
  - 全部曲线固定显示**最近 2 分钟**滑动窗口：数据不足 120 秒时按实际跨度铺满，满 120 秒后旧点从左侧移出；
  - x 轴按真实时间戳映射，采样率不同点距不同；数据先按绝对时间 250ms 网格聚合，再做 `[1,2,3,2,1]` 加权滑动平均并用单调三次插值**拟合成平滑曲线**（不绘制数据点）；
  - 每条曲线带当前值、峰值、均值、纵轴刻度与填充渐变，底部显示起止真实时间。
- **运行信息**：设备、系统版本、debugfs 节点、历史点数、本应用占用、采样间隔。
- **自动开始**：进入 App 即启动前台监控服务（首次会请求通知权限），无需点击“开始监控”。\n- **右上角快捷开关**：标题栏右侧并排放置「悬浮窗开关」与「暗色模式开关」，一键显示/隐藏悬浮窗；未授权时会跳转系统授权页。
- **通知栏开关**：点击前台服务通知主体即可显示 / 隐藏悬浮窗；未授予悬浮窗权限时会打开 App 走授权流程。通知内另有“打开应用”“停止监控”操作。
- **监控控制**：开始/停止前台服务；显示/隐藏悬浮窗；采样间隔（动态 / 0.1s / 0.2s / 0.5s / 1s / 2s / 5s）；权限通道 自动 / 仅 Root / 仅 Shizuku/Sui。
- **CSV 导出**：控制页一键把最近 2 分钟历史导出为 UTF-8 BOM 的 CSV（含各核心动态列）；**详细记录页的「导出全部 CSV」会流式导出从首次运行以来的全部历史记录**（按天存储的文件 + 旧版记录文件，不受内存 2000 条限制）。
- **后台详细记录**：采样线程持续写入 `filesDir/records/npu_records_YYYYMMDD.csv`（只追加、不轮转、不自动删除），App 退后台/锁屏照常记录，重启后自动载入；二级页面展示最近 2000 条与历史文件大小。
- **记录管理**：详细记录页右上「管理」进入；每次打开应用（开始记录）记作一次会话（`records/sessions.txt` 保存起止时间与条数），列表显示每次会话的起止、时长与条数；支持「删除 10 天前」与「全部删除」，均带二次确认（删除前会显示将删除的范围，确认后执行并刷新列表）。
- **备份与恢复**：设置导出为 JSON 文件 / 从文件恢复（`interval_ms`、`backend`、悬浮窗位置与展开状态）。
- **诊断信息**：一键生成 Root、Shizuku、debugfs 挂载点、节点路径、偏好、原始采样输出的报告；支持复制与系统分享，方便排障与留档。

### 悬浮窗
- `TYPE_APPLICATION_OVERLAY` 置顶超紧凑卡片（宽度固定为屏宽的 30%，约 1/4~1/3 屏宽，亮/暗双主题自动重建），折叠态仅标题 + 大数字 + 迷你曲线，展开显示系统/温度迷你曲线与精简数值。
- 按住顶部标题或大数字区域可拖动，位置持久化。
- **始终显示 NPU 实时曲线**（NPU / HMX / HVX）；展开后额外显示**系统占用曲线**（CPU/GPU/内存）与**温度曲线**（SoC/电池）。
- 「收起 / 展开」切换紧凑与详细模式。
- 「×」关闭悬浮窗（后台监控继续，可在 App 内重新打开）。
- 显示内容：`NPU%`、HMX/HVX、Q6、CDSP MHz、CPU/GPU/内存、SoC/电池温度；读取异常时显示提示。
- 监控服务停止时自动隐藏悬浮窗。

### 权限模型（Root 主通道 + Shizuku 备用通道）
- **Root（默认优先）**：直接 `su -c` 执行采样脚本；支持 Magisk / KernelSU / APatch 识别（依据 `/data/adb/...` 目录）。
- **Shizuku / Sui（备用）**：通过 Shizuku 13.1.5 API 创建远程 `sh` 进程执行同一脚本。Shizuku 若以 **root 身份** 启动，子进程以 root 运行，可读取 debugfs；若以 ADB 身份启动，可能因权限/SELinux 无法读取。Sui（Magisk 模块）直接提供同一套 Shizuku API，以 root 身份运行、开机即用，无需拉起独立服务；App 会自动识别 Sui 模块（`/data/adb/modules/sui`、`/data/adb/sui` 或 `rikka.sui` 包）并显示为「Sui 已连接 · root 身份」。
  - Shizuku 13.1.5 将 `newProcess` 设为 private，App 通过反射调用同库内私有静态方法，不受 Android 隐藏 API 限制。
- **自动模式**：Root 已授权时优先 Root；否则优先已授权的 Shizuku/Sui；两者互为回退。打开 App 时自动检测 Root 与 Shizuku/Sui 状态（Root 只自动探测一次避免反复弹框；授权变化后可在「控制」页点「检测 Root」刷新）。
- **Shizuku 授权**：点击「授权 Shizuku」触发 `Shizuku.requestPermission(1001)`，结果通过主线程回调刷新界面。

---

## 3. 目录结构

```
NpuMonitor/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/yykkxx/npumonitor/
│       │   │   ├── NpuApp.kt              # Application + Shizuku 回调注册
│       │   │   ├── MainActivity.kt        # Compose 主界面、权限/备份/诊断交互
│       │   │   ├── MonitorService.kt      # 前台服务 + 采样循环 + 通知
│       │   │   ├── OverlayManager.kt      # 悬浮窗创建/拖动/刷新
│       │   │   ├── Privilege.kt           # Root / Shizuku 双通道与诊断
│       │   │   ├── Sampler.kt             # 采样脚本与解析
│       │   │   ├── Models.kt              # 数据模型
│       │   │   ├── MonitorRepository.kt   # 全局状态流
│       │   │   └── Prefs.kt               # 偏好与 JSON 备份
│       │   └── res/                       # 图标、主题、字符串
│       └── test/java/.../SamplerTest.kt   # 解析逻辑 JVM 单元测试
├── keystore/npu-monitor.jks               # 发布签名密钥（密码见下）
├── build.gradle.kts / settings.gradle.kts / gradle.properties
└── README.md
```

---

## 4. 构建

环境要求：
- JDK 17
- Android SDK Platform 34、Build-Tools 34.0.0
- Gradle 8.4、AGP 8.3.1、Kotlin 1.9.22、Compose Compiler 1.5.8

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
cd NpuMonitor
gradle :app:testDebugUnitTest :app:assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

当前工作区已构建好：
- `/workspace/NpuMonitor/app/build/outputs/apk/release/app-release.apk`
- `/workspace/NpuMonitor-v1.7.1.apk`（发布用副本）

签名（release，自签名）：
- keystore：`keystore/npu-monitor.jks`，alias `npumonitor`，store/key 密码均为 `npumonitor`
- 后续升级请保留同一 keystore，否则需先卸载旧版

---

## 5. 首次使用

1. 安装 `app-release.apk`。
2. 打开 App，点击「检测 Root」，在 Magisk / KernelSU / APatch 弹窗中允许（或启动 Shizuku 后点「授权 Shizuku」）。
3. 点击「开始监控」，首次会请求通知权限；授权后通知栏出现常驻通知。
4. 点击「显示悬浮窗」，若未授权会跳转「显示在其他应用上层」页面，授权后返回自动显示。
5. 打开 Local Dream / MobiInfer 等 NPU 推理应用运行模型，观察 NPU 利用率上升；空闲时回落。
6. 排障时点「诊断信息 / 权限检测」，可复制或分享完整报告；设置可用「备份设置 / 恢复设置」导出导入 JSON。

---

## 6. 故障排除

| 现象 | 可能原因 | 处理 |
| --- | --- | --- |
| 一直显示「—」并提示未读到节点 | su 未授权 / 当前通道无权限 / debugfs 未挂载 | 点「检测 Root」重试；用诊断报告确认 `debugfs 挂载点` 与节点路径 |
| Root 检测超时 | 授权弹窗未在 7 秒内确认 | 重新点「检测 Root」并在弹窗中点允许 |
| Shizuku 通道读取失败 | Shizuku 以 ADB 身份启动，非 root | 用 root 启动 Shizuku，或改用 Root 通道 |
| 悬浮窗不显示 | 未授予 `SYSTEM_ALERT_WINDOW` | 点「显示悬浮窗」跳转授权后返回 |
| 通知栏没有常驻通知 | Android 13+ 未授予通知权限 | 系统设置中为「NPU 监视器」开启通知 |
| 节点存在但解析失败 | sysmon 模块未加载或内核特性缺失 | 诊断报告会附带原始 `master_cdsp_stats` 输出，可据此判断 |
| CPU/GPU/温度显示 — | 对应 sysfs 节点在该 ROM 上不可读 | 不影响 NPU 主指标；可在诊断报告中确认 |

---

## 7. 已知限制

- NPU 利用率依赖内核 `CONFIG_QCOM_SYSMON_SUBSYSTEM_STATS` 模块与 `sysmon_subsystem_stats` debugfs 节点；若 ROM 未加载该模块，App 会显示明确错误而非伪造数据。
- 采样通过每次启动一个 `su` / Shizuku 进程批量读多个文件实现（约 0.5–5 秒一次），极低采样间隔下会有一定进程开销。
- 悬浮窗为经典 View 实现（非 Compose），以保证在 Service 中稳定更新与拖动。
- 进入 App 自动开始监控，但未实现系统开机自启（重启后需打开一次 App）。
- 本次构建未在真机实测；如真机出现解析或权限差异，请把「诊断信息」内容反馈后调整。
