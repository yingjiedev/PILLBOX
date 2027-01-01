package com.pillbox.core.healthui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pillbox.core.designsystem.R as DesignR
import com.pillbox.core.designsystem.theme.PillboxColor
import com.pillbox.core.model.health.BundledHealthContent
import com.pillbox.core.model.health.HealthCard
import com.pillbox.core.model.health.HealthCatalogResult
import com.pillbox.core.model.health.HealthContentCatalog
import com.pillbox.core.model.health.HealthEducationNotice
import com.pillbox.core.model.health.HealthTopic
import com.pillbox.core.model.health.browse
import java.time.LocalDate

private val Rose = Color(0xFF8D2850)
private val Muted = PillboxColor.OnSurfaceMuted
private val Divider = Color(0xFFE2D7DF)

private val HealthTopic.title: String get() = when (this) {
    HealthTopic.PAIN -> "痛经舒缓知识"
    HealthTopic.PERIOD -> "经期健康"
    HealthTopic.MEDICATION -> "用药知识"
    HealthTopic.RELAX -> "放松与冥想"
}

private val HealthTopic.subtitle: String get() = when (this) {
    HealthTopic.PAIN -> "了解舒缓方式与注意事项"
    HealthTopic.PERIOD -> "了解经期与长期健康"
    HealthTopic.MEDICATION -> "药品说明书 · 专业咨询"
    HealthTopic.RELAX -> "按需了解呼吸与放松知识"
}

private val HealthTopic.icon: ImageVector get() = when (this) {
    HealthTopic.PAIN -> Icons.Outlined.AutoStories
    HealthTopic.PERIOD -> Icons.Outlined.WaterDrop
    HealthTopic.MEDICATION -> Icons.Outlined.Medication
    HealthTopic.RELAX -> Icons.Outlined.Spa
}

/**
 * A2: subordinate link. The calling screen owns visibility and retains its original state underneath
 * the reading dialog. Only a boolean and an optional card ID are saved; no symptom or card text.
 */
@Composable
fun HealthKnowledgeEntry(
    topic: HealthTopic,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable(topic.name) { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalInputModeManager.current
    var restoreFocus by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (!open && restoreFocus) {
            restoreFocus = false
            if (keyboard.inputMode == InputMode.Keyboard) {
                withFrameNanos { }
                focusRequester.requestFocus()
            }
        }
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp)).focusRequester(focusRequester)
            .clickable(role = Role.Button, onClickLabel = "阅读健康知识") { open = true }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(width = 40.dp, height = 38.dp), contentAlignment = Alignment.Center) {
            Image(
                painterResource(DesignR.drawable.journal_wash), null,
                modifier = Modifier.size(width = 40.dp, height = 30.dp),
                contentScale = ContentScale.FillBounds, alpha = .57f,
            )
            Icon(topic.icon, null, Modifier.size(23.dp), tint = Rose)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(topic.title, color = Rose, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(topic.subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Rose)
    }
    if (open) {
        HealthKnowledgeDialog(topic, today, onDismiss = { restoreFocus = true; open = false })
    }
}

/**
 * Always resolve from today's gated catalog, including after process restore and local date updates.
 * The injectable catalog is for synthetic previews/tests; caller does not infer product, age or region.
 * No network, record mutation, alarm, timer or medical decision is exposed by this component.
 */
