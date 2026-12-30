# 女性健康建议：循证研究台账（Issue #73）

调研日期：2026-12-30（北京时间）。关联 [#73](https://github.com/yingjiedev/PILLBOX/issues/73)，对应 [功能与算法设计](women-health-design.md) 与 [开发实施手册](women-health-development-plan.md)。这是面向产品设计的**快速循证调研**，不等同于按预注册方案完成的系统综述、临床诊疗指南或已完成临床审查；不是用户的个人用药指导。无真实用户数据。数值是文献研究结果，不是 PILLBOX 的效果。不同地区、年龄、药品成分、研究对象和干预方式不能机械互推。

## 研究方法

四个主题并行查阅 PubMed、Cochrane Library、原期刊/出版方及政府/专业协会（WHO、CDC、FDA、ACOG、NICE、国家卫健委等）。纳入优先级：系统综述/Meta分析及随机对照试验（RCT），专业指南、监管批准说明书与产品使用场景密切相关者；大型观察研究用于描述数据偏差或关联，不作为治疗/因果证据。以原始文献 DOI、PMID 或官方链接为准。关注原发痛经与其他病因、自然周期与激素用药、健康成人与临床人群、一般压力与 PMS/PMDD、用户自报与真实临床效果的区别。未做穷尽式检索、逐篇偏倚量化或合并效应二次计算，未评估 PILLBOX 本身的临床有效性。

证据类别（为台账分类，**不是重新做 GRADE 分级**）：SR=系统综述/Meta；RCT=随机对照；OBS=观察或评估；G=权威指南/共识；L=监管标签/说明书；E=官方患者教育。采用文献中报告的质量与局限；引用链接供复核。优先低伤害、可自行停止、可选择的通用自我照顾与教育功能。产品定位仅为健康建议。AI 辅助循证审校核实内容与原文、适用人群和局限，不宣称执业专家签字或临床验证。普通低风险科普经审校、技术验收后可进入发布候选；具体药品处理/诊疗决策不实现，仅提供遵医嘱及咨询渠道。危险症状、危机求助使用经核实的权威公开患者教育，而非自动诊断或分诊。

## 1. 经期疼痛缓解、长期健康

| ID | 来源与类型 | 关键研究发现 | 局限与设计映射 |
|---|---|---|---|
| P01 | Yuan 等，2026，Frontiers in Medicine，热疗系统综述/Meta，[DOI 10.3389/fmed.2025.1730505](https://doi.org/10.3389/fmed.2025.1730505)，SR | 57项RCT、5,359人；与无干预相比，热疗3个月疼痛 VAS（0–10）平均差约 −1.85，95%CI −2.29至−1.41；24小时结果约 −3.52（3项研究248人，95%CI −5.01至−2.02） | 原发痛经研究，3月对比为25项、2,393人；热疗形式包括非家用设备，整体低确定性和偏倚限制，不外推所有病因或具体热敷温度。普通包裹式热敷另有 P09 患者教育支持。仅为可选热敷安全卡依据 |
| P02 | Jo & Lee，Scientific Reports 2018，[DOI 10.1038/s41598-018-34303-z](https://doi.org/10.1038/s41598-018-34303-z)，SR | 6项随机试验支持热疗可能减轻原发痛经 | 样本小、比较方案异质；P01/P02有研究重叠，不能作为两套独立总样本累加；热敷防烫与不适停止 |
| P03 | Armour 等，Cochrane 2019，[Exercise for dysmenorrhoea](https://www.cochrane.org/evidence/CD004142_exercise-dysmenorrhoea)，SR | 12试验854人；运动vs无运动9项632人 SMD −1.86（95%CI −2.06至−1.66），约相当于100mm VAS减25mm | 证据质量低、异质性很大（I²91%）；研究多为规律运动，不等于一次经期运动能止痛。活动任选，长期习惯不按周期分期处方 |
| P04 | Marjoribanks 等，Cochrane 2015，[NSAIDs for dysmenorrhoea](https://www.cochrane.org/evidence/CD001751_nonsteroidal-anti-inflammatory-drugs-dysmenorrhoea)，SR | 80项RCT、5,820人；NSAIDs比安慰剂疼痛缓解 OR4.37（35项、低质量），不良反应增多（OR1.29） | 不据此推荐具体药、剂量、联合用药；用户个体病因、禁忌、合并用药需医生/药师判断 |
| P05 | ACOG，2018，[Dysmenorrhea and Endometriosis in the Adolescent, PMID 30461694](https://pubmed.ncbi.nlm.nih.gov/30461694/)，G；ACOG 2026 [Endometriosis diagnosis, PMID 41712950](https://pubmed.ncbi.nlm.nih.gov/41712950/)，G | 对治疗未改善者考虑继发病因评估；内异症是需要专业评估的原因之一 | 2018文件对象为青少年；3–6个月未改善评估并不等于等待期。影响生活或异常症状应及时咨询，不做病因分类 |
| P06 | NICE NG88 [Heavy menstrual bleeding: assessment and management](https://www.nice.org.uk/guidance/ng88/recommendations)，G | 重视出血对生活的影响，重经量由医师评估并按指南进行检查（如血常规） | 不以卫生用品数量估算毫升，不诊断贫血，不自动补铁；仅自报经量/功能影响/时长记录 |
| P07 | 2023，睡眠与经期障碍系统综述，[PMID 37658359](https://pubmed.ncbi.nlm.nih.gov/37658359/)，SR（35研究） | 痛经、经前症状与睡眠质量、满意度等存在关联 | 多观察性研究，方向不明，不能宣称睡眠改善痛经；日记供讨论 |
| P08 | 2025，活动与痛经/PMS的观察研究综述，[PMID 40766994](https://pubmed.ncbi.nlm.nih.gov/40766994/)，SR of OBS | 82项研究、101,413人；较少活动与痛经 OR1.67（1.31–2.11）、PMS OR1.22（1.03–1.45）相关 | 低质量、多横断面；关联非因果，不能将活动作为预测疾病或周期的指标 |
| P09 | NHS [Period pain](https://www.nhs.uk/symptoms/period-pain/)、[Pelvic pain](https://www.nhs.uk/symptoms/pelvic-pain/)，E；CDC [Heavy menstrual bleeding](https://www.cdc.gov/female-blood-disorders/about/heavy-menstrual-bleeding.html)，E | 明确何时自我照护、何时尽快专业评估、何时紧急就医。突发严重/加重盆腔痛伴晕厥、大量出血、呼吸困难等需紧急处理；可能怀孕并疼痛、出血需及时就医 | 英美患者教育，用于拟议求助入口内容依据，本地急救渠道和中文措辞必须复核；不做完整临床分诊、不因没有填写危险症状而提示安全 |
| P10 | WHO [Physical activity](https://www.who.int/europe/news-room/fact-sheets/item/physical-activity/)，G/E | 一般成年人长期活动与力量训练建议；少量活动也优于不活动 | 不作为痛经治疗或人人必须达到的目标，结合本人情况和专业建议 |

**产品结论**：热敷/温和活动、疼痛与功能影响记录有依据；长期展示真实记录、活动及睡眠习惯的描述性趋势。反复改变/严重异常就医，不自诊，不承诺治愈。不根据药板日期推断月经阶段。

## 2. 优思悦（屈螺酮炔雌醇片 II）用药知识

### 2.1 地区、规格与证据差异

- M01 [Yaz 美国 FDA 标签（DailyMed）](https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=065f33e4-b587-4e66-b896-ca9ab7b7c876)，L（核查到2025修订）：24片活性（屈螺酮3 mg/炔雌醇0.02 mg），4片无活性；规格识别不是处方建议。美国标签适应症和条件不得作为中国批准适应症。
- M02 中国辅助证据：[丁香园药品信息库转载说明书](https://drugs.dxy.cn/pc/drug/pmf7sY_ZBH1TN_H9kCe7gvQ)；[中国上市企业2023原始公告](https://static.cninfo.com.cn/finalpage/2023-04-21/1216488367.PDF)（仿制品获批，参考原研）。可用于核对中国同组合规格及避孕和有条件中度痤疮适应症的线索；**尚未取得/核对中国原研拜耳当前监管批准完整说明书原件及修订日期**，不据此在App部署任何药品条件化处理，不将美国 PMDD 适应症移植中国。产品特异性说明发布前需核对实物包装、现行 NMPA/厂商来源、适应症和版本号；未取得时仅显示通用说明书及医生/药师咨询入口。药品仅用于本人已获得的处方/指导；不推荐购药渠道。
- M03 CDC 2024 [U.S. Selected Practice Recommendations – Combined Hormonal Contraceptives](https://www.cdc.gov/contraception/hcp/usspr/combined-hormonal-contraceptives.html)，G：通用复方激素避孕漏服与胃肠道症状指导。与 M01 产品标签在时间定义、按周判断及呕吐/腹泻情形处理不同。不能混用，也不能移植为中国个体用药算法。
- M04 WHO 2025 [Selected practice recommendations for contraceptive use, 4th ed.](https://www.who.int/publications/i/item/9789240115606)，G；[Oral contraceptives](https://www.who.int/news-room/fact-sheets/detail/oral-contraceptives)，E：专业避孕服务/个体适宜性评估与用户教育，口服避孕药不防性传播感染。非用户自行增减药或停换药依据。

### 2.2 论文

| ID | 来源与类型 | 研究发现 | 限制/应用 |
|---|---|---|---|
| M05 | Zapata 等，2013，[PMID 23083527](https://pubmed.ncbi.nlm.nih.gov/23083527/)，DOI [10.1016/j.contraception.2012.08.035](https://doi.org/10.1016/j.contraception.2012.08.035)，SR | 26项研究；延长无激素间隔值得关注；较低雌激素含量配方漏服后卵泡活动可能更明显 | 多替代终点，不推算个体妊娠概率、不输出补服方案 |
| M06 | Hou 等，2010，[PMID 20733446](https://pubmed.ncbi.nlm.nih.gov/20733446/)，DOI [10.1097/AOG.0b013e3181eb6b0f](https://doi.org/10.1097/AOG.0b013e3181eb6b0f)，RCT | 82人、3个月提醒短信；每周期漏服4.9±3.0 vs 4.6±3.5，P=.60，无显著改善 | 电子监测与自报日记有差异。提醒投递/打卡不是临床依从性或避孕有效性 |
| M07 | Castaño 等，2012，[PMID 22143257](https://pubmed.ncbi.nlm.nih.gov/22143257/)，DOI [10.1097/AOG.0b013e31823d4167](https://doi.org/10.1097/AOG.0b013e31823d4167)，RCT | 962人随机，683随访，6个月自报继续使用64% vs 54%；调整OR1.44（1.03–2.00）；干预结束后差异不显著 | 教育短信不等价于本App提醒，不证明按时服药或防孕 |
| M08 | Dragoman 等，2018，[PMID 29388678](https://pubmed.ncbi.nlm.nih.gov/29388678/)，DOI [10.1002/ijgo.12455](https://doi.org/10.1002/ijgo.12455)，SR/Meta | 22篇；含屈螺酮等复方产品比左炔诺孕酮制剂的静脉血栓相对风险约1.5–2倍（综述对数种孕激素的表述） | 观察性混杂、非优思悦单产品个人绝对风险；不做风险评分或药物选择；疑似血栓症状紧急求助 |
| M09 | Sun 等，Adv Ther 2020，[PMID 31950432](https://pubmed.ncbi.nlm.nih.gov/31950432/)，DOI [10.1007/s12325-019-01210-2](https://doi.org/10.1007/s12325-019-01210-2)，中国上市后多中心开放单臂 OBS | n=1,921、6周期；12.9%报告药物不良反应（如恶心2.6%、乳痛2.3%）；周期间出血14.9%降至5.5%，痛经亚组VAS平均下降31.2mm | 无对照、短随访，不证明个体因果或罕见风险不存在；不能据此推荐用药治疗疼痛 |
| M10 | 王等，中华妇产科杂志 2014，[PMID 25030732](https://pubmed.ncbi.nlm.nih.gov/25030732/)，中国健康女性、开放单臂研究 | 675人、13周期；计划性出血94.2–96.8%，周期间出血14.5%至2.3% | 无对照，不能用概率判断用户是否怀孕或所谓正常出血；显示真实出血 |
| M11 | Ma/Song，Cochrane 2023，[DOI 10.1002/14651858.CD006586.pub5](https://doi.org/10.1002/14651858.CD006586.pub5)，SR | 屈螺酮组合可能改善PMDD相关经前症状；总不良反应OR2.31（1.71–3.11，3 RCT,n=739，低质量），反应OR1.65（1.13–2.40，1 RCT,n=449，低质量） | 安慰剂也有改善；长期效果、外推轻症或任意个体不确定；不作为中国PMDD适应症或App处方 |
| M12 | 中国PMDD 双盲安慰剂RCT，[PMID 25327732](https://pubmed.ncbi.nlm.nih.gov/25327732/) | 187人、3周期；DRSP变化中位数−28.7 vs −23.7，差异不显著（P>0.05），出血等不良反应增加 | 不把情绪趋势解释为药品治疗效果或激素原因 |

### 2.3 安全边界

M01/M03/M04 对血栓、高血压等适宜性及药物相互作用有专业评估要求。例：含雌激素药物的血栓风险、某些肝酶诱导剂（如利福平、部分抗癫痫药、圣约翰草）、保钾/长期影响血钾药物与屈螺酮组合的潜在风险。这里列举仅用于**药师审核要点**，不是完整相互作用库，不提供“可合用/不可合用”判断。若用户担心漏服、迟换板、胃肠道异常或新药，提示及时咨询、核对本人说明书；无保护性行为且担心避孕问题，应尽快寻求专业帮助，不等App下一次提醒；胸痛、气促、单侧腿肿痛、突发神经异常等紧急症状立即就医。没有症状记录不代表没有风险。无自动补服、停/换药、剂量、紧急避孕方案、排卵/妊娠/避孕概率或是否合适开始服用的判定。

## 3. 情绪舒缓、冥想

| ID | 来源与类型 | 研究发现 | 局限与设计 |
|---|---|---|---|
| E01 | Linardon 等，Clinical Psychology Review 2024，[PMID 38056219](https://pubmed.ncbi.nlm.nih.gov/38056219/)，DOI [10.1016/j.cpr.2023.102370](https://doi.org/10.1016/j.cpr.2023.102370)，SR/Meta | 45 RCT；正念App与对照比较，抑郁 g=.24（.17–.31，5,852人），焦虑 g=.28（.21–.35，6,082人） | 短期小效应，与主动治疗比较没有确立优势，长期不明。自主练习，不宣称治疗 |
| E02 | Goyal 等，JAMA Intern Med 2014，[PMID 24395196](https://pubmed.ncbi.nlm.nih.gov/24395196/)，DOI [10.1001/jamainternmed.2013.13018](https://doi.org/10.1001/jamainternmed.2013.13018)，SR | 47试验3,515成人；8周焦虑效应量 .38（.12–.64）、抑郁 .30（.00–.59） | 一般成人、非经期；未证明优于专业治疗/运动 |
| E03 | Mazaheri Asadi 等，Front Psychiatry 2022，[DOI 10.3389/fpsyt.2022.922360](https://doi.org/10.3389/fpsyt.2022.922360)，PMS 正念App RCT | 120随机、80分析；8周干预组较等待对照PMS评分更低（p<.001、η²=.18），生活质量η²=.14 | 失访约1/3、按方案分析、伊朗特定人群、排除部分服药/周期问题、无长期随访。不能外推优思悦或宣称本App疗效 |
| E04 | 2023 PMS MBSR RCT，[PMID 37335817](https://pubmed.ncbi.nlm.nih.gov/37335817/) | 90名20–30岁学生，干预末 PMSS 96.35 vs 123.02（p<.001） | 短期、特定样本；仅为放松教育的辅助证据 |
| E05 | Weise 等，2019，[PMID 30783069](https://pubmed.ncbi.nlm.nih.gov/30783069/)，DOI [10.1159/000496237](https://doi.org/10.1159/000496237)，RCT；ACOG 2023 [CPG #7](https://pubmed.ncbi.nlm.nih.gov/37973069/)，G | 174女性随机，8周有专业指导的互联网 CBT 较等待对照改善 PMDD 相关功能；随访6月。ACOG支持多模式管理/CBT | 专业指导治疗不等于计时器或无监督日记。PILLBOX 不做CBT治疗或诊断 |
| E06 | Balban 等，Cell Reports Medicine 2023，[PMID 36630953](https://pubmed.ncbi.nlm.nih.gov/36630953/)，DOI [10.1016/j.xcrm.2022.100895](https://doi.org/10.1016/j.xcrm.2022.100895)，RCT | 28天、日5min呼吸或正念，强调呼气组的心情和呼吸率有改善 | 不承诺单次疗效或照搬屏息/强制深呼吸。自然舒适呼吸，头晕不适停止 |
| E07 | Rusch 等，2019，[PMID 30575050](https://pubmed.ncbi.nlm.nih.gov/30575050/)，SR | 18 RCT/1,654人，相对非特异主动对照睡眠质量效应 .33（.17–.48），相对既有睡眠治疗无改善证据 .03（−.43至.49） | 睡前放松非慢性失眠治疗；[AASM 2021 CBT-I 指南](https://pubmed.ncbi.nlm.nih.gov/33164742/)推荐多组分治疗，不加入无监督睡眠限制 |
| E08 | Farias 等，2020，[PMID 32820538](https://pubmed.ncbi.nlm.nih.gov/32820538/)，DOI [10.1111/acps.13225](https://doi.org/10.1111/acps.13225)，SR | 83研究/6,703人；汇总不良体验8.3% | 异质性大、非App风险率；需允许停止、替代练习和专业求助 |
| E09 | WHO 2020 [Doing What Matters in Times of Stress](https://www.who.int/publications/i/item/9789240003927/)，E；NCCIH [Mindfulness: effectiveness and safety](https://www.nccih.nih.gov/health/meditation-and-mindfulness-effectiveness-and-safety)，E；NHS [PMDD](https://www.nhs.uk/conditions/pmdd-premenstrual-dysphoric-disorder/)，E | 通用压力管理、危急求助、安全说明 | 用自行原创中文练习、避免直接复制手册；心理危机优先求助，无自诊。中国12356心理援助官方线索：[国家卫健委 2025](https://en.nhc.gov.cn/2025-02/14/c_86388.htm)，上线前核对实际地区可用性，非急救替代 |

## 4. 其他女性健康

| ID | 来源与类型 | 要点 / 设计边界 |
|---|---|---|
| H01 | Bull 等，WHO 2020活动指南，BJSM，[10.1136/bjsports-2020-102955](https://bjsm.bmj.com/content/54/24/1451)，G | 一般成人每周150–300min中等或75–150min高强度等效、有力量活动每周至少2天；因人循序渐进。用户自己定目标，年龄不明/孕产/有医嘱限制不自动套用。 |
| H02 | Watson 等，AASM/SRS 2015成人睡眠共识，[DOI 10.5664/jcsm.4758](https://pmc.ncbi.nlm.nih.gov/articles/PMC4442216/)，G | 健康18–60成人规律≥7小时的一般建议；不是个人处方或诊断。按7日有记录中位数/覆盖率展示。 |
| H03 | FIGO 2018术语 [DOI 10.1002/ijgo.12666](https://doi.org/10.1002/ijgo.12666)，G；2023综述 [DOI 10.1002/ijgo.14946](https://pmc.ncbi.nlm.nih.gov/articles/PMC10952771/) | 自然周期成人的出血频率/时长/规律性参考（24–38日，连续出血≤8日，规律性年龄相关）；不适用于妊娠、产后、激素避孕等场景。App不以阈值判疾病，优思悦仅展示实际出血。 |
| H04 | Bull 等，2019 612,613自然周期队列，[DOI 10.1038/s41746-019-0152-7](https://doi.org/10.1038/s41746-019-0152-7)，OBS；2020大规模周期研究，[DOI 10.1038/s41746-020-0269-8](https://doi.org/10.1038/s41746-020-0269-8)，OBS | 周期并非恒定28天，数据由自报/应用使用行为影响；首项排除未识别排卵周期、厂商资助。不能单靠记录或药板预测排卵。 |
| H05 | Johnson 等，2018，[PMID 29749274](https://pubmed.ncbi.nlm.nih.gov/29749274/)，DOI [10.1080/03007995.2018.1475348](https://doi.org/10.1080/03007995.2018.1475348)，OBS；Worsfold 等，周期跟踪App测试，[PMID 34629005](https://pubmed.ncbi.nlm.nih.gov/34629005/) | 同一周期长度的排卵日仍有变异；5组虚构画像/10款App的测试显示预测差异，36项排卵预测仅3项准确。仅按长度预测排卵不可依赖。维持非避孕工具定位。 |
| H06 | 宫颈癌筛查中国七学会2023指南，[原文](https://www.sciencedirect.com/science/article/pii/S2667164623000891)，G；[国家卫健委2022公共筛查项目](https://www.nhc.gov.cn/fys/c100078/202201/e4209b0a6e604f6aba3e793d8eddebf3/files/1733998298755_31891.pdf)，G | 指南一般25–64岁、HPV或联合检测5年/细胞学3年；公共项目35–64岁是不同范围；任何个体筛查间隔要结合年龄、病史和结果，App仅提供科普/用户自定日期，不自动生成筛查方案。 |
| H07 | Zhang 等，JAMA Oncology 2021，中国多中心RCT 60,732名35–64岁，[PMID 33377903](https://pubmed.ncbi.nlm.nih.gov/33377903/)，DOI [10.1001/jamaoncol.2020.6575](https://doi.org/10.1001/jamaoncol.2020.6575) | 支持高危HPV初筛策略在研究人群中的价值；不自动解释筛查结果或适用范围。 |
| H08 | Dumoulin 等，Cochrane 2018，[DOI 10.1002/14651858.CD005654.pub4](https://doi.org/10.1002/14651858.CD005654.pub4)，[概要](https://www.cochrane.org/evidence/CD005654_pelvic-floor-muscle-training-urinary-incontinence-women)，SR | 特定压力性尿失禁试验4项165人报告治愈56% vs6%（RR8.38，3.68–19.07）；不代表所有女性适合或都需凯格尔训练。后续才考虑专业指导，疼痛、孕产、术后、盆底过紧先评估，不自动给训练剂量。 |
| H09 | NHS [Ectopic pregnancy](https://www.nhs.uk/conditions/ectopic-pregnancy/) 与 P09 | 可能妊娠伴腹痛或出血需及时专业评估；剧痛、晕厥等急症立即就医。App不得以无阳性测试或出血记录排除妊娠风险。 |
| H10 | 2023 [Menstrual Cycle Tracking Apps: An Applied Combined Medical and Data Privacy Scoring](https://pubmed.ncbi.nlm.nih.gov/37697855/)，OBS | 评估中89% App拥有不必要权限；不外推本App。数据最小化与透明权限是设计需求。保持健康数据本地处理，不能等同宣称绝对隐私。 |
| H11 | WHO [Self-care for health and well-being](https://www.who.int/news-room/fact-sheets/detail/self-care-health-interventions)，G/E | 自我照护补充而非替代专业医疗；循证、明确适用性与风险、可获得专业帮助，非诊疗或危机替代。 |

## 5. 证据到产品的结论及上线前核查清单

- 经期：P01–P10 → 痛感和影响记录、可选非药物照护、长期回顾、及时就医。
- 用药：M01–M12 → 原处方提醒和如实记录、显式核实异常、药师与本地标签入口；中国原研当前批准说明书仍待核验；严禁按海外指南直接生成个体处方。对于处方选择/剂量/副作用判定，无应用自动逻辑。
- 情绪：E01–E09 → 自选短时舒缓与可停止练习、日记/描述性统计；不替代心理治疗。
- 其他：H01–H11 → 活动、睡眠、实际出血回顾、用户自定检查提醒、遵循隐私与专业帮助边界。
- 确认目标人群、地区、审核者及每条卡复核日期；重新核对指南/说明书原件与最新版本。论文摘要或 AI 审校不代表个体医学/药学诊疗或适用性评估。未检索到/未验证的临床功能标“待评估”。不宣称PILLBOX有效改善疼痛、依从性、避孕率、焦虑或疾病结局；如欲此类声称，需独立合规临床研究。
- 对论文及专业工具版权：仅原创摘要与链接；问卷（如DRSP）、量表及脚本不得在未确认许可情况下逐项复制。一般自评0–10仅用作主观记录，不做诊断性量表。
- 审核责任：AI 辅助研究与审校，维护者确认语义、来源、提示和版本，用户决定产品发布。通用低风险内容按证据核查、工程验收流程推进；不确定的临床/药品信息不显示为个体指导，建议用户遵医嘱。未完成独立医务人员审核，亦不宣称已验证临床算法。


## 6. 二次循证审校记录（2026-12-30）

方式：对主要用户可见建议核对原始来源、原文适用对象、研究局限与可执行措辞；不将论文总体效果转换为用户个人疗效。审校者为 AI 助手（非执业医师或药师，非临床认证）。以下是审校意见，不是产品发布或医学诊疗许可：

| 候选内容 | 本轮再次核实来源 | 结论及最终建议措辞 |
|---|---|---|
| 温暖热敷 / 舒适活动 | [NHS Period pain](https://www.nhs.uk/symptoms/period-pain/)、[P01 原文](https://doi.org/10.3389/fmed.2025.1730505)、[Cochrane 运动综述](https://www.cochrane.org/evidence/CD004142_exercise-dysmenorrhoea) | 可作一般教育：可以尝试温暖热敷、舒适时轻柔活动。不保证缓解；热疗方式异质、运动证据低，不给处方式疗程。严重或异常症状及时寻求帮助。 |
| 服药提醒 / 说明书核实 | [FDA/DailyMed Yaz](https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=065f33e4-b587-4e66-b896-ca9ab7b7c876)、[CDC U.S. SPR](https://www.cdc.gov/contraception/hcp/usspr/combined-hormonal-contraceptives.html) | 仅提醒按既有医嘱和说明书、记录真实服用。漏服、呕吐/腹泻及新药情况提示医生药师咨询；中国原研最新版未取得，不移植美国处理规则。 |
| 自愿情绪日记、舒适放松 | [E01 全文](https://pmc.ncbi.nlm.nih.gov/articles/PMC10872959/)、[NCCIH](https://www.nccih.nih.gov/health/meditation-and-mindfulness-effectiveness-and-safety) | 可作一般舒缓练习，正念App短期整体小效应，不宣称本App治疗焦虑、抑郁、PMS/PMDD；不适可停止，危急求助优先。 |
| 活动、睡眠 | [WHO 活动指南](https://www.who.int/europe/news-room/fact-sheets/item/physical-activity/)、[AASM 睡眠共识](https://pmc.ncbi.nlm.nih.gov/articles/PMC4442216/) | 通用成人建议只在适合人群展示，允许自选小目标；不根据周期或单日睡眠判健康状态。 |
| 疼痛或出血求助 | [NHS Pelvic pain](https://www.nhs.uk/symptoms/pelvic-pain/) | 用权威教育作为常驻何时就医提示；严重/加重症状及时求助，未知输入不排除风险。具体急救渠道按当地核实，非风险评分。 |

**统一用户可见提示：健康建议，仅供参考。专业医疗及用药问题请遵医嘱。** 详情进一步说明不提供诊断、治疗；必要时咨询医生或药师。提示须醒目可读，不能只在设置或用户协议中出现，也不能用免责声明替代内容边界。见 [功能设计 §2.1](women-health-design.md#21-明确且醒目的遵医嘱提示2026-12-30-产品确认)。
