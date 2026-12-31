## NPU 监视器 v1.4.0

### 新增
- 自动检测并更新：启动时自动检查 `update.json`（GitHub raw / jsDelivr / gh-proxy / ghfast 镜像）并在失败时回退到 GitHub Releases API。
- 发现新版本后自动下载：依次尝试 GitHub 原地址与 gh-proxy / ghfast / ghproxy 镜像；下载完成校验包名、版本号与签名（必须与当前安装包一致），再调起系统安装器。
- 顶栏新增更新提示条；「控制」Tab 新增「应用更新」卡片，可手动检查、下载并更新或安装已下载包。
- 新图标（二次元少女 + NPU 芯片线稿）替换进 App 与 README。

### 性能与规范
- 极致轻量：守护进程空闲自动降为 2s 采样、温度段每 10 轮读取一次，悬浮窗 250ms 节流、通知 1s 节流；高频时依旧 0.1s 近实时。
- UI 全面遵循 Material Design 3：ElevatedCard 色调表面与形状 Token、SegmentedButton 分段选择（采样间隔 / 权限通道）、LinearProgressIndicator、每屏单一主操作、亮暗主题统一取自 M3 色彩角色。

### 保留
- 守护采样进程（daemon）、动态采样率 0.2s、300 点历史、各核心/频率曲线、紧凑顶部 + Tab 布局、Shizuku/Sui 自动检测等全部保留。
- 版本号 1.4.0（versionCode 9）。