@Composable
fun HealthKnowledgeDialog(
    topic: HealthTopic,
    today: LocalDate,
    onDismiss: () -> Unit,
    catalog: HealthContentCatalog? = BundledHealthContent.catalog,
) {
    var selectedId by rememberSaveable(topic.name) { mutableStateOf<String?>(null) }
    val snapshot = remember(topic, today, catalog) { topic.browse(catalog, today) }
    // Do not save a card object; old titles, text and sources disappear if gate eligibility changes.
    val selected = snapshot.cards.firstOrNull { it.id == selectedId }
    // A gated P0 education card is visible first, not buried under decorative article cards.
    // Its presence depends solely on the catalog, never on recorded symptoms, board or inferred risk.
    val priorityHelp = snapshot.cards.firstOrNull {
        it.id == "PAIN_HELP" || it.id == "PILL_CONCERN" || it.id == "MOOD_HELP"
    }
    val topicScroll = rememberScrollState()
    val atDetail = selectedId != null
    fun back() {
        if (atDetail) selectedId = null else onDismiss()
    }
    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color(0xFFFFFDFE)).safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().fillMaxSize()
                    .padding(horizontal = 20.dp).semantics { paneTitle = "健康知识" },
            ) {
                val backFocus = remember { FocusRequester() }
                val keyboard = LocalInputModeManager.current
                LaunchedEffect(atDetail) {
                    if (keyboard.inputMode == InputMode.Keyboard) backFocus.requestFocus()
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).focusRequester(backFocus)
                        .clickable(role = Role.Button) { back() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Rose)
                    Text(if (atDetail) "返回健康知识" else "返回原页面", color = Rose,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = Divider)
                val detailScroll = key(selectedId) { rememberScrollState() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(if (atDetail) detailScroll else topicScroll)
                        .padding(top = 18.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (selected != null) {
                        Text(topic.title, color = Rose, style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        selected?.title ?: topic.title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = PillboxColor.OnSurface,
                    )
                    Notice(topic)
                    if (!atDetail && priorityHelp != null) {
                        PriorityHelpPanel(priorityHelp) { selectedId = priorityHelp.id }
                    } else if (selected != null && selected.id != priorityHelp?.id && priorityHelp != null) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClickLabel = if (topic == HealthTopic.RELAX) "阅读求助提示" else "阅读就医提示") { selectedId = priorityHelp.id },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = Color(0xFF89452F))
                            Text(if (topic == HealthTopic.RELAX) "先了解何时需要求助" else "先了解何时需要就医", Modifier.weight(1f), color = Rose,
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Rose)
                        }
                    }
                    when {
                        selected != null -> {
                            ArticleBody(selected)
                        }
                        atDetail || snapshot.cards.isEmpty() -> {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("暂无可展示的建议", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                Text("内容完成审校并符合展示条件后，才会在这里出现。",
                                    style = MaterialTheme.typography.bodyMedium, color = Muted,
                                    textAlign = TextAlign.Center)
                            }
                        }
                        else -> {
                            Text("健康知识", Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Column {
                                snapshot.cards.filterNot { it.id == priorityHelp?.id }.forEach { card ->
                                    key(card.id) { TopicCard(card) { selectedId = card.id } }
                                }
                            }
                        }
                    }
                    ReadingSection(
                        if (atDetail) "何时寻求帮助" else "需要帮助时",
                        if (topic == HealthTopic.RELAX) HealthEducationNotice.RELAX_HELP else HealthEducationNotice.HELP,
                    )
                    HorizontalDivider(color = Divider)
                    key(selected?.id) { EvidenceSection(selected, snapshot, catalog?.catalogVersion) }
                }
            }
        }
    }
}

