# Android 界面复验

## 经期状态摘要

用户选定标题右侧的「记症状」文字和箭头，沿用「记录开始日」的操作样式。四项状态保留等宽列与分隔线，空值用短横线减少重复文案。读屏语义仍区分「未填写」和明确记录的「无痛经」。

Android 15 模拟器用同一天的合成数据复验了[四项未填](docs/screenshots/period-summary/symptoms-empty.png)、[只填写痛经](docs/screenshots/period-summary/symptoms-partial.png)和[窄屏两倍字号](docs/screenshots/period-summary/large.png)。常规视口 7 项测试通过，窄屏复测了记录与清除、文字大小及 48 dp 触控区。Android 17 真机已核对填满四项时的排版，未写入测试记录，也未实测 TalkBack。

## 彩色入口图标

在 Android 15 模拟器上用合成记录检查今日卡片、快速记录、健康知识和设置入口。约 375 × 817 dp、1.1 倍字号下，三张卡片和操作可在首屏看到。320 × 640 dp、2.0 倍字号下，卡片转为单列，滚动可到达下方操作。保留 H4 按钮。

40 项界面回归测试和 252 项单元测试通过。Debug Lint 有 36 条警告，未发现错误。Android 17 真机已覆盖安装并确认主界面在前台。未在真机上写入测试记录或实测 TalkBack。

## H4 浅底按钮

使用 Android 15 模拟器和合成记录复验今日、药盒、经期、专注四个入口。常规视口为 1220 × 2656 px、520 dpi、1.1 倍字号。窄屏为 320 × 640 dp、2.0 倍字号。对照用户选定的 H4，检查初始状态、打卡后、更正记录、专注暂停、未建板及跨日错误。

- 两种视口下，浅底按钮的文字中心与触控区中心在水平和垂直方向均相差不超过 1 px。触控范围至少 48 × 48 dp。窄屏大字下专注操作分行显示。
- 19 项 Android 测试通过，其中标题和操作尺寸又在窄屏复测。覆盖了打卡、撤销、跨年更正、症状记录、无效时长、暂停恢复和提醒重试。252 项单元测试通过，Debug Lint 为 0 错误、36 条警告。
- 25113PN0EC（Android 17）覆盖安装调试版并启动成功。真机核对了专注页的播放图标、文字位置和浅底，未在真机上写入测试记录或实测 TalkBack。真机截图仅留在本地。

## 四个主页面的标题与操作

沿用现有布局和插画，用同一组 2026 年 12 月 7 日的合成记录在 Android 15 模拟器复验。常规视口约 375 × 817 dp、字号 1.1 倍，窄屏为 320 × 640 dp、字号 2.0 倍。

- 窄屏下「月度回顾」曾将经期标题下推 3 px。改为顶端对齐后，四页标题均为 28 sp、单行且没有溢出，首行基线偏差不超过 1 px。
- 核对了未建板、服药打卡与更正、跨日错误、症状记录和专注暂停。主操作、次操作与文字操作抽测均为 16 sp，触控区域至少 48 × 48 dp。大字号下「继续」与「结束并计入」分行显示。
- 84 项导航和业务流程测试及新增的按钮检查通过，另在窄屏复验了标题、按钮和底栏焦点。252 项单元测试通过，Debug Lint 为 0 错误、36 条警告。Android 17 手机已覆盖安装调试版，截图及布局测量来自模拟器。真机 TalkBack 朗读未验证。

## 今日页三卡布局

将用户选定的融合稿（850 × 1850 px）与 Android 15 模拟器截图（1220 × 2656 px、520 dpi、约 375 × 817 dp、字号 1.1 倍）等宽并排比较，并放大核对任务区。固定日期为 2026 年 12 月 31 日，使用内存中的合成记录。系统状态栏与手势区由设备绘制。

