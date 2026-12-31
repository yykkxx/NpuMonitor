## NPU 监视器 v1.2.0

### 新增
- 权限通道支持 **Shizuku / Sui**：统一通过 Shizuku API 连接，自动识别 Sui（Magisk 模块）并显示 provider、root/shell 身份与授权状态。
- 打开应用自动检测 Root 与 Shizuku/Sui 状态（Root 仅自动探测一次，避免反复弹授权框）。
- 主界面重构为「顶部紧凑 NPU 面板 + 概览 / 图表 / 控制 三个 Tab」：顶部固定显示 NPU 利用率、HMX/HVX/Q6/CDSP/HMX 电源与 NPU 迷你曲线；其余信息放入 Tab 内滚动。
- 换用二次元风格自适应启动图标（原创银发少女 + NPU 芯片，AI 生成，原图见 `icon_src/npu_icon.png`）。

### 保留与修复
- 保留亮/暗 Material 3 主题、悬浮窗与通知栏开关、5 张历史曲线、各 CPU 核心利用率/频率、GPU 频率、CSV 导出、自动开始监控。
- 修复无历史数据时曲线图提前 return 导致的 Compose SlotTable 越界崩溃。
- 版本号 1.2.0（versionCode 5）。
