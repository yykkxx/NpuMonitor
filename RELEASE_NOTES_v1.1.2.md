## NPU 监视器 v1.1.2

### 新增
- 默认采用 Material Design 3 亮色主题，顶栏开关支持亮 / 暗切换，悬浮窗同步换肤。
- 主界面新增 5 张历史曲线：NPU 利用率（NPU/HMX/HVX）、Q6 负载、系统占用（CPU/GPU/内存）、温度（SoC/电池）、本应用占用（自身 CPU% 与内存）。
- 悬浮窗内置 NPU 实时曲线；展开后显示系统占用曲线与温度曲线。
- 新增各 CPU 核心利用率与频率采样（`/proc/stat` 的 `cpuN` 行 + `scaling_cur_freq`），主界面按核心展示。
- 新增 GPU 频率采样（`/sys/class/kgsl/kgsl-3d0/gpuclk`）。
- 新增 CSV 导出（UTF-8 BOM），列包含整机与各核心、GPU、温度、本应用占用等。
- 进入应用自动开始监控，无需手动点击“开始监控”。
- 前台服务通知：点击通知主体即可开关悬浮窗，通知内新增“打开应用”操作按钮。
- 新增本应用自身 CPU / 内存占用统计。

### 修复与优化
- 修复无历史数据时曲线图提前 return 导致 Compose SlotTable 越界崩溃（`ArrayIndexOutOfBoundsException: length=0; index=-5`）。
- debugfs 挂载点自动探测，适配非 `/sys/kernel/debug` 的 ROM。
- 历史窗口 180 点；所有图表显示当前值、峰值、均值。
- 版本号 1.1.2（versionCode 4），包名 `com.yykkxx.npumonitor`。
- 仓库内置发布签名密钥 `keystore/npu-monitor.jks`（alias/storepass/keypass 均为 `npumonitor`），保证后续版本可覆盖安装。
