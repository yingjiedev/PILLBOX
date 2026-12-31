# H2 用药知识：循证编辑、适用边界与验收

关联 #73。基线 main `17bd9d4`（H1 已合入，并保留 #84/#85 更新及提醒功能）。核查日期 2026-12-31（北京时间），目录 0.3.1。三张通用科普候选（含一张明确仅供使用原研优思悦者核对包装与说明书的条件性阅读帮助），未完成中国现行原研说明书原件核验的产品特异卡继续隐藏。AI 辅助对照公开资料作编辑核查，不是独立临床医师/药师批准。不是个人处方；不通过免责文字允许不安全的算法。

## 中国上市优思悦的来源核验

- [拜耳中国第八届进博会官方新闻](https://www.bayer.com.cn/zh-hans/dibajiejinbohuiyuanmanluomubaierdachengchaoshixiangzhanlueqianyue)（2025）：证实新推出 84 片大包装，但**不是药品说明书**；不能由包装数量推断个体适用性、剂量或处理方式。
- [中国上市说明书转载](https://drugs.dxy.cn/pc/drug/pmf7sY_ZBH1TN_H9kCe7gvQ) 与 [仙琚制药 2023 注册公告原件](https://static.cninfo.com.cn/finalpage/2023-04-21/1216488367.PDF)：提供历史产品和参比制剂线索，不能确认目前拜耳原研各包装的完整、最新批准版说明书。检索国家药监局/CDE 和拜耳公开网页未获得可核验的现行原研完整原件；没有宣称监管数据库无此药。
- [拜耳中国使用条款](https://www.bayer.com.cn/zh-cn/condition-of-use) 披露地区说明书差异及处方药专业信息限制。本次没有冒用专业资质、绕过访问限制；也不把美国标签或国内仿制品资料作为中国原研处置依据。
- 产品特异卡 PILL_PLAN / PILL_KNOWLEDGE 仍为 DRAFT，现有 CONFIRMED_PRODUCT 门禁保留。后续若要启用，先获取可核验的中国原研现行说明书（可由用户提供随药完整说明书去除个人信息的照片/PDF、药盒型号与说明书修订日期），核对产品名称、上市许可持有人、批准信息、规格、版本；再逐项审查适用性及安全边界。即使获得原件，也不自动推算或给出个人补服、停换药、联合用药、避孕有效性、孕风险、药片鉴定；不提供药物推荐。

## 逐卡依据与文案决策

| ID | 核查来源 | 编辑决定 |
| --- | --- | --- |
| PILL_VERIFY | [NHS 复方口服避孕药漏服/误服](https://www.nhs.uk/contraception/methods-of-contraception/combined-pill/missed-or-extra-pill/)，[CDC 2024 SPR CHC](https://www.cdc.gov/contraception/hcp/usspr/combined-hormonal-contraceptives.html)，[Zapata 等 2013 系统综述摘要](https://pubmed.ncbi.nlm.nih.gov/23083527/)（26 项研究，多替代指标，不能对应个体妊娠概率），[FDA 安全用药患者教育](https://www.fda.gov/consumers/womens-health/use-medicines-wisely)，[FDA 药师咨询](https://www.fda.gov/drugs/information-consumers-and-patients-drugs/stop-learn-go-tips-talking-your-pharmacist-learn-how-use-medicines-safely) | 未记录不等同漏服，已记录也不是服用或避孕有效证明；如实补记已确认实际时间。未确认、漏服及误服疑问及时核对本人随药说明书并咨询专业人员。担心避孕影响及时咨询，不等待下一提醒。不是补服算法。 |
| PILL_CONCERN | [EMA CHC 安全审查](https://www.ema.europa.eu/en/medicines/human/referrals/combined-hormonal-contraceptives)（药物类别安全信息），[NHS DVT](https://www.nhs.uk/conditions/deep-vein-thrombosis-dvt/)、[肺栓塞](https://www.nhs.uk/conditions/pulmonary-embolism/)、[卒中](https://www.nhs.uk/conditions/stroke/symptoms/)（一般求助信号），[WHO 2025 SPR 第4版](https://www.who.int/publications/i/item/9789240115606)、[WHO 2025 口服避孕药患者教育](https://www.who.int/news-room/fact-sheets/detail/oral-contraceptives)、[NHS 呕吐腹泻](https://www.nhs.uk/contraception/methods-of-contraception/combined-pill/sickness-or-diarrhoea/)、CDC CHC 同上、[FDA 药物清单](https://www.fda.gov/consumers/consumer-updates/create-and-keep-medication-list-your-health) | 紧急求助信息置前，非完整症状清单，不做血栓/相互作用筛查。其他疑问咨询医生或药师，准备药盒与实际记录，不等待。CDC 与 NHS 针对胃肠道情况的处理条件并不完全一致，且非中国原研现行原件；不复制任何阈值或处置表。 |
| PILL_YAZ_LABEL | [拜耳中国产品新闻](https://www.bayer.com.cn/zh-cn/media/news/2025/dibajiejinbohuiyuanmanluomubaierdachengchaoshixiangzhanlueqianyue)、[官方产品咨询](https://www.bayer.com.cn/zh-cn/contact-us)、[FDA 通用安全用药教育](https://www.fda.gov/consumers/womens-health/use-medicines-wisely)（仅一般核对及沟通） | 仅在标题/正文明确品牌场景，不从药板推断产品或假设用户使用该药，不提供具体疗法、剂量或包装真伪鉴定。提示核对药名、规格、持有人、有效期与说明书修订日期；缺失时咨询医生、药师或原厂说明书获取途径。原厂咨询不是诊疗，不自动联系或传送记录，官方联系页披露隐私/跨境传输。显著声明非原厂说明书、非拜耳授权建议，其他地区版本不能直接代替。 |
| PILL_PLAN / PILL_KNOWLEDGE | M01–M04/M06/M07 既有证据台账；M02 上述核查 | 继续 DRAFT。美国 DailyMed 原研标签和国外指南不是中国原研处方权威。App 既有 28 粒 UI 仅记录，不把界面颜色或格数当作药品/用量确认。 |

本轮 M05 摘要核查通过；M06、M07、M08 既有论文链接中 PubMed 本次直接打开受限，不声称重新取得全文，不据其推断疗效；M08 紧急提示由 EMA 和 NHS 官方患者教育独立支持。新增 M13 官方 FDA 通用用药安全资料组，补充现有 M02/03/08 链接，新增 M14 拜耳公开产品信息和咨询渠道组；目录 44 组并非 44 篇论文。

## 产品体验与安全逻辑

- 现有药盒页（无药板、有药板均可）进入“用药知识”，外层控件与新提醒不改。用药遵医嘱提示保留固定原生信息图标，求助卡采用已验收 H1 暖色 P0 展示方式，未记录卡使用清晰标题及“核实前准备”例子，不显示无意义药板插画或虚构真实用药数据。补充优思悦核对清单，不展示可能被误认为真实药板或药品鉴定依据的图。
- 手动打开 → 按当日内容目录门禁筛选 → 优先展现通用求助教育 → 阅读通用核实方法及可展开来源。门禁只读目录、日期，**不读取药板/打卡、推断药品、判断漏服或自动推荐**；过期/撤下/未知/校验失败时隐藏相应内容，固定遵医嘱和通用帮助继续显示。
- 18 个卡 ID：H1 七张 + H2 三张 READY_GENERAL，八张 DRAFT（两张产品特异、五张情绪、一张预防）；下一次复核不晚于 2027-12-31（当日隐藏）；权威来源撤回或变更需提前暂停。维护者授权之前候选分支才启用新卡，main 无 H2 变化。
- 无新增网络权限、数据库字段、健康数据、通知、提醒调度、模型评分或 AI 服务。保留 #84/#85 的原逻辑；不接触真实用户数据。
- 验收：来源/精确 ID/生效和失效日期/未审校及明确确认仍隐藏；现有药板与无药板两种场景，文章、合成示例、药量提示、来源阅读、系统返回各记录不变；320dp/2.0 字号；保留 H1/H0 证据和其他回归。模拟器截图需逐张自审；独立专业审校及厂商物理真机/TalkBack 尚待验证。CI 真实结果在 PR 中记录，未跑的不算通过。
