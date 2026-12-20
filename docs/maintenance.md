# NasFlow 维护指南

[使用说明](../README.md) · [测试与排障](testing.md) · [协作约定](../AGENTS.md)

## 工程入口

单模块 `:app`，包名和应用 ID 均为 `dev.shino.nasflow`。Kotlin + Jetpack Compose + Material 3。没有服务端、跨平台子工程或 ShowcaseApp 依赖。

| 配置 | 当前约定 | 修改位置 |
| --- | --- | --- |
| Gradle | Wrapper 9.1.0；IDE 使用 JBR 21 | [gradle-wrapper.properties](../gradle/wrapper/gradle-wrapper.properties) |
| 插件 | AGP 9.0.0，使用其内置 Kotlin；Compose 编译器插件 2.2.10 | [根构建脚本](../build.gradle.kts) |
| Android | minSdk 26，compileSdk / targetSdk 36，Java 源码与目标兼容级别 17 | [app/build.gradle.kts](../app/build.gradle.kts) |
| 入口与权限 | `NasFlowApp`、`MainActivity`、`INTERNET`，禁用应用备份 | [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) |

依赖版本以构建脚本为准。SMBJ 和 `dcerpc` 直接协作；后者排除了默认 Guava，显式使用 Android 版本。升级任意一方，不能只测试已保存的直达连接，必须再验证共享枚举。

## 改功能时从哪里读

以下文件位于 [`app/src/main/java/dev/shino/nasflow/`](../app/src/main/java/dev/shino/nasflow/)。

| 需求 | 入口及职责 |
| --- | --- |
| 页面切换、系统返回 | `MainActivity.kt` 的 `NasFlow()` 根据状态选页，管理大图和沉浸状态；`NasViewModel.kt` 管理连接、共享、目录、任务和设置。 |
| 新增与编辑连接 | `ServersScreen.kt` 处理表单；`Models.kt` 中的 `Server`、`Folder` 处理校验、路径与缓存标识；`ServerStore.kt` 负责持久化。 |
| 浏览共享 | `SharePickerScreen.kt` 展示服务端结果、已保存的共享及手动入口；`ShareDiscovery.kt` 处理 RPC 与诊断；`NamedShareRequest.kt` 处理兼容请求。 |
| 列目录、读取文件 | `SmbBrowser.kt` 负责认证、磁盘共享会话、目录过滤、文件传输和关闭；图片扩展名白名单在 `Models.kt`。 |
| 列数、排序、滚动 | `BrowserScreen.kt` 负责工具栏、瀑布流、手动/自动滚动；`ScrollIntent.kt` 判断滚动意图；`PhotoOrder.kt` 实现排序。 |
| 图片、大图、缓存 | `PhotoLoader.kt` 定义 `NasFlowApp`、Coil 加载器和 SMB Fetcher；`PhotoViewer.kt` 负责图片请求、全屏手势及系统栏控制。 |

## 连接与目录状态

```text
选择共享：open → showShares → reloadShares → listShares
          用户选择或手动输入 → chooseShare → server.atShare(name) → openDisk
直达共享：open → openDisk
共同路径：openDisk → navigate → SmbBrowser.list → Listing
```

- **保存配置与本次浏览分离。** `Server.share` 是共享名，`Server.root` 是共享内保存的起点，`Folder.relative` 是本次浏览相对起点的路径。`remotePath()` 才把后两者拼成 SMB 路径。不要把共享名重复拼入路径，也不要把当前目录写回配置。
- `Server.atShare()` 返回副本。选回原共享保留起点，切换其他共享清空起点。`Folder.child()` 拒绝 `.`、`..` 和带分隔符的单层名称。起始目录是导航边界，访问控制仍由 NAS 负责。
- `browser` 和 `sharePicker` 可以同时存在：浏览磁盘时保留共享列表，便于返回。返回顺序是大图 → 退出沉浸 → 父目录 → 共享列表（如有）→ 首页。刷新只重建当前磁盘会话并保留目录。
- `enumerating` 管理共享枚举；`loading` 管理目录读取或内存重排。切换目标要取消旧任务，在写入 UI 前检查协程仍有效；不要把 `CancellationException` 转成连接错误。阻塞 SMB 操作及关闭连接在 IO 线程执行。

