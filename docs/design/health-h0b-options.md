# H0b 健康建议前端选稿

关联 #73；仅设计复核，尚未选稿、未实现 App。遵循 [现有前端规范](frontend.md) 与 [健康实施手册](../women-health-development-plan.md)。

## 依据与取舍

| Android 产品/平台的公开说明 | 有时采纳的经验 | 不照搬 |
| --- | --- | --- |
| [Clue](https://support.helloclue.com/hc/en-us/articles/15007319214493-What-premium-features-are-part-of-Clue-Period-Tracking) | 学习资源与记录相邻，按主题阅读和了解何时就医 | 预测、付费墙、激素洞察或诊断 |
| [Flo 健康知识](https://help.flo.health/hc/en-us/articles/360061400651-What-is-Insights-and-how-do-I-navigate-there) · [简短故事形式](https://help.flo.health/hc/en-us/articles/4407234447252-Getting-insights-on-your-health-and-well-being) | 内容分类、可快速发现，行动描述短而明确 | 复制栏目或品牌，不根据个人状态自动生成建议 |
| [Headspace Explore](https://help.headspace.com/hc/en-us/articles/115008122767-I-ve-completed-Basics-Now-what) | 按主动需求挑选主题，练习入口与知识分开 | 音频服务、账号、心理治疗声称 |
| [Google Fit](https://support.google.com/fit/answer/6090183) | 首页摘要和记录优先，再提供详情 | 强制目标、卡路里或健康评分 |
| [Compose 无障碍默认规则](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) · [Android 无障碍](https://developer.android.com/guide/topics/ui/accessibility/apps) | 48dp 触控目标、语义与对比度、实际字号缩放和滚动 | 不用固定高度/仅颜色判断状态 |

以 main 原有 [首页与底栏截图](../screenshots/bottom-bar/mid.png) 以及 [大字号图片](../screenshots/bottom-bar/end-large.png) 为本应用视觉来源。背景 #FFF9FC→#F0F2FF，白底 28dp 圆角卡片，主题莓红 #824363、主操作 #EACFE5/#411D34；12dp 边距、12dp 段间距。保留既有日期/蝴蝶和三个任务，以及四栏悬浮胶囊导航，不新增第五个 Tab。次级知识页为有明确返回的子页。不得改写已有业务记录。

## 三种不同的信息架构

[打开自包含页面选稿](health-h0b-preview.html)（下载 HTML 在浏览器打开；当前为静态布局，非可交付 APK、非真正导航原型，不产生网络或数据记录；文献链接由用户主动打开）。

同一合成样本：12月7日周一，尚未创建药板，经期无记录、专注0分钟。对比同一流程：今日访问健康建议 → 找到经期舒缓 → 查看温暖热敷、风险说明和证据。

| 方案 | 今日入口 | 知识库与详情 | 取舍 |
| --- | --- | --- | --- |
| A 工具型（推荐） | 原三任务后接一行白底列表“健康建议” | 图标+分类+短说明，详情为行动、注意事项、求助、依据 | 与现有导航和列表最一致，首版新增认知与视觉负担最小 |
| B 编辑型 | 淡莓色精选阅读入口 | 精选卡、四类网格，详情增加轻量提示视觉 | 辨识度强，但内容推广感和阅读高度更大；大字号时网格降单列 |
| C 问题型 | 主动选择经期舒缓/情绪放松/全部主题 | 用“我想了解”的问题项导向归类建议，详情按行动步骤分组 | 找内容更直接，但首页入口更多；绝不据选项推断医疗风险 |

A 是设计建议，用户选择结果：**待确认**。确认前不修改导航、今日页面或生产 UI。B 的精选只能是通用编辑内容，不自动解释用户病情；C 选项不记录敏感信息，非筛查问卷。

## 实现与验收

- TodayScreen 在任务卡之后新增可点入口，先进入健康知识库；可选独立次级入口「药盒 → 用药知识」，不覆盖服药操作；经期与专注也可在各自不遮挡操作的详情页放置相关知识入口。后续另行实现，使用现有设计系统和导航。
- 详情标题下、行动前固定浅莓色高对比信息块：**健康建议，仅供参考；专业医疗及用药问题请遵医嘱。** 并说明不诊断治疗、来源与适用限制；离线、不依赖 catalog 读取成功。用户可自由选择或返回，不用确认弹窗阻塞求助。
- 急需帮助的明确情况，固定求助提示优先。内容未审校/不适用降级，不能显示未审批文本或诊疗建议。
- Material/Compose 组件采用实际 minimum 48dp 点击、内容高度、自适应行列；标题可换行，Decorative 图标 contentDescription=null，按钮/返回/状态有可理解语义；依据可展开，有来源文本/查询日期。大字号时二维网格降单列，行动行换位并纵向滚动，最后内容不被导航/系统手势区遮盖。后续实测 TalkBack 及窄屏/2.0倍字号。
- 浏览器布局检查：9个画面分别渲染390 CSS px 宽（屏幕包含2px边框），320 CSS px 增大字体模拟下 content.clientWidth=scrollWidth；标准状态所有 button 高度 >=48 CSS px；已浏览实际 PNG。此为 HTML/CSS 可视设计验证，不是 Android 逻辑、Compose 语义/真实 dp、TalkBack、真机或用户选择通过。实际 Android UI 需选稿后实施并执行 C01–C06，无法测试不得标通过。
