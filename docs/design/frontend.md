# PILLBOX 前端设计规范

适用于 Android 端的今日、药盒、经期、专注和设置。新页面从 `PillboxTheme` 读取字体、形状和颜色。共用样式在 [主题](../../core/designsystem/src/main/java/com/pillbox/core/designsystem/theme/Theme.kt) 和 [颜色](../../core/designsystem/src/main/java/com/pillbox/core/designsystem/theme/Color.kt) 中维护，基础控件见 [component](../../core/designsystem/src/main/java/com/pillbox/core/designsystem/component)。

## 页面顺序

用户先核对日期和对象，再操作，最后在原处确认结果。摘要与详情读取同一份记录。页面用系统安全区内的可滚动内容承载卡片，底部四个入口常驻，最后一项操作能完整滚到导航栏上方。

| 入口 | 优先显示 | 记录或设置反馈 |
| --- | --- | --- |
| 今日 | 本地今天、药片和打卡，再看经期和专注摘要 | 记录后原处显示实际服用时间和独立撤销，历史补记写入选定计划日 |
| 药盒 | 当天药片类型、计划日、提醒入口和本板进度 | 区分未来计划、未记录、已服用。提醒时间、开关和系统投递异常分别呈现 |
| 经期 | 月历、选中日期与出血实录，快记入口直达四组操作 | 实录用实线或实色带，估算用虚线、文字和依据。未填写与明确选了无痛经分开统计 |
| 专注 | 剩余时间和当前可用的开始、暂停或继续操作 | 结束与取消分开。统计和历史使用已结算的会话 |
| 设置 | 锁屏内容预览和隐私开关 | 默认显示通用提醒。清除数据单独分区，确认前说明影响范围 |

## 视觉基准

| 用途 | 主题值 | 用法 |
| --- | --- | --- |
| 页面与容器 | `BackgroundTop` #FFF9FC → `BackgroundBottom` #F0F2FF，`Surface` #FFFFFF | 页面共用背景，卡片和弹窗用白底。分隔线用 `Divider` |
| 主文与说明 | `OnSurface` #211522，`OnSurfaceVariant` #534957，`OnSurfaceMuted` #665966 | 正文、辅助说明、空项从强到弱。可点文字用 `Accent` #824363 |
| 主操作 | `Action` #EACFE5 配 `OnAction` #411D34 | 记录、保存、确认。取消用文字按钮 |
| 经期选中 | `PeriodContainer` #FBE5F0 配 `PeriodOnContainer` #81365D | 配 `Period` #99456E 的 2 dp 描边和选中语义 |
| 专注 | `FocusAction` #D0D9FF 配 `OnFocusAction` #182851 | 计时主操作。辅助强调用 `Focus` #3656AF |
| 异常 | `MaterialTheme.colorScheme.error` | 同时给出具体原因和恢复动作，区分写入失败、通知权限和系统排期失败 |

系统字体随设置缩放。下表的数值为字号／行高，单位 sp。普通卡片优先用标题和正文层级，突出数字留给时间、药片粒序等核心信息。

| 层级 | Compose 样式 | 字号／行高 |
| --- | --- | --- |
| 页面标题 | `headlineLarge` | 30／36 |
| 关键结果、弹窗与快记标题 | `headlineMedium`、`titleLarge` | 22／30、20／28 |
| 分组、记录日期 | `titleMedium` | 17／24 |
| 正文、辅助说明 | `bodyLarge`、`bodyMedium`、`bodySmall` | 16／24、14／20、12／18 |
| 选项、次级操作 | `labelLarge`、`labelMedium` | 14／20、12／16 |
| 时间编辑数字 | `displaySmall` | 34／40 |

## 组件与间距

- 页面左右各留 12 dp，卡片间隔 12 dp。使用 `PillboxCard` 和 `shapes.large` 的 28 dp 圆角。卡片内边距 16–20 dp，标题和说明间隔 4 dp，同组控件间隔 8 dp。分区可用留白或细分隔线。
- 页面主操作用 `PillboxPrimaryButton`，最小高度 52 dp。跳转可用 `PillboxSecondaryButton`。按钮文字水平、垂直居中。用最小高度和内容内边距容纳换行，交互区域至少 48 × 48 dp。
- 同组互斥选项等宽，使用 `shapes.small` 的 14 dp 圆角。按最长标签、系统字号和剩余宽度计算列数。四档按四列、两列、单列降级，三档按三列或单列排布。缩短可见文案时，读屏仍提供字段名和完整取值，例如「精力，一般」。
- 使用 Material 线性图标。装饰图标由旁边的文字表达含义，独立图标按钮提供动词和对象，例如「记录今天的症状」。选中、禁用、错误和键盘焦点分别可辨。插画可在窄屏让位给操作。
- 月份跳转复用 `YearMonthPickerButton` 或 `YearMonthPickerDialog`。日期按设备本地日历展示，跨年要显示年份。月历七列空间不足时，星期和日期一起横滑，选中列保持可见。
- 应用内编辑弹窗采用白底、大圆角和一个明确的确认动作。数字字段使用 `shapes.medium` 的 18 dp 圆角，标明单位和范围。保留输入草稿，取消、返回或点外部丢弃草稿。键盘弹出后正文可滚动，错误文案靠近输入区。

## 操作与验收

