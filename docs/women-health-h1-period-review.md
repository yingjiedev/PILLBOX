# H1 经期知识：循证内容编辑与验收记录

关联 #73，基线 `7df022ac`（H0）。日期：2026-12-31（北京时间），目录 v0.2.0。范围：痛经非药物照护、真实记录与求助、一般长期健康；不更改药盒、情绪、数据模型、提醒、自动推荐或计时。

**审校性质：** AI 辅助对照公开论文、临床指南/患者教育资料作通用中文科普编辑核查，不是独立医生认证，不声称个体诊疗有效。候选分支内允许经门禁展示下列 7 张卡，供维护者确认和测试；main/正式版本在 PR 合入前无变化。未完成独立临床审校、厂商真机、人工 TalkBack 或正式发布。医疗及用药问题遵医嘱。此 PR 不调整、推荐或比较具体药物、用量、补服策略，不根据记录诊断、分诊、预测妊娠或排卵。

## 逐卡编辑记录

| 卡片 | 来源核查与证据质量 | 编辑决定及边界 |
|---|---|---|
| PAIN_HELP | [NHS 经期痛](https://www.nhs.uk/symptoms/period-pain/)（2026-03-18 复核）、[NHS 盆腔痛](https://www.nhs.uk/symptoms/pelvic-pain/)（2025-11-24 复核）、[NHS 异位妊娠](https://www.nhs.uk/conditions/ectopic-pregnancy/)、[ACOG 2026 指南摘要](https://pubmed.ncbi.nlm.nih.gov/41712950/)；NHS 异位妊娠页面标示 2025-08-23 复核到期，故紧急/疑似妊娠建议以同时核对的较新盆腔痛页面为主 | 一般求助信息置顶、急症直接联系当地急救/急诊；可能怀孕且腹痛或出血及时就医、不等待验孕。一般反复痛或经量改变咨询。列举不是完整分诊，不因未出现上述情况认定安全。 |
| PAIN_WARM | [Yuan 等 2026 SR](https://www.frontiersin.org/journals/medicine/articles/10.3389/fmed.2025.1730505/full)（57 RCT/5359 人，包含非家用热疗，证据低确定性；急性对无干预子组3 RCT/248人）、[Jo & Lee 2018 SR](https://www.nature.com/articles/s41598-018-34303-z)（6项，存在偏倚/异质性和轻度烫伤报告；与新综述重叠）、[NHS 经期痛](https://www.nhs.uk/symptoms/period-pain/)、[NHS 热疗安全](https://www.sfh-tr.nhs.uk/services/fracture-clinic-physiotherapy/general-advice/heat-and-ice/)、[政府热水袋安全](https://www.somerset.gov.uk/news/now-its-getting-colder-have-you-dug-out-your-hot-water-bottle-here-are-a-few-things-to-remember/) | 可以尝试隔毛巾温暖热敷；皮肤保护、正常感觉和循环、保持清醒，按器具说明。不设置温度、剂量、不承诺疼痛改善或替代药物；严重症状先就医。 |
| PAIN_GENTLE_MOVE | [Cochrane 2019](https://www.cochrane.org/evidence/CD004142_exercise-dysmenorrhoea)（12项854人，10项754人Meta；低质量且异质性高，规律运动而非一次经期活动），NHS 经期痛 | 自愿轻柔活动、不适停止；不确定单次止痛，不按周期指定训练。 |
| PAIN_RECORD | [NHS 经期问题](https://www.nhs.uk/conditions/periods/period-problems/)（症状日记帮助描述）、[ACOG 青少年指南摘要](https://pubmed.ncbi.nlm.nih.gov/30461694/)（青少年治疗不改善需要医生评估，不是等待就医的期限） | 使用已有疼痛、情绪、精力、睡眠快记；功能影响等可自行另记，不假称 App 有该字段；无痛/未填分开，不自动评分诊断。 |
| HABIT_ACTIVITY | [WHO 2026 活动资料](https://www.who.int/news-room/fact-sheets/detail/physical-activity)（2026-11-04；所有活动方式均可有益；群体建议按年龄/情况不同），[WHO 指南摘要](https://www.who.int/europe/publications/i/item/9789240014886) | 自愿小目标、循序渐进；不按周期设置目标、无具体剂量；孕产/慢病/术后/个体限制先咨询。 |
| HABIT_SLEEP | [AASM/SRS 2015 共识](https://pmc.ncbi.nlm.nih.gov/articles/PMC4442216/)（针对18–60岁成人、个体差异），[CDC 睡眠](https://www.cdc.gov/sleep/about/)（规律作息、睡眠质量、持续困扰应求助），[Jeon & Baek 2023 SR 摘要](https://pubmed.ncbi.nlm.nih.gov/37658359/)（35研究观察关联，不能证明作息改变可治疗痛经） | 规律作息、记录已有睡眠质量，可额外自行记录；不定义睡眠时长目标、治疗承诺或病情得分。 |
| BLEED_REVIEW | [CDC 重经量信息](https://www.cdc.gov/female-blood-disorders/about/heavy-menstrual-bleeding.html)、NHS 经期问题与盆腔痛；[Johnson 2018 研究](https://pubmed.ncbi.nlm.nih.gov/29749274/)、[Worsfold 等 2021 虚构画像研究](https://pubmed.ncbi.nlm.nih.gov/34629005/)（单靠周期长度预测排卵不可靠） | 仅回顾实际出血/日期/持续时间，额外记录由用户自己决定；不能凭出血判断妊娠、激素、排卵或自然周期；异常及时咨询。 |
| PREVENTIVE_INFO | [WHO 2026 宫颈癌资料](https://www.who.int/news-room/fact-sheets/detail/cervical-cancer)（群体预防）、既有 H06/H07 的中国地区筛查研究与指南 | **保留 DRAFT**。一般预防信息可编写，但目前无明确地区、年龄、病史确认，且具体地区政策需单独复核；不提供剂次、间隔、检查结果解释或虚构提醒能力。 |

NICE NG88 和 FIGO 2023 全文在本轮直接取阅受限，因此不作为本次启用卡片的必要依据。既有其他来源仍保留在研究台账，不把原先 42 个证据组当作本轮全部重查的论文数量。现有 17 个 ID 和 42 个来源组不增加，仅补充已核对的官方页面链接。以上为原创中文摘要，临床数据和指南用于编辑依据而非个人效果承诺。

## 内容门禁及体验

- 7 个候选 `READY_GENERAL`（4 痛经、3 经期健康），10 个未审校 `DRAFT`；目录版本 0.2.0。核对、编辑日期 2026-12-31，工程复核期限 2027-12-31（含当天立即隐藏）；本轮实际为 AI 辅助编辑审查，不冒称独立临床批准。主分支变更需维护者确认。若权威来源变更/撤回，提前停止相关内容。
- 痛经知识在原快记内条件显隐不变；独立阅读中 P0 就医提示先于普通卡可读，不依据痛经等级推断急救需要；正文、注意事项、来源和有效日期保持图文层级。用药/放松仍显示 H0 空态。长期健康入口维持原页面，不新增栏位。
- 内容门禁未知/过期、来源错误时保守隐藏，固定遵医嘱和通用求助仍独立显示。源链接仅本地文字查阅，不发网络请求。
- 验收：模型用例检查精确7个ID、10草稿、版本、期限、逐主题与来源过滤；Android 使用合成日期 2026-12-31 验证就医提示优先、热敷详情和来源、两次系统返回、记录不变、长期健康三张和预防卡不可见、320dp/2.0 字号；同时保留 H0 全部回归及旧合成日期的空态截图。验收执行结果在 PR 记录；未执行不记为通过。

## H1 阅读体验复改（12/31，按用户截图反馈）

- [Clue 官方 App 使用指南](https://helloclue.com/articles/how-to-use-clue/how-to-use-clue-plus)：查看 Content 与 Analysis Insights 官方截图。独立知识栏目以标题/真实主题图为主，相关记录用简洁指标列表；用于借鉴信息层级，不复制订阅机制、预测或原图。
- [Flo 官方 Insights 说明](https://help.flo.health/hc/en-us/articles/360061400651-What-is-Insights-and-how-do-I-navigate-there)：主题化短文与独立知识组织；[Clue 编辑政策](https://helloclue.com/articles/about-clue/clue%27s-editorial-policy)：明确核查和可操作科普。没有安装或登录付费 App，不声称实测其付费详情。
- [Apple Health 用户指南](https://support.apple.com/en-gb/guide/iphone/iphe3d379c32/27/ios/27)：记录场景内的解释与教育信息、无需增加顶级 Tab；[NHS 经期疼痛](https://www.nhs.uk/symptoms/period-pain/) 与既有 P09 热疗安全资料为示意依据。界面去掉重复书本/热水袋封面、渐变、标签、图标卡堆叠，保留醒目遵医嘱及 P0 优先；改用中性底色、原品牌玫红链接、固定返回和分隔线式目录。正文标题、自然段、注意事项、来源各自明确，320dp/2.0 字号应可完整滚动。
- 热敷只对精确匹配已核查的 PAIN_WARM 展示原创可缩放矢量图：清醒、舒适坐靠（不是必要或有证据优越的姿势）、隔毛巾轻放在肚脐以下小腹、旁边放大包裹结构。不是裸皮、压迫、睡眠、指定温度/时长/剂量的示范；等效文字和读屏描述可读，图不是安全判断的唯一入口，保留全部原注意事项。NHS 建议使用包毛巾的热水袋/热垫敷腹；具体姿势仅用于说明放置位置，不宣称姿势有疗效。正文中对已经核查的记录卡提供明确标注的虚构例子（无真实用户记录、无诊断/预测、不新增功能）；其他知识不强制无意义配图。
- 外层入口/症状快记、7/10 门禁、文献正文和所有数据行为保持原样。新增实际阅读测试覆盖指导图可访问文字、正文注意限制、来源、两个虚构示例，旧测试和截图继续保留；以最新 head 截图自审后提交用户确认。

20:35 视觉反馈：健康建议提示框去除装饰性竖条，以原生圆形信息图标、玫红标题、中性浅底和完整文本体现普通科普提示；紧急就医保持独立暖色警示，不弱化遵医嘱、用药提示或放大字号阅读。其他内外层布局、内容门禁和数据逻辑不变。
