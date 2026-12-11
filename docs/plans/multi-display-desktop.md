# 多显示器桌面计划

状态：两期均已实现（2026-12-11 立项）。本文是 ASL 的工作计划；每完成一项就更新本文的状态，
完成后的行为写进对应的用户文档和架构文档，本文只保留计划与验证记录。

## 目标

像 macOS / Windows 一样使用两块屏幕（平板内置屏 + 外接显示器）：

1. 插上外接显示器时，按用户选择的组合**自动启动**。
2. 支持三种组合：
   - **两块都是 ASL 桌面**：鼠标互通，窗口可拖到另一块屏。
   - **一块 ASL 桌面 + 一块 Linux 全屏桌面**：鼠标互通。安卓窗口和 Linux 窗口属于不同系统，不能互相拖。
   - **Linux 扩展屏**：一个 Linux 桌面横跨两块屏，Linux 看到两台显示器，窗口可在两块屏之间拖动。
3. 高分辨率屏上的整屏 Linux 桌面按屏幕密度缩放，不再是 1 倍的小字小图标。

## 现状（2026-12-11 在 OPPO OPD2409 + DELL S2725QS 4K 上实测）

| 能力 | 状态 |
| --- | --- |
| 两块屏同时运行 ASL 桌面 | 已支持：每块屏一个工作区，共享 HOME 租约（`DesktopSessionRegistry`、`DesktopHomeRoleLease`） |
| 鼠标跨屏 | 已支持：`PointerEdgeCrossing`，按「设置 → 显示器排列」（`DisplayArrangement`） |
| 窗口跨屏拖动（ASL 桌面之间） | 已支持：标题栏拖到相邻边缘松手（`WindowEdgeDrag`），落地后由目标工作区接管并出现在它的任务栏 |
| ASL 桌面 + Linux 全屏桌面 | 手动可用：在没有 ASL 桌面的屏上从「应用」打开 Linux 桌面条目，会全屏打开 |
| 插上自动启动 | 只能在外接屏启动 ASL 桌面（布尔设置 `startDesktopOnExternalDisplay`，`ExternalDisplayDesktopAutoStart`） |
| Linux 扩展屏 | 不支持：X 服务器只有一个 CRTC / 输出，整屏输出显示整个根窗口 |
| 4K 上的 Xfce | X 服务器已是 192 DPI，但整屏桌面由 xfsettingsd 发布 XSettings（缩放 1），界面仍是 1 倍 |

## 第一期：插上自动启动 + 组合选择 + 整屏桌面缩放（只改 ASL）

### 1.1 设置模型

用一个「插上显示器时」设置替换布尔值 `startDesktopOnExternalDisplay`（按 AGENTS.md 直接替换，不保留迁移层）：

- 外接屏：`不启动` / `ASL 桌面` / `Linux 桌面`
- 内置屏：`保持不变` / `ASL 桌面` / `Linux 桌面`
- Linux 桌面：选择一个环境中的整屏桌面条目（`X-MagicDesk-GraphicsMode=desktop`，如 Ubuntu Xfce）
- 两块都选 Linux 时：`各自独立` / `扩展（同一个 Linux 桌面）`（第二期实现后可选）

存放在 `MagicDeskSettings.Values`（`desktop.json` 的 `settings`），设置界面放在「会话」分组原开关的位置；
字符串覆盖全部 8 个语言。

### 1.2 启动编排

`ExternalDisplayDesktopAutoStart` 改为按设置编排：

1. 只有外接屏「到达」才触发（与现在相同）；锁屏时等解锁后再执行。
2. 先处理外接屏，再处理内置屏；Desktop 启动门一次只允许一个启动，前一个完成回调后再启动下一个。
3. ASL 桌面：沿用 `DesktopOperations.showDesktop`（内置屏即手机桌面）。
4. Linux 桌面：复用 `launch_desktop_entry` 的路径（`ApplicationEntryLauncher.present/launch`，`FULLSCREEN`，
   目标为该显示器）。它是共享服务，不获取 HOME，也不要求 ASL 桌面。
5. 已在运行的桌面或会话不重复启动；失败记录到 `CompatibilityDiagnostics` 和自动化事件日志。

### 1.3 整屏 Linux 桌面的缩放

整屏 X11 桌面启动时按所在显示器的界面缩放（`HostedUiScale`）传入工具包整数缩放
（`GDK_SCALE`，配合 `GDK_DPI_SCALE` 避免字体二次放大），优先级高于桌面自己的 XSettings 守护进程。
不修改 ShrootKit 安装配方。上机确认 Xfce 面板、窗口和字体比例正确。

### 1.4 验证

- 单元测试：设置序列化与默认值、启动编排（各组合、锁屏延后、启动失败、显示器中途拔出）。
- 平板实机：三种第一期组合各插拔一次；锁屏插入后解锁；拔出后再插入；4K 上 Xfce 缩放截图对比。
- 只在功能完成并验证后提交推送到 fork 的 `develop`。

## 第二期：Linux 扩展屏（X 服务器 + 宿主）

X 服务器改动在 `vendor/magicdesk-x11`（fork：`springkill/magicdesk-x11`，ASL 子模块改指向 fork）。

### 2.1 X 服务器（lorie）