@Composable
private fun Notice(topic: HealthTopic) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color(0xFFF6F2F4))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = Rose)
            Text(HealthEducationNotice.TITLE, Modifier.weight(1f), color = Rose,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
        Text(HealthEducationNotice.TEXT, color = PillboxColor.OnSurface,
            style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
        if (topic == HealthTopic.MEDICATION) {
            Text(HealthEducationNotice.MEDICATION, color = Rose,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        } else if (topic == HealthTopic.RELAX) {
            Text(HealthEducationNotice.RELAX, color = Rose,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ArticleBody(card: HealthCard) {
    // A figure is paired with the exact reviewed text. Do not add health instructions for
    // synthetic/alternate catalogs, expired cards or future unreviewed revisions.
    val bundled = card == BundledHealthContent.catalog.cards.firstOrNull { it.id == card.id }
    val warm = bundled && card.id == "PAIN_WARM"
    if (warm) {
        Text("热敷位置示意", Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = PillboxColor.OnSurface)
        Image(
            painterResource(R.drawable.health_heat_position),
            contentDescription = "清醒舒适坐靠，包有毛巾的热水袋轻放在肚脐下方的小腹，不直接接触皮肤",
            modifier = Modifier.fillMaxWidth().aspectRatio(320f / 168f),
            contentScale = ContentScale.Fit,
        )
        Text("图示：清醒时舒适坐靠；隔毛巾轻放在肚脐下方的小腹。姿势仅为示意，按个人舒适程度选择。",
            style = MaterialTheme.typography.bodySmall, color = Muted, lineHeight = 19.sp)
    }
    if (bundled && card.id == "MOOD_BREATHE") {
        Text("舒服的支撑姿势", Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = PillboxColor.OnSurface)
        Image(
            painterResource(R.drawable.health_relax_posture),
            contentDescription = "坐靠有支撑的椅子，脚获得支撑，肩膀和手臂放松；姿势仅为示意，可自行选择",
            modifier = Modifier.fillMaxWidth().aspectRatio(320f / 168f),
            contentScale = ContentScale.Fit,
        )
        Text("图示：让背部、双脚有支撑，手臂自然放松。也可以躺靠或选择其他舒服、安全的位置，不必照做。",
            style = MaterialTheme.typography.bodySmall, color = Muted, lineHeight = 19.sp)
    }
    ReadingSection(
        if (card.id == "PAIN_HELP" || card.id == "PILL_CONCERN" || card.id == "MOOD_HELP") "及时寻求帮助" else "可以做什么",
        card.actionText,
    )
    if (bundled) {
        // Figures and worked examples answer a concrete reader question; do not use generic
        // cover art on entries that do not need a physical instruction.
        when (card.id) {
            "MOOD_BREATHE" -> ReadingExample(
                "按自己的节奏试试",
                listOf("坐稳或躺靠" to "选择舒服、安全的姿势", "自然呼吸" to "留意吸气和呼气", "结束" to "不必计时，随时停止"),
                "没有规定的呼吸频率或完成目标；不舒服时立即停止。",
            )
            "MOOD_GROUND" -> ReadingExample(
                "选一个感官试试",
                listOf("看" to "留意一个普通物品", "听" to "留意一个周围声音", "触" to "留意身体被支撑的感觉"),
                "可只选一种、睁眼完成，也可以什么都不做。",
            )
            "MOOD_REST" -> ReadingExample(
                "睡前安静一下（示例）",
                listOf("环境" to "减少光线和声音干扰", "活动" to "选择轻松的纸质阅读", "结束" to "想休息时就结束"),
                "不设达标时长，不要求一定入睡。",
            )
            "MOOD_NOTE" -> ReadingExample(
                "记录示例（非本人记录）",
                listOf("此刻感受" to "低落", "生活影响" to "今天难以集中注意", "补充" to "只记自己愿意写的内容"),
                "只作表达示例，不是健康分或疾病判断。",
            )
            "PILL_YAZ_LABEL" -> ReadingExample(
                "拿到新药盒时核对",
                listOf("药盒" to "药名、规格、持有人", "包装" to "有效期、是否完好", "说明书" to "保留中国上市版、留意修订日期"),
                "仅作核对清单，不凭颜色、格数识别药品。如不确定，请咨询医生或药师。",
            )
            "PILL_VERIFY" -> ReadingExample(
                "核实前准备（示例）",
                listOf("药品名称" to "核对随药包装", "实际服用时间" to "确认后再记录", "不确定的情况" to "如实告诉医生或药师"),
                "这不是补服步骤或处方；不确定时及时咨询。",
            )
            "PAIN_RECORD" -> ReadingExample(
                "快记示例（非本人记录）",
                listOf("痛经" to "轻度", "情绪" to "平稳", "精力" to "一般", "睡眠" to "未填写"),
                "示例仅说明如何记录；未填写不代表没有症状。",
            )
            "BLEED_REVIEW" -> ReadingExample(
                "记录示例（虚构日期）",
                listOf("开始出血" to "12 月 1 日", "结束出血" to "12 月 5 日", "补充说明" to "可自行另记经量及不适"),
                "这里只回顾已发生的记录，不预测下次日期或排卵。",
            )
            else -> Unit
        }
    }
    HorizontalDivider(color = Divider)
    ReadingSection("注意与适用限制", card.precautions, warning = true)
    HorizontalDivider(color = Divider)
}

@Composable
private fun ReadingExample(title: String, rows: List<Pair<String, String>>, caption: String) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFFF6F2F4), RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, color = PillboxColor.OnSurface)
        rows.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodyMedium)
                Text(value, Modifier.weight(1.4f), color = PillboxColor.OnSurface,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        HorizontalDivider(color = Divider)
        Text(caption, color = Muted, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp)
    }
}

@Composable
private fun PriorityHelpPanel(card: HealthCard, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFF9EEE8)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Color(0xFF89452F))
            Text(card.title, Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = Color(0xFF683521))
        }
        Text(card.actionText, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurface)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = "打开就医提示及来源", onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("查看注意事项与来源", Modifier.weight(1f), color = Rose,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Rose)
        }
    }
}