## SMB 兼容性：RPC 87 与访问拒绝

**实际回归记录：** 直达共享能看照片，但列共享时先后显示 `RPC 87` 和 `STATUS_ACCESS_DENIED`。加入显式服务器名请求并收紧重试条件后，用户确认原 NAS 能列出共享。没有抓包证明具体是哪个参数导致失败，不要据此断定所有 NAS 都有同一限制。

列共享和读照片是两条路径。`listShares()` 创建短连接，通过 `IPC$` / `srvsvc` 枚举；选中共享后，`SmbBrowser` 使用独立的磁盘会话。后者成功并不证明前者一定被允许。

| 返回结果 | 处理与维护要点 |
| --- | --- |
| 普通成功 | 在 SMBJ 命名管道上分开收发，读取级别 1 的名称和类型。过滤非磁盘资源及以 `$` 结尾的隐藏共享。 |
| `RPC 87` | 库默认请求的服务器名为空。改用 `NamedShareRequest` 在**原会话、原管道**上显式写入 `\\主机名`，使用最大首选响应长度，首次不传分页游标。保留 UTF-16LE 终止符和四字节对齐。 |
| `ERROR_MORE_DATA`（234） | `namedDiskShares()` 用服务端返回的游标续读。首次无游标且结果截断时，从游标 0 重新开始，不能把首段重复拼入结果；拒绝无效或循环游标。 |
| `RPC 50 / 124` | 降为只取名称的级别 0。此时没有类型字段，不能像级别 1 那样预先确定资源类型。 |
| `RPC 5` / `STATUS_ACCESS_DENIED` | 停止重试，提示手动打开已获授权的共享。不要把拒绝访问解释成密码必然错误。 |
| 其他管道或传输异常 | `ShareFailure.retryTransport` 决定是否尝试兼容传输。收到 RPC 结果或 RPC fault 后不再换管道。诊断仅显示步骤、状态码或异常类型，不输出原始异常文本。 |

## 照片与界面约束

- 首次进入目录按当前 `PhotoOrder` 排序。`changeOrder()` 在 `Dispatchers.Default` 重排现有结果，不重新列目录。瀑布流与大图必须共用 `Listing.photos`，不能各自排序。排序改变时网格回到开头；仅打开再退出大图不应重建网格。
- 名称按数字段自然排序；时间相同用名称打破平局。添加时间取正值 `creationTime`，否则用 `lastWriteTime`，不读取 EXIF。目录单独按名称排序。
- `MainActivity` 是系统栏显示状态的唯一协调者。浏览页面不套用随系统栏可见性变化的 Scaffold 边距；`BrowserScreen` 使用稳定的系统栏安全区和实测工具栏高度，**只移动覆盖层**。不要让工具栏进入网格上方的普通纵向布局，否则退出沉浸时会把照片下推。
- `ScrollIntent` 只接收用户拖动，避免自动播放触发沉浸。自动播放默认关闭，不持久化；手动拖动取消播放，不应定时恢复。

## 存储、缓存与迁移

| 数据 | 存放与变更约束 |
| --- | --- |
| 连接 | Preferences DataStore `connections` → `profiles_v1`。整组 JSON 使用 Android Keystore 别名 `nasflow.profiles.v1` 对应的 AES-GCM 密钥加密。改字段时要兼容旧 JSON，改键名或别名时先设计迁移。读取失败不要用空列表覆盖原数据。 |
| 浏览偏好 | 同一 DataStore 下的 `waterfall_columns`、`photo_sort_field`、`photo_sort_descending`，全局生效。排序字段保存的是枚举名，重命名需迁移。 |
| 图片缓存 | 磁盘键包含连接 ID、共享名、修改时间、字节数和路径；内存键再区分缩略图与大图。编辑连接会生成新 ID，避免更换主机或身份后命中旧缓存。 |

`SmbBrowser` 每个实例最多并发传输 3 张图片。Coil 在 `cacheDir/photos` 缓存完整源文件，上限 384 MiB；请求目标尺寸为缩略图 800、大图 3072 像素。取消或失败必须中止写入，不能提交半张图。调小解码尺寸能减少内存压力，**不能减少首次 SMB 文件传输量**。删除连接不会清除已缓存的文件。