- [未记录](docs/screenshots/today-cards/ready.png)与[打卡后](docs/screenshots/today-cards/taken.png)保留原日期字体、蝴蝶、周历和底栏。三张白卡没有投影，间距为 10 dp。药盒占整行，提醒文字与图标可一起点击。主按钮可见高度为 44 dp，触控区域至少 48 dp。实际时间取代原按钮，撤销放在上方，连点不会误撤销。
- [未建板](docs/screenshots/today-cards/empty.png)可建板，另外两张卡仍可用。[跨午夜操作](docs/screenshots/today-cards/error.png)显示日期变化提示，不写入昨天。错误提示会增加卡片高度，底部操作可滚动到导航上方。
- 首轮在 320 dp、2 倍字号下发现滚动列内的摘要没有高度。改为先测量内容，仅在双列时用剩余空间对齐底部操作。[窄屏首屏](docs/screenshots/today-cards/large.png)与[滚动后](docs/screenshots/today-cards/large-actions.png)可见药片类型、出血摘要、专注时长和操作。
- 加宽系统字形后，跨日时间的段落曾超出文本容器。按文字固有宽度测量后，同年跨日时间保持完整一行。Compose 测试覆盖提醒状态语义、键盘焦点、日期选择、触控尺寸及打卡撤销。实体手机的 TalkBack 朗读尚未验证。

验证结果（final result: passed）。Android 15 模拟器在 750 × 1634 px、320 dpi、1.0 倍字号下分组通过 34 项今日与存储恢复测试、6 项经期与药盒及提醒测试。原手机分辨率下另复验其中 5 项。软件渲染时模拟器进程中断，改用主机显卡后完整跑完两组。单元测试 252 项通过，Debug Lint 为 0 错误、36 条警告。

## 与主分支底栏合并后的复验

保留「有时」名称、桌面图标、通用锁屏提醒和跟手拖动底栏。只从待合并文件构建，不包含其他分支的应用更新功能。Debug 应用与测试 APK 均构建成功，276 项单元测试和 157 项 Android 测试全部通过，应用 Lint 为 0 错误、24 条警告。

Android 15 模拟器在 375 × 817 dp、1.1 倍字号下复验四个页面。另在 320 × 640 dp、2 倍字号下复验 11 项底栏与导航用例和专注回顾大字号用例。下列截图均使用合成数据。

- [今日](docs/screenshots/journal-home/home.png)的跨日时间和铃铛位置不变。从底栏拖至经期后可切换周历，再返回首页。检查连续五帧，每帧只显示一个页面。
- [药盒](docs/screenshots/journal-medbox/entry.png)用 12 月 30 日第 2 粒的样本，核对[标记后](docs/screenshots/journal-medbox/taken.png)的时间、更正入口和本板进度。另测[服药日历](docs/screenshots/journal-medbox/calendar.png)及[未建板](docs/screenshots/journal-medbox/empty.png)。
- [经期](docs/screenshots/journal-period/entry.png)打开[状态快记](docs/screenshots/journal-symptoms/entry.png)，点选、清除并关闭面板后选中日期不变。
- [专注](docs/screenshots/journal-focus/entry.png)首屏保留表盘和今日记录。滚到底时，[周视图](docs/screenshots/journal-focus-review/week.png)的「定位日期」和[月视图](docs/screenshots/journal-focus-review/month.png)最后一条记录位于底栏上方。

合并前的专注回顾在 Android 17 模拟器按小米实测参数（1220 × 2656 px、520 dpi、1.1 倍字号）预览。合并底栏后的整包、TalkBack 朗读和真实锁屏通知投递仍待在实体手机上复验。

## 专注回顾