private fun HealthCard.summary(): String? = when (id) {
    "MOOD_BREATHE" -> "舒适姿势、自然呼吸，可随时停止"
    "MOOD_GROUND" -> "留意身边的物品、声音或触感"
    "MOOD_REST" -> "按舒适程度安排睡前休息"
    "MOOD_NOTE" -> "自愿记录，帮助表达实际感受"
    "PILL_VERIFY" -> "区分未记录与未服用，了解如何核实"
    "PILL_YAZ_LABEL" -> "适用于自行核对拜耳原研包装和说明书"
    "PAIN_WARM" -> "热敷位置与防烫注意事项"
    "PAIN_GENTLE_MOVE" -> "按自己的节奏活动，感到不适就停下"
    "PAIN_RECORD" -> "记录实际感受，方便回顾与咨询"
    "HABIT_ACTIVITY" -> "从容易坚持的日常活动开始"
    "HABIT_SLEEP" -> "规律作息，留意睡眠质量"
    "BLEED_REVIEW" -> "回顾实际日期和持续时间"
    else -> null
}

@Composable
private fun TopicCard(card: HealthCard, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClickLabel = "阅读全文", onClick = onOpen)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.title, color = PillboxColor.OnSurface,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            // Summaries are editorial index labels, not additional advice for an arbitrary catalog.
            if (card == BundledHealthContent.catalog.cards.firstOrNull { it.id == card.id }) {
                card.summary()?.let {
                    Text(it, color = Muted, style = MaterialTheme.typography.bodySmall, lineHeight = 19.sp)
                }
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Muted)
    }
    HorizontalDivider(color = Divider)
}

@Composable
private fun ReadingSection(title: String, text: String, warning: Boolean = false) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = if (warning) Color(0xFF89452F) else PillboxColor.OnSurface)
        Text(text, style = MaterialTheme.typography.bodyMedium, fontSize = 15.sp,
            lineHeight = 24.sp, color = PillboxColor.OnSurface)
    }
}

@Composable
private fun EvidenceSection(card: HealthCard?, snapshot: HealthCatalogResult, version: String?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
            role = Role.Button, onClickLabel = if (expanded) "收起" else "展开",
        ) { expanded = !expanded },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (card == null) "内容来源与审校说明" else "证据来源与审校",
            Modifier.weight(1f), color = Rose, style = MaterialTheme.typography.titleMedium)
        Text(if (expanded) "⌄" else "›", color = Rose)
    }
    if (expanded) {
        if (card == null) {
            Text("正式建议将列出可追溯证据、适用限制及审校日期。",
                color = Muted, style = MaterialTheme.typography.bodySmall)
        } else {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "目录版本：${version.orEmpty()}\n来源核对：${card.review.sourceCheckedAt}\n" +
                            "编辑审校：${card.review.editorApprovedAt}\n下次复核：${card.review.reviewDue}\n通用科普编辑核查，非独立临床审校。",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                    )
                    snapshot.sources.filter { it.id in card.sourceIds }.forEach { source ->
                        Text(
                            "${source.id} · ${source.citation}\n${source.urls.joinToString("\n")}\n${source.limitation}",
                            style = MaterialTheme.typography.bodySmall, color = Muted,
                        )
                    }
                }
            }
        }
    }
}