- RandR 从一个 CRTC / 输出扩展为 N 个：每个整屏输出可带一个「显示器矩形」（根坐标），
  屏幕尺寸为所有矩形的外接矩形；每个 CRTC 用 `lorieCvt` 生成该屏的模式，设置物理尺寸与主显示器。
  RandR 的显示器列表与 Xinerama 已由 CRTC 推导，Xfce 面板和最大化会按两台显示器处理。
- 新输出命令（暂名 `LORIE_OUTPUT_MONITOR`）复用现有 `viewport` 字段携带矩形；为空时保持现在的单屏行为。
- 取消「第一个输出 / 第一个 CRTC」的硬编码（屏幕尺寸、DPI、Present）。
- 渲染：整屏输出按自己的矩形裁剪根窗口；输入坐标加上矩形偏移。光标沿用「最后收到指针输入的输出」。

### 2.2 宿主（ASL）

- 新的扩展桌面协调者：从 `DisplayArrangement` 得到两块屏的位置，归一化后为每块屏打开一个整屏
  `X11Activity`，并给各自的输出设置矩形；重连时重放。
- 扩展模式下固定会话的密度与刷新率所有者，避免焦点在两块屏间切换时来回改 DPI。
- 扩展桌面的鼠标由 X 服务器接管：显示某个显示器的查看器持有 Android 指针捕获，相对移动在 X 根窗口内跨显示器，光标由 X 服务器画进画面；拖动窗口也能跨屏。其他布局仍用 `PointerEdgeCrossing`。

### 2.3 已知风险

- 两块屏密度不同（316 / 320 dpi，尺寸不同），X 只有一个全局 DPI；两屏会得到同一缩放。
- Present / vsync 目前只有一个全局时钟；两块屏刷新率不同可能有轻微抖动。
- 根窗口为两块屏的外接矩形，高度不同时会有一块空白区域（RandR 会把指针限制在显示器内）。
- 布局变化会重新分配根窗口（约 70 MB），只在插拔或排列变化时发生。

### 2.4 验证

- X 服务器原生测试：多 CRTC 布局、增删输出、视口输入映射。
- 宿主单元测试：排列归一化、矩形分配、重连重放。
- 平板实机：Xfce 扩展到两块屏，`xrandr --listmonitors` 显示两台；面板、最大化、窗口拖到另一块屏、
  鼠标跨屏、拔出外接屏后回到单屏。

## 进度

| 项 | 状态 |
| --- | --- |
| 1.1 设置模型 | 完成：`DisplayConnectionLayout`，设置「接入显示器时」 |
| 1.2 启动编排 | 完成：外接屏先、内置屏后；Linux 走 `LinuxDesktopDisplayLaunch`；拔出显示器时整桌面查看器分离（会话保留） |
| 1.3 整屏桌面缩放 | 完成：整屏会话按启动显示器传 `GDK_SCALE`（≥1.25 进位）；平板与 4K 上 Xfce 图标、面板、字体比例正确 |
| 1.4 第一期验证 | 进行中：平板上用叠加显示器验证了 Linux+桌面、桌面+桌面、锁屏插入后桌面+Linux；拔出后 Linux 查看器不再盖住内置屏 |
| 2.1 X 服务器多显示器 | 完成：`LORIE_OUTPUT_MONITOR`（fork `springkill/magicdesk-x11`）；根窗口为各显示器外接矩形，槽 0 为根 CRTC，其余为 `MAGICDESK-n`；输入映射到显示器矩形；原生测试覆盖布局与输入映射 |
| 2.2 宿主扩展桌面 | 完成：设置「Linux 扩展桌面（跨两块屏）」；`X11ExtendedDesktop` 按排列为每块屏的整屏查看器分配显示器，外接屏为主显示器并拥有密度；会话已运行时保留现有查看器，只给缺少查看器的屏补开 |
| 2.4 第二期验证 | 完成（叠加显示器 + 内置屏；DELL S2725QS 4K + 内置屏：并排两台、窗口在 4K 上正常显示）：`xrandr --listmonitors` 两台且位置跟随排列；鼠标跨屏后 X 指针进入另一台；最大化只铺满当前显示器；拔出后回到单屏且会话保留；再插入后两屏各一个查看器 |

### 第二期已知限制

- 宿主渲染器单边最大 8192 像素：排列的外接矩形超过时不扩展（保持单屏）；客户端自行 `xrandr --fb` 超过 8192 会断开会话。
- 排列中两块屏不相邻（例如中间隔着另一台）时按左到右排成一行。
- 按住鼠标键时不能把 X 窗口拖到另一块屏：Android 的跨屏指针只在悬停时移动。
- 扩展时显示器位置由宿主排列决定：客户端（例如 Xfce 的 xfsettingsd 恢复已保存的显示配置）移动或缩放
  显示器、改根窗口尺寸的 RandR 请求会失败。xfsettingsd 仍会在布局变化后清除 RandR 主显示器，并在接入
  新输出时弹出它自己的「显示」对话框（可在 Xfce「显示 → 高级」里关闭接入新显示器时的操作）。
- 输出名跟随查看器槽位：先连接的查看器得到 `screen`，Xfce 按输出名保存的壁纸等设置可能在重插后互换。
- 两块屏共用一个 X DPI 与一个 Present 时钟（见 2.3）。
