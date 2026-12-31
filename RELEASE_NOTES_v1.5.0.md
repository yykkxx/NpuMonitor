## NPU 监视器 v1.5.0

### 界面重构（参考 KernelSU / BakaSU）
- 顶栏：24sp 大标题 + 副标题，右侧改为两个 36dp 圆形图标按钮（悬浮窗开关、亮/暗主题切换），图标全部自绘（无图标库依赖）；移除原「亮色/深色 + Switch」组合。
- 主状态卡改用 68dp 圆环仪表显示 NPU 利用率（轨道 + 进度弧 + 中心数字），右侧显示通道/采样间隔状态胶囊；HMX/HVX/Q6/CDSP/电源 5 个指标改为圆角小块。
- 顶部「概览 / 图表 / 控制」TabRow 改为底部三栏 NavigationBar（自绘图标 + M3 选中指示器），顶部空间让给主状态卡。
- 所有卡片统一为 extraLarge 圆角、M3 色调表面（surfaceContainerLow）与淡描边；分组标题前加主色竖条；内嵌模块（各核心、指标块）使用 surfaceContainerHigh/Highest。
- 状态胶囊增加状态圆点；「运行信息」改为标签左、数值右对齐。
- 补齐 M3 配色：为亮/暗主题显式定义 surfaceContainerLowest/Low/Container/High/Highest、surfaceDim、surfaceBright、surfaceTint，卡片与背景层次更协调。

### 保留
- 全部功能不变：守护采样进程、动态采样 2s~0.1s、300 点历史、7 张曲线、CSV 导出、Shizuku/Sui 自动检测、GitHub + 镜像自动更新、悬浮窗（屏宽 30%）与通知栏开关。
- 版本号 1.5.0（versionCode 13）。