1. 先确认保存方式。即点即存的快记直接显示选中态和清除入口。需要确认的提醒时间区分「保存时间」与「保存并开启」。展示已保存的时间时，同时说明开关状态。
2. 核对入口、空态、填写结果、撤销或取消、非法输入和恢复。变更记录后，当前操作区保持可见。权限或排期失败时保留已保存的设置，提供对应的恢复入口。
3. 在同一合成样本和视口对比三种布局，记录选择依据。实现后在原视口和 320 dp 宽、2.0 倍字号下复验。检查最长文案、末行、弹窗键盘、返回路径与安全区域。
4. 用 Compose 测试检查触控尺寸、焦点、单选组、开关和禁用语义。再用 TalkBack 核对朗读顺序、字段名、当前值和错误提示。记录设备、系统版本、实测结果与待验项。截图只使用合成数据。

## 快记与提醒的布局评选

三版都用 2026 年 12 月 28 日的合成记录。在 1080 × 2400 px、420 dpi 下，先记录轻度痛经和情绪平稳，精力与睡眠留空，再把每日提醒从 21:00 改到 20:45。重点比较核对日期、连续填写、修改分钟和判断开关状态的成本。

| 方案 | 经期快记 | 服药提醒 | 评选 |
| --- | --- | --- | --- |
| A 平铺分组与数字编辑 | 顶部显示完整日期，右侧切换年月。四行分组各自带等宽选项 | 居中弹窗，时、分两列可直接键入或逐格增减 | **快记采用**。两次点选完成两项记录，空项同时可见。提醒若只使用箭头从 21:00 改到 20:45，至少要点 16 次 |
| B 摘要列表与表盘 | 每行显示名称和当前值，点开以后选择 | 使用主题色双圈表盘，先选小时再选分钟 | 收起时便于浏览，连续填写要重复展开，9 点与 21 点仍在同一方向 |
| C 分步填写与滚轮 | 每次展示一个字段，可跳过，最后核对 | 底部面板并排滚动小时和分钟，另设键盘输入入口 | **提醒采用**。滑动可跨多分钟，键盘可直达准确时间。分步快记需要回看才能核对空项 |

### 提醒时间的交互依据

下表依据公开产品说明和平台指南。首轮实现在时间上下放置四个微调箭头，键盘入口依靠说明文字提示。第二轮选择 C 的滚轮布局，并保留直接输入。

| 参考 | 公开资料中的做法 | PILLBOX 采用的规则 |
| --- | --- | --- |
| [三星 Galaxy 时钟](https://www.samsung.com/ae/support/mobile-devices/how-can-i-create-and-modify-alarms-on-my-samsung-galaxy-device/) | 分别上下滚动选择小时和分钟 | 两列独立滑动，当前时间在同一行对齐，邻近数字可点选 |
| [Google 时钟](https://support.google.com/clock/answer/2840926?hl=zh-Hans) | 点当前时间编辑，可以拨动指针或输入数字，开关单独控制 | 时间整行可点，保留开关和数字输入 |
| [Apple 选择器指南](https://developer.apple.com/design/human-interface-guidelines/pickers) | 滚轮可配合键盘录入 | 用带文字的按钮切换输入方式，两种方式共享同一时间草稿 |
| [Apple 健康用药](https://support.apple.com/zh-cn/guide/iphone/iph811670c81/ios) | 编辑用药定时与记录实际用药各有入口 | 修改提醒只更新设置，打卡记录保留实际时间 |

底部面板用一条浅色选中带串起时、分两列。每行至少 52 dp，滑动停止后按中心行吸附，滚动期间暂停保存。点相邻数字可微调。时间按 24 小时制独立选取，分钟从 59 转到 00 时保留当前小时。键盘模式先选中小时，按「下一步」进入分钟。无效输入显示可用范围，修正后可以保存或切回滚轮。

### 实现参考

| 记录轻度痛经和情绪平稳 | 修改每日提醒 |
| --- | --- |
| ![两项已选，精力与睡眠未填写](../screenshots/quick-reminder/quick-result.png) | ![24 小时制，分列输入小时和分钟](../screenshots/quick-reminder/reminder-edit.png) |

| 验收路径 | 对照截图 |
| --- | --- |
| 今日 → 快速记录 → 记录症状 | [入口](../screenshots/quick-reminder/quick-entry.png) · [空态](../screenshots/quick-reminder/quick-empty.png) · [窄屏填写结果](../screenshots/quick-reminder/quick-large.png) |
| 药盒 → 每日提醒 → 修改 | [入口](../screenshots/quick-reminder/reminder-entry.png) · [无效分钟](../screenshots/quick-reminder/reminder-invalid.png) · [保存后](../screenshots/quick-reminder/reminder-result.png) · [窄屏滚轮](../screenshots/quick-reminder/wheel-large.png) · [窄屏输入](../screenshots/quick-reminder/reminder-large.png) |

截图来自 Android 15 模拟器 `pillbox9_api35`（API 35，AE3A.240806.043）。普通视口为 1080 × 2400 px、420 dpi、字号 1.0，窄屏为 840 × 1820 px、420 dpi、字号 2.0。使用固定日期、内存记录和模拟通知调度器。

- 快记首次填写前后各选项位置稳定。窄屏下痛经按两列排布，底部内容可滚动查看。读屏描述保留完整字段与取值。
- 提醒时间复验了滑动、点选、键盘切换、取消和首次开启。分钟填入 65 时，键盘上方同时显示范围和禁用的保存按钮。有效时间保存后回到提醒卡。
- 读屏语义、键盘焦点和触控目标通过 Compose 节点检查。真机 TalkBack 朗读、不同厂商输入法及实际锁屏投递仍待验证。
