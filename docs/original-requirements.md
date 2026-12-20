# 历史归档：ShowcaseApp 改造需求

> **已由独立项目 NasFlow 取代。** 下文保留最初设想，提交号、源码路径和「待开发」状态只属于旧工程。NasFlow 已支持子目录切换，并改为默认手动滚动、主动播放后手动拖动即停止，不会定时恢复。当前行为以 [README](../README.md) 为准，代码入口见 [维护指南](maintenance.md)。

---

## 原始记录

使用场景：Android 手机通过 SMB 直连 NAS，在双列纵向瀑布流中手动浏览照片，点击查看大图。

当前仅记录需求，尚未修改代码或搭建 Android 开发环境。记录时基线：`main` / `873f740`。

## 1. 瀑布流可关闭自动滚动

在瀑布流设置中增加自动滚动开关。关闭后仅由用户手动滚动，保留点击查看大图等操作。

验收：
- 关闭后进入瀑布流，静置不滚动；手动滑动停止后等待 10 秒，也不恢复自动滚动。
- 从大图返回、重新进入瀑布流或重启应用后，仍保持关闭。
- 重新开启后，原有自动滚动和手动滑动后的暂停、恢复逻辑正常。

## 2. 保存 SMB 后，浏览时可选择子目录

当前痛点：要在保存 SMB 时指定照片目录，浏览时不能直接切换子目录。希望保存一次连接，在浏览时按需选择不同相册，无需编辑连接或为每个相册新建配置。

验收：
- 保存 SMB 共享或某个父目录后，打开该来源即可在浏览界面选择子目录，支持逐级进入和返回上级。
- 例如保存 `照片/` 后，能浏览 `照片/旅行/京都/`，再切换到 `照片/家庭/`，瀑布流随所选目录刷新。
- 切换目录不覆盖原来保存的起始目录，不要求重复输入凭据；仍可浏览原起始目录。

## 后续排查入口

以下路径相对于 `composeApp/src/commonMain/kotlin/com/alpha/showcase/common/`：

- 瀑布流设置与滚动：`ui/settings/WaterfallView.kt`、`ui/play/WaterfallScreen.kt`、`ui/play/WaterfallAutoScrollPauseState.kt`。
- SMB 配置与目录选择：`ui/config/SmbConfigPage.kt`、`ui/dialog/NetworkFolderPickerDialog.kt`、`ui/dialog/NetworkFolderPickerViewModel.kt`、`repo/SmbSourceRepo.kt`。可先评估能否复用已有目录选择器。