[选稿与范围](docs/design/frontend.md#专注回顾)限定在「今日专注」以下。Android 15（API 35）模拟器使用固定日期 2026 年 12 月 31 日和内存中的合成记录。常规视口 375 × 817 dp，字号 1.1 倍。将选稿与实测截图按相同宽度并排比较。

| 场景 | 复验结果 |
| --- | --- |
| [首屏](docs/screenshots/journal-focus-review/entry.png) | 仍显示山湖表盘、花瓣、计时模式、时长、开始按钮和今日记录。点击「查看记录」可定位到最近记录。 |
| [周选稿](docs/screenshots/journal-focus-review/week-ref.png)与[周视图](docs/screenshots/journal-focus-review/week.png) | 按用户指定改用[同一组胶囊按钮](docs/screenshots/journal-focus-review/switch.png)。12 月 21–27 日依次为 25、15、50、0、45、20、25 分钟，合计 3 小时、7 段、6 天。23 日展开两段，24 日空轨道。 |
| [月选稿](docs/screenshots/journal-focus-review/month-ref.png)与[月视图](docs/screenshots/journal-focus-review/month.png) | 12 月共 8 小时 30 分钟、19 段、14 天。23 日明细与周视图一致，09:10–09:35、14:20–14:45 各 25 分钟。统计说明收在标题旁，当前月禁用向后翻月。 |
| [更多操作](docs/screenshots/journal-focus-review/menu.png)与[定位失败](docs/screenshots/journal-focus-review/failure.png) | 返回键收起菜单。定位没有记录的 24 日显示错误，取消后仍选中 23 日。删除需再次确认。 |
| [空周](docs/screenshots/journal-focus-review/empty.png)与[空月](docs/screenshots/journal-focus-review/empty-month.png) | 空数据仍可切换周月，未来日期不可选。没有历史时隐藏定位入口。 |
| 320 × 640 dp，字号 2.0 倍 | [周汇总](docs/screenshots/journal-focus-review/large-week.png)将段数和天数成组换行，横条移至日期下方。[月历](docs/screenshots/journal-focus-review/large-month.png)可横向浏览，保留星期范围与左右箭头。[当日明细](docs/screenshots/journal-focus-review/large-month-records.png)和[更多菜单](docs/screenshots/journal-focus-review/large-menu.png)可滚动到达。 |

复验中修正了常规字号的月累计换行、两倍字号的周累计断行和明细按钮可能缩至 40 dp 的问题。Compose 测试检查选中状态、日期与记录的读屏描述以及周月按钮、日期行和更多操作的 48 dp 触控目标。闰年 2 月的最后一周测试先纵向滚动，再横向定位日期。未在实体手机上复验，也未使用 TalkBack 人工试听。

本轮本地检查覆盖 276 项单元测试、44 项 Android 回归测试及 9 项本地截图和交互用例，全部通过。包括跨午夜、跨年、闰日、暂停后切换周期、倒计时只结算一次、零秒记录、更正与删除后的同步。调试包和测试包均构建成功。专注模块 Lint 无问题，应用 Lint 为 0 错误、33 条警告。在同一模拟器用上一版「PILLBOX 验收」覆盖升级到新版，核对 APK 哈希值，启动后通过底部「专注」进入，向下滚动、切换至月历并选中 23 日，空日明细正常展开。

## 专注页山湖表盘

[选稿](docs/screenshots/journal-focus/reference.png)沿用原表盘，水彩只放在表盘下部。[设计说明](docs/design/frontend.md#专注页山湖表盘)记录了选稿与实现的取舍。合成日期为 2026 年 12 月 30 日，上午 09:10、下午 14:20 各完成 25 分钟，再开始一段 25 分钟的专注。

在 Android 15（API 35）模拟器上把选稿和 [375 × 817 dp、1.1 倍字号的首屏](docs/screenshots/journal-focus/entry.png)按相同宽度对照。第一次复验发现时长选项受到笔触图片宽度影响而换行，改成等宽分栏。再根据安全区内的可用高度调整表盘，保留系统栏后两段记录均完整可见。

| 场景 | 复验结果 |
| --- | --- |
| 计时 | [剩余 13:42](docs/screenshots/journal-focus/running.png)时[暂停](docs/screenshots/journal-focus/paused.png)，两分钟后仍为 13:42。继续到点后[累计 75 分钟](docs/screenshots/journal-focus/completed.png)。[自由计时](docs/screenshots/journal-focus/free.png)留空可正计时。 |
| 四瓣指针 | 固定业务时钟，分别在待机、计时、暂停时将界面时钟推进 3 秒。逐两像素采样表盘区域，前两组差异仅出现在指针周围，暂停组未发现差异。 |
| 历史和异常 | 从[无记录](docs/screenshots/journal-focus/empty.png)开始，7 秒后结束，显示[实际秒数](docs/screenshots/journal-focus/seconds.png)。「查看记录」定位到[历史会话](docs/screenshots/journal-focus/history.png)。模拟[保存失败](docs/screenshots/journal-focus/failure.png)，重试后提示消失，时段没有重复。 |
| 屏幕与字号 | [360 × 640 dp](docs/screenshots/journal-focus/short.png)保留四列。[320 × 640 dp、2 倍字号](docs/screenshots/journal-focus/large.png)下改为两列，可开始、暂停、继续并结束，主要操作触控区域至少 48 × 48 dp。 |

本次检查通过 276 项单元测试、89 项界面测试（专注与年月导航 43 项、经期与存储 20 项、今日页 26 项）和 7 个截图场景。专注和共用组件 Lint 均未发现问题，应用 Lint 有 29 条既有警告、无错误。已核对选中状态、累计时长的读屏语义和放弃确认时的键盘焦点，真机 TalkBack 听读待验。

在模拟器上覆盖安装同一份验收包。正常动画倍率下，两帧的表盘差异只出现在指针处。关闭系统动画后，两张间隔约 3 秒的截图完全相同。恢复动画后开始计时，锁屏前为 24:59，唤醒后为 24:53。暂停在 24:51，强制结束应用进程后重新打开，仍暂停在 24:51。继续并结束后仅生成一条 12 秒记录。

Android 17 小米手机上的「PILLBOX 验收」已覆盖更新并打开。设备 APK 的 SHA-256 与本次验收包一致，首次安装时间未变，未读取个人记录。此次沿用先前验收包的应用配置，不含并行开发的自动更新功能。

## 经期页第二版症状快记

用户选定[图形面板](docs/screenshots/journal-symptoms/reference.png)，[设计说明](docs/design/frontend.md#症状快记第二版)记录了三版的取舍。延续月历的合成样本，在 2026 年 12 月 30 日记录轻度痛经、情绪平稳和精力一般，睡眠留空。

在 Android 15（API 35）模拟器上对照[实际面板](docs/screenshots/journal-symptoms/entry.png)。选稿与 375 × 817 dp、1.1 倍字号的应用截图均按 375 px 宽显示，沿面板上缘对齐。第一轮面板遮住一排日期的下半部分，水彩笔触两端也偏方。收紧行距后，21–27 日完整可见，图标下的水彩沿用月历的笔锋。保留系统栏和可滚动的内容区。

| 场景 | 复验结果 |
| --- | --- |
| 点选、取消和返回 | [填写睡眠](docs/screenshots/journal-symptoms/filled.png)后，其他三项保留。再次点击只清除睡眠，关闭后仍选中 30 日。[空状态](docs/screenshots/journal-symptoms/empty.png)与主动选择无痛经分别验证。精力与睡眠的「一般」独立保存。 |
| 写入与重试 | [写入被拒](docs/screenshots/journal-symptoms/failure.png)时保留旧值，重新选择成功后提示消失。后台存储失败时在面板内提供「重试保存」，重试不会取消已选项。 |
| 字号和触控 | 360 × 640 dp、1 倍字号可完成四项快记。[320 × 693 dp、2 倍字号](docs/screenshots/journal-symptoms/large.png)下痛经选项改为两行，13 个选项均至少 48 × 48 dp。检查了字段、取值、选中语义及键盘焦点，尚未进行真机 TalkBack 听读。 |

最终版本通过 276 项单元测试、64 项 Android 界面测试和 5 个合成截图场景。模拟器中断后，界面测试分两批重跑，分别通过 20 项和 44 项。经期模块 Lint 无问题，应用 Lint 有 29 条警告，无错误。

沿用上版的独立应用构建目录，包含药盒、经期及今日快捷入口的改动，排除并行开发的应用更新功能。在模拟器上从上一版「PILLBOX 验收」覆盖安装，核对安装包哈希，并按实际入口打开面板、下滑关闭和返回月历。

小米手机（Android 17）已覆盖安装并启动同一验收包。安装前核对旧版，安装后核对新版 SHA-256 和前台活动。未卸载或清空数据，真机交互留给用户验收。

## 经期页第一版月历

用户比较三版后选定[第一版月历](docs/screenshots/journal-period/reference.png)。[选稿说明](docs/design/frontend.md#经期月历)记录了三版的任务和取舍。使用合成的 2026 年 12 月 30 日数据，1–5 日出血已结束，29 日开始的记录仍在进行。当天为轻度痛经、情绪平稳、精力一般、睡眠未填写。已开启服药计划。

在 Android 15（API 35）模拟器比较[同日入口](docs/screenshots/journal-period/entry.png)与选稿。选稿为 993 × 1584 px 的无系统栏图片，应用截图为 375 × 817 dp、750 × 1634 px、320 dpi、1.1 倍字号。对照时按 375 px 等宽排放，对齐应用内容顶部，保留各自纵横比。另放大至 630 px 宽核对色带、日期、按钮与分隔线。选稿的日期行折算约 35 dp，实际每行至少 48 dp。保留系统安全区、现有底栏和图例旁的周历切换入口。

| 复验项 | 检查结果 |
| --- | --- |
| 日历与回顾 | 月历直接铺在与今日页相同的浅粉背景上，数字使用衬线字体。两段实际出血各有连续透明笔触，30 日选中，31 日无笔触。月末点相邻日期可切到次年，当月回顾只统计本月。 |
| 日期与快记 | 首轮的空状态提示把卡片下沿挤出首屏，部分按钮的语义边界只有 40 dp。缩短操作文案，并为按钮保留 48 dp 点击区域。复测[空状态](docs/screenshots/journal-period/empty.png)与[结束后](docs/screenshots/journal-period/ended.png)的四项状态完整显示。[写入失败](docs/screenshots/journal-period/failure.png)在操作附近提示，原区间保留。 |
| 短屏与大字号 | 360 × 640 dp、1 倍字号可上下滚动。320 × 693 dp、2 倍字号的星期和日期同步横滑，支持按列翻页。[状态区](docs/screenshots/journal-period/large-summary.png)改为两列，仍区分无痛经与未填写。 |

通过 276 项单元测试、62 项 Android 界面测试和 9 个合成截图场景。模拟器检查涵盖周月切换、跨年与闰日、回顾跳转、区间更正和删除、症状快记、键盘焦点、读屏描述和触控边界。经期模块 Lint 无问题。应用 Lint 有 29 条警告，无错误。

验收包与上述界面测试使用独立的应用构建目录，基于 `861545f` 的应用入口叠加药盒、经期相关改动，排除并行开发中的应用更新功能。已在模拟器上从上次的「PILLBOX 验收」覆盖安装，核对安装包哈希和启动结果，点击底部「经期」进入月历。未进行真机触控和 TalkBack 听读验收。

## 第三版首页实机校正

用户在三版比较后选定了第三版，再确认了药盒标题旁的铃铛、常驻周历和三行操作的对齐方式。小米实机首轮复查发现大日期偏小、蝴蝶偏右、跨日服用时间换行。将日期和插画分开定位，让时间占满操作列，并在 Android 15（API 35）模拟器用固定日期、同一组合成数据复查。[选稿及交互说明](docs/design/frontend.md#短屏首页与跨页反馈)

| 场景 | 复验结果 |
| --- | --- |
| [首次打开](docs/screenshots/journal-home/empty.png) | 初版验收包的空状态对照。未建板时可创建药板、记录出血或直接开始专注。未显示虚构的提醒或服药记录。 |
| [375 × 817 dp，1.1 倍字号](docs/screenshots/journal-home/home.png) | 12 月 29 日的第 1 粒显示实际服用时间 12 月 28 日 23:50。药盒与已服用对齐，三项操作和导航均完整可见。 |
| [提醒设置](docs/screenshots/journal-home/bell.png) | 点击静音铃铛，直达药盒的服药提醒。显示已关闭和已保存的 21:00。系统返回键回到今日页，设置未变。 |
| [360 × 640 dp，1 倍字号](docs/screenshots/journal-home/short.png) | 缩小插画，保留周历、三行任务和底部四个入口。 |
| [320 × 693 dp，2 倍字号](docs/screenshots/journal-home/large.png) | 隐藏蝴蝶，日期改用完整中文，周历可翻页。操作移到摘要下方，[滚动后](docs/screenshots/journal-home/large-actions.png)可核对时间、撤销记录、查看经期与开始专注。 |

首次交付前，275 条单元测试和 51 条 Android 界面测试通过。首页、提醒与底部导航共 34 条，药盒操作、健康数据存储和专注存储共 17 条。覆盖跨日与跨年时间、补记和撤销、提醒状态与投递异常、按钮边界与 48 dp 触控范围、选中语义、键盘焦点及写入失败重试。Android Lint 为 0 错误、29 警告，报告未指向本次修改的文件。

实机校正后，275 条单元测试、13 条相关设备用例通过。其中 9 条为今日页用例，3 条为底部导航语义，1 条验证从未设置的提醒入口进入设置。覆盖 375 dp、1.1 倍字号和额外加宽 15% 的字形，以及两倍字号滚动。模拟器休眠时两项测试未取得界面，唤醒后重跑通过。另一次补截界面时模拟器出现启动与窗口焦点超时，恢复原生分辨率后单独复跑，短屏与大字号截图均完成。Android Lint 为 0 错误、39 警告，报告没有指向本次修改的文件。

使用原验收版应用 ID 在小米 Android 17 上覆盖安装，未卸载或清空应用数据。1220 × 2656 px、520 dpi、1.1 倍系统字号。12 月 29 日 23:59 对照原稿，跨日时间显示为一行。过午夜后，日期和周历都切换至 30 日，药盒显示第 2 粒、未记录。最后一次安装核对了 SHA-256 和启动状态。实际 TalkBack 朗读待人工验收，仓库截图均来自模拟器。

## 上一版大蝴蝶首页

用户验收后选定大蝴蝶、大日期和左右分栏。保留跨日实际时间、独立提醒入口、撤销记录和开始专注。下节的 A 版首页仅保留作选稿对照。

- 在小米手机上通过无线调试安装独立验收版。Android 17（API 37），1220 × 2656 px，520 dpi，系统字号 1.1 倍。使用合成记录，真机截图仅供本地验收。
- 首次建板后打卡，核对同日的「已于 22:05 服用」单行完整显示。将计划在 12 月 29 日的记录更正到 28 日 23:50 后，首页完整显示「12月28日」和「已于 23:50 服用」，与药盒一致。
- 从首页设置 21:00 后保持提醒关闭。首页与药盒都显示「21:00 · 已关闭」。经期周历完整显示七天，出血记录同步到今日页。未开启通知权限。
- 使用同一组合成记录在 Android 15 模拟器复查。[360 × 640 dp](docs/screenshots/compact-home/short-final.png) 下大蝴蝶和三项操作同屏。[320 × 693 dp、两倍字号](docs/screenshots/compact-home/large-final.png) 下隐藏插画，将服用结果与撤销放到摘要下方，日期和药片类型完整可见。

## 先前试用的 A 版与关联页面

使用 Android 15（API 35）模拟器和合成记录。常规视口为 360 × 640 dp，字号 1.0。窄屏为 320 × 693 dp，字号 2.0。选稿依据见[前端设计规范](docs/design/frontend.md#短屏首页与跨页反馈)。

| 验收操作 | 模拟器截图与结果 |
| --- | --- |
| 同一份服药记录对比首页 | [改版前](docs/screenshots/compact-home/00-before.png)与[重启后的 A 版](docs/screenshots/compact-home/45-handoff.png)均使用 64 dp 顶部安全区。任务卡起点从距顶端 308 dp 移到 176 dp。首屏可核对跨日服用时间、查看出血记录、开始 25 分钟专注。另一次使用 34 dp 顶部安全区的[初始样本](docs/screenshots/compact-home/19-home.png)中，任务卡距顶端 146 dp。 |
| 在首页建板、打卡、核对日期 | [首次使用](docs/screenshots/compact-home/01-first.png) → [未记录](docs/screenshots/compact-home/03-plan.png) → [已服用](docs/screenshots/compact-home/19-home.png)。点[药盒时间线](docs/screenshots/compact-home/22-medbox.png)上的日期进入更正，实际时间改为 28 日 23:50，计划仍在 29 日。[完整药板](docs/screenshots/compact-home/23-board.png)每行显示七粒。 |
| 设置时间后保持开关关闭 | 首页点每日提醒到达[提醒设置](docs/screenshots/compact-home/14-saved.png)。保存 21:00 后，今日和药盒均显示「21:00 · 已关闭」。设置的[锁屏预览](docs/screenshots/compact-home/21-detail-preview.png)标注示例，切换后恢复通用提醒。 |
| 记录出血、切换视图、编辑日期 | [周历](docs/screenshots/compact-home/17-period-day.png)显示完整的星期和七天。[月历](docs/screenshots/compact-home/18-month.png)保留选中日。窄屏打开[编辑器](docs/screenshots/compact-home/35-editor.png)即可看到 29 日、取消和保存。 |
| 暂停后放弃、输入自定义时长 | [确认框](docs/screenshots/compact-home/28-confirm.png)显示已用 13 秒，返回后仍暂停在 24:47。窄屏输入 [180 分钟](docs/screenshots/compact-home/40-180.png)显示 3:00:00，输入 [181 分钟](docs/screenshots/compact-home/41-error.png)提示范围并禁用开始。 |

两倍字号下复核了[首页的药片类型与实际日期](docs/screenshots/compact-home/43-large-final.png)和[专注会话结果](docs/screenshots/compact-home/44-final-stat.png)。放弃的 13 秒保留在明细里，累计只计入另一次完成的 1 分钟。

本轮分组运行及复测通过 137 项应用设备测试、275 项单元测试。Android Lint 报告 0 个错误、29 个警告。触控尺寸、读屏语义和键盘焦点使用 Compose 设备测试抽查。真机 TalkBack、厂商输入法和实际锁屏通知投递仍待验证。

## 悬浮底部导航复验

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

## 上一轮六组选稿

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
