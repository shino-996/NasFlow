# NasFlow 开发协作约定

本仓库是独立 Android 应用。开始前读 [README.md](README.md) 了解当前功能，按任务查 [维护指南](docs/maintenance.md) 和 [回归清单](docs/testing.md)。`docs/original-requirements.md` 是已归档的旧方案，不是当前待办。

## 分工

- 默认用中文沟通。用户在 Android Studio 中手动同步、构建、运行测试和真机调试。除非用户明确要求，不代跑 Gradle、ADB、模拟器或 IDE 操作，不修改本机开发环境。
- 可以检查源码、依赖接口和文档，修改代码并补充测试。交接时区分静态检查、已运行的测试与尚待用户验证的步骤。不要把用户反馈的一次成功当作全部回归通过。
- 先检查工作区，保留已有改动。不要把 `local.properties`、密钥、NAS 地址、账号密码、私人照片或构建产物放进版本库。

## 改动边界

- 源码入口：`app/src/main/java/dev/shino/nasflow/`。按功能做小范围修改；没有明确需求时不升级工具链、不引入服务端，也不向 NAS 写入照片或目录。
- SMB 枚举与直达是两条路径。修改 `ShareDiscovery.kt`、`NamedShareRequest.kt` 或 SMB 依赖前，先读维护指南中的 RPC 87 记录。不要删除原会话显式服务器名兼容逻辑，或在明确拒绝访问后反复重试。
- 保持保存起点和临时目录分离；瀑布流与大图共用同一排序；工具栏恢复用覆盖层，不改网格视口。修改持久化字段时考虑旧连接迁移。
- 行为、配置或排障步骤改变时同步对应文档。完成后给出最短的 Android Studio 验证路径。
