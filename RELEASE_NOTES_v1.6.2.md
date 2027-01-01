## NPU 监视器 v1.6.2

### 修复
- 固定 100ms 采样时“采几个点、停一段、再采几个点”的节奏问题：
  · 根因：守护采样脚本每轮要 fork 15~20 个 `cat` 外部进程（NPU、/proc/stat、meminfo、8 个 CPU 频率、GPU、电池温度），温度轮每 10 轮还要再 fork 40~80 个 `cat` 扫描 thermal_zone，在 0.1s 档造成周期性阻塞。
  · 修复：采样脚本（`Sampler.sampleBody` / `buildLoopScript`）全部改用 shell 内建 `read` 重定向读文件，并加 `[ -r ]` 可读性判断；每轮只剩 `sleep` 一个外部命令，0.1s 节拍稳定在约 100ms（温度轮也不再有明显停顿）。
- 输出格式与解析保持兼容（NPU / CPU / MEM / FREQ / GPU / GPUFREQ / BATT / THERM 段结构不变），新增单测断言脚本不含 `cat` / `head`。

### 保留
- 其余功能与 v1.6.1 相同：2 分钟滑动窗口（不足 120s 铺满、满后左移）、固定 250ms 边界聚合与加权滑动平均拟合、顶部图含 Q6 标量、指标说明、详细记录二级页面与后台记录、动态采样 2s~0.1s、Shizuku/Sui、自动更新、悬浮窗等。
- 版本号 1.6.2（versionCode 16）。
