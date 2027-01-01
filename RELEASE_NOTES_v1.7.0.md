## NPU 监视器 v1.7.0

### 新增
- 记录管理界面：详细记录页右上「管理」进入「记录管理」页：
  · 会话列表：每次打开应用（开始记录）算一次会话，显示序号、开始/结束时间、持续时长与记录条数（当前会话持续刷新）；会话存 `filesDir/records/sessions.txt`。
  · 「删除 10 天前」：弹窗显示将删除的截止时间，二次确认后删除整天早于截止日的日期文件、逐行过滤边界日与旧版 legacy 文件、清理已结束的会话（保留最近 10 天）。
  · 「全部删除」：弹窗显示会话总数，二次确认后删除所有记录文件（含旧版 legacy）与全部会话，并重新开启一个新会话。
  · 删除在 IO 线程执行，完成后自动刷新管理页与详细记录页并提示结果。
- `RecordStore` 新增 `beginSession()` / `sessionsSnapshot()` / `deleteAll()` / `deleteOlderThan()`；`deleteOlderThanInDir()` 与 `deleteAllInDir()` 为纯文件操作可单测，新增 `RecordStoreDeleteTest` 覆盖整天删除、边界日过滤与会话清理。

### 保留
- 其余功能与 v1.6.3 相同：曲线不画点、2 分钟滑动窗口与平滑拟合、详细记录全量导出、顶部图含 Q6 标量、指标说明、动态采样 2s~0.1s、Shizuku/Sui、自动更新、悬浮窗等。
- 版本号 1.7.0（versionCode 18）。
