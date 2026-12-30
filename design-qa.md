# 悬浮底部导航复验

[三版方案与选用理由](docs/design/frontend.md#底部导航选稿) · [模拟器录屏](docs/screenshots/bottom-bar/navigation.mp4) · [跨栏中间帧](docs/screenshots/bottom-bar/mid.png) · [磨砂底栏](docs/screenshots/bottom-bar/focus.png)

[按住「经期」](docs/screenshots/bottom-bar/pressed.png) · [拖动中](docs/screenshots/bottom-bar/drag.png) → [松手切页](docs/screenshots/bottom-bar/release.png) · [窄屏焦点](docs/screenshots/bottom-bar/keyboard-large.png) · [窄屏末行](docs/screenshots/bottom-bar/end-large.png)

Android 15 模拟器 `pillbox9_api35`（API 35，AE3A.240806.043），420 dpi，动画倍率 1.0。常规屏 1080 × 2400 px、字号 1.0，窄屏 840 × 1820 px、字号 2.0。两组使用相同的 2026 年 12 月 7 日合成数据，未建药板、无出血记录和专注历史。

对照参考视频 7.2 秒附近的快速切换，滑块宽度从约 142 px 拉到 199 px，随后回缩。复验录屏为 720 × 1600 px，可看 6.6–8.2 秒的往返拖动和 8.6–9.0 秒从「专注」点到「今日」的切换。按滑块中线两端估算，后者从约 162 px 拉到 226 px，再回到 162 px。两段的最大宽度都约为静止宽度的 1.4 倍。

| 发现 | 调整与复验 |
| --- | --- |
| 按住未选入口出现矩形，第一版滑块平移时宽度不变 | 按压缩放图文，滑块随手指横移，快速跨栏时拉伸，按住不动时收回。往返拖动保留当前页，松手只导航一次，取消归位。截图测试覆盖四角、连续底色、拉伸比例和中途反向 |
| 切页时两页文字短暂重叠，过早隐藏旧页又会闪空 | 在新页进入布局时隐藏旧栏正文。检查切换开始的连续五帧，每帧只显示一页。录屏中「今日 → 药盒」「经期 → 专注」「专注 → 今日」均未再观察到重影和空白帧 |
| 长页在底栏上方截断，补上背景后手势区又出现残字 | 正文延伸至底栏背后，在系统安全区前淡出。Android 12 及以上模糊胶囊内的背景，旧版提高底色不透明度。用红蓝色块验证模糊混色，滚到底后背景清空，末项停在底栏上方 |
| 窄屏双倍字号时，键盘焦点边框靠近标签下沿 | 调整图文上下留白。四个入口均可获得焦点，触控区域至少 48 × 48 dp，单个读屏节点包含名称、操作、Tab 角色和选中状态 |

常规屏和窄屏各通过 9 项底栏测试、1 项逐帧切换测试和 1 项滑动切页与返回测试。从「今日」滑到「经期」后可点开完整月历并返回「今日」。窄屏滚至末尾时，睡眠选项和说明完整可见。真机手感、TalkBack 实际朗读和 Android 12 以下的显示效果仍待验证。

final result: passed

# 六组选稿在 Android 上的复验

选稿和交互规则见[前端设计规范](docs/design/frontend.md)。本轮用同一组合成数据演练建板、打卡、编辑出血区间、设置倒计时和切换提醒隐私。下表每个链接都指向模拟器截图。

| 选稿 | 常规屏 | 窄屏、两倍字号 | 操作和反馈 |
| --- | --- | --- | --- |
| 今日 3 | [首次使用](docs/screenshots/selected-ui/01-home.png) | [任务列表](docs/screenshots/selected-ui/large/01-home.png) | [创建药板](docs/screenshots/selected-ui/02-create.png) → [今日可打卡](docs/screenshots/selected-ui/03-saved.png) |
| 今日 3 · 已建板 | [未记录](docs/screenshots/selected-ui/19-plan.png) → [已服用](docs/screenshots/selected-ui/20-taken.png) | [实际服用时间和撤销](docs/screenshots/selected-ui/large/20-taken.png) | [展开周历](docs/screenshots/selected-ui/22-calendar.png) · [已有出血、专注记录和提醒异常](docs/screenshots/selected-ui/24-summary.png) |
| 药盒 3 | [今日第 14 粒，已服 13 粒](docs/screenshots/selected-ui/04-board.png) | [打卡按钮](docs/screenshots/selected-ui/large/04-board.png) | [记录后](docs/screenshots/selected-ui/05-taken.png) → [提醒重试后](docs/screenshots/selected-ui/06-retried.png) |
| 经期 2 | [选中 25 日](docs/screenshots/selected-ui/08-period.png) | [周历与详情](docs/screenshots/selected-ui/large/08-period.png) | [当天没有出血记录](docs/screenshots/selected-ui/07-week.png) · [展开月历](docs/screenshots/selected-ui/11-month.png) |
| 编辑组件 2 | [编辑五天区间](docs/screenshots/selected-ui/09-editor.png) | [固定底部操作](docs/screenshots/selected-ui/large/09-editor.png) | [结束日改至 24 日](docs/screenshots/selected-ui/10-modified.png) |
| 专注 1 | [15 分钟倒计时](docs/screenshots/selected-ui/14-focus.png) | [开始专注](docs/screenshots/selected-ui/large/14-focus.png) | [留空正计时](docs/screenshots/selected-ui/12-free.png) · [输入 0 时禁用开始](docs/screenshots/selected-ui/large/13-invalid.png) · [运行中](docs/screenshots/selected-ui/15-running.png) |
| 设置 3 | [详细提醒](docs/screenshots/selected-ui/17-preview.png) | [纵向单选](docs/screenshots/selected-ui/large/17-preview.png) | [默认通用提醒](docs/screenshots/selected-ui/16-settings.png) · [清除前确认](docs/screenshots/selected-ui/18-clear.png) |

## 比对说明

- 设备为 Android 15 模拟器 `pillbox9_api35`，API 35，420 dpi。常规屏 1080 × 2400 px、字号 1.0，窄屏 840 × 1820 px、字号 2.0。截图包含系统栏。页面内容取自固定本地日期 2026 年 12 月 27 日，系统栏时钟独立运行。
- 首次使用样本不含历史记录。药盒、经期、专注和设置使用 12 月 14 日开始的药板、此前 13 条已服记录、21:00 提醒、12 月 21–25 日出血记录及两段共 45 分钟的专注。排期失败和重试使用测试替身。锁屏预览使用固定示例，不读取个人药板。
- 初版只在首次使用时显示三行任务卡，建板或记录后回到旧布局。修正后，各状态共用日期、任务卡和快捷入口。已建板的今日样本特意保留 26 日未记录，核对 27 日打卡后只更新当天药片，补记仍指向 26 日。点击顶部日期展开周历，再点「选择其他日期」进入跨月选择。
- 保留选稿的三项任务列表、药盒时间线、周历与水滴、区间月历、花瓣表盘和锁屏预览。跨年药板补充结束年份。周回顾、完整药板、历史记录等已有入口保留在主要操作下方。编辑面板保留删除和二次确认。
- 大字号下隐藏装饰图，药盒日期移入时间线，日历横向分列，编辑面板可滚动，底部按钮固定。专注输入时收起表盘，给键盘和错误提示留出空间。

## 验证范围

- 常规和大字号各走过 5 条流程并采集 18 张截图，首页修正后另测建板、打卡与撤销、混合记录及提醒异常。首轮大字号下时间线把打卡按钮挤成了细线，现已按实际内容高度排版，补充宽高至少 48 dp 的回归测试。年月和星期改用紧凑排版，避免最后一个字独占一行。
- 无障碍验证覆盖日期选中、按钮禁用、编辑焦点、提醒单选和表盘调节语义。截图完成后补充了表盘调节语义。真机 TalkBack 朗读顺序、实际通知投递和厂商锁屏样式仍待验证。
- 构建与单元测试采用 `:core:model:test :core:testing:test testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`。三个单元测试集共 273 项通过，Android Lint 报告 0 个错误、29 个警告。
- 模拟器的默认软件渲染进程曾意外退出。改用主机图形渲染后，初版的 126 项设备测试分组通过。经期 22 项，药盒、导航与底栏 22 项，今日 18 项，提醒、设置与备份 27 项，专注历史 17 项，专注与存储 20 项。专注表盘的拖动与无障碍调节分别验证为 15 → 18 → 25 分钟。
- 首页修正后复跑 54 项设备测试，包含今日 19 项、专注与存储 20 项、经期 10 项和提醒 5 项。新用例检查建板、打卡和撤销后三项任务始终可见，确认服用结果本身不可点击。两个视口各复验 3 条截图流程。

final result: passed

---

# 历史验收记录 · PILLBOX 首页方案 1

## 选稿与样本

用户比较同一组数据的三版首页，选定第 1 版。保留周历、右侧蝴蝶、浅藕色打卡按钮、药板进度和双栏摘要。主卡把粒序放在提醒时间之前，方便先核对今天对应哪一粒。主卡和底栏保留文字和形状提示。

以下为合成数据。上海本地时间 2026 年 12 月 27 日周日 21:08。优思悦第 14 粒，前 13 粒已记录，每日提醒 21:00。出血记录 12 月 21 至 25 日，专注 25 分钟和 20 分钟各一段。测试数据通过固定时钟和内存模块注入，不在安装包里预建记录。

| 选定原稿 | 模拟器首页 |
| --- | --- |
| ![方案 1](docs/screenshots/m5/reference.png) | ![未记录](docs/screenshots/m5/today.png) |

## 对照方法

- Android 15 / API 35，`pillbox9_api35`，x86_64，系统版本 `AE3A.240806.043`。使用应用原生 Compose 根节点截图，未合成状态栏或手工挪动组件。弹窗单独截取窗口。
- 原稿与应用全屏均为 977 × 1610 px，模拟器 370 dpi，字号 1.0。先看整体轮廓，再放大检查周历、文字和插图边界、按钮、摘要底缘及底栏。
- 窄屏 840 × 1820 px，420 dpi，可用宽度 320 dp，系统字号 2.0。完整流程另用 1080 × 2400 px、420 dpi 复验。

## 发现与复验

| 优先级 | 发现 | 修正与结果 |
| --- | --- | --- |
| P1 | 首次套用系统日期弹窗时，窄屏双倍字号裁切两侧日期，英文系统还显示英文表头 | 改为中文年月入口和自适应日期按钮。实测 1 至 31 日完整可读，取消后日期不变，确认按本地计划日打开药盒 |
| P1 | 新药板保存后可能停在旧的滚动位置 | 保存后返回顶部。上一板末日仍可打开当天记录，历史板隐藏换板入口 |
| P2 | 参考尺寸下，第一轮双栏卡片下沿被裁切，导航阴影过重 | 短屏减小分区间距，去掉底栏黑色投影。未记录态首屏能看到完整主按钮、进度、两张摘要和四个底部入口 |
| P2 | 初版数据与文字层级接近，卡片右下角的色带过淡 | 放大粒序和短数字，增加粉色、蓝色两层曲线，手动检查曲线没有遮挡文字 |
| P2 | 大字下七列日期和双栏摘要争用宽度 | 周历与月历允许横滑，默认定位选中列。摘要变单列，隐藏不承载数据的蝴蝶。时钟缩放后 1:00:00 完整处于刻度内 |
| P3 | 系统安全区和字形与概念图存在差异 | 保留 Android 安全区和系统字体。底栏略高于原稿。已服用时独立撤销入口占用一行，短屏继续向下滑可看完整摘要 |

## 交互与可访问性

- 连点打卡只增加一条记录，结果位置显示「已于 21:08 服用」，没有点击动作。进度从 13/28 更新为 14/28，点击独立「撤销记录」后原有 13 条记录保持不变，主视口与打卡前截图逐字节一致。
- 日期、药板和底栏使用完整语义描述，选中日期和底栏入口提供选中状态。键盘焦点可以落在跨年日期上。日期、月份、进度、补记与筛选控件通过 48 dp 触控目标断言。
- 三个标签页共享年月选择器。经期沿用完整月历，出血范围用实色带，估算使用虚线。专注保留模式和时长选择，设置保留清除确认。完整月历与附加选项在短屏需要滚动。

| 已服用 | 未建药板 | 药盒 |
| --- | --- | --- |
| ![服用结果](docs/screenshots/m5/taken.png) | ![未建药板](docs/screenshots/m5/setup.png) | ![药盒进度和记录](docs/screenshots/m5/medbox.png) |

| 经期 | 专注 | 设置 |
| --- | --- | --- |
| ![经期](docs/screenshots/m5/period.png) | ![专注](docs/screenshots/m5/focus.png) | ![设置](docs/screenshots/m5/settings.png) |

| 双倍字号首页 | 向下滚动后的摘要 | 一小时专注 |
| --- | --- | --- |
| ![今日](docs/screenshots/m5/today-large.png) | ![摘要](docs/screenshots/m5/tiles-large.png) | ![专注](docs/screenshots/m5/hour-large.png) |

| 双倍字号选择日期 | 双倍字号选择年月 |
| --- | --- |
| ![日期](docs/screenshots/m5/date-large.png) | ![年月](docs/screenshots/m5/month-large.png) |

[集成测试和设备范围](docs/acceptance/timer-reminders-month-navigation.md)

final result: passed
