package com.pillbox.core.healthui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.FavoriteBorder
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
    // Its presence depends solely on the catalog, never on a recorded pain level or inferred risk.
    val painHelp = snapshot.cards.firstOrNull { it.id == "PAIN_HELP" }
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
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFFFFFAFD), Color(0xFFF7F0F9))),
            ).safeDrawingPadding(),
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
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(backFocus)
                        .clickable(role = Role.Button) { back() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = Rose)
                    Text(if (atDetail) "返回健康知识" else "返回原页面", color = Rose,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                val detailScroll = key(selectedId) { rememberScrollState() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(if (atDetail) detailScroll else topicScroll)
                        .padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (atDetail) "健康知识 · 日常照护" else "有时 · 健康知识",
                        color = PillboxColor.Accent, style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        selected?.title ?: topic.title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = PillboxColor.OnSurface,
                    )
                    Notice(topic)
                    if (!atDetail && painHelp != null) {
                        PainHelpPanel(painHelp) { selectedId = painHelp.id }
                    } else if (selected != null && selected.id != painHelp?.id && painHelp != null) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClickLabel = "阅读就医提示") { selectedId = painHelp.id },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = Rose)
                            Text("先了解何时需要就医", Modifier.weight(1f), color = Rose,
                                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Rose)
                        }
                    }
                    when {
                        selected != null -> {
                            if (selected.id == "PAIN_HELP") {
                                KnowledgeSection(Icons.Outlined.WarningAmber, "及时寻求帮助", selected.actionText,
                                    Color(0xFFF8E7DF), Color(0xFF9B5A49))
                                ArticleArt(selected.id)
                            } else {
                                ArticleArt(selected.id)
                                KnowledgeSection(Icons.Outlined.AutoStories, "可以做什么", selected.actionText)
                            }
                            KnowledgeSection(Icons.Outlined.WarningAmber, "注意与适用限制", selected.precautions,
                                Color(0xFFF8E7DF), Color(0xFF9B5A49))
                        }
                        atDetail || snapshot.cards.isEmpty() -> {
                            ArticleArt(null)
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
                            HorizontalDivider(color = Divider)
                        }
                        else -> {
                            Text("健康知识", Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            snapshot.cards.filterNot { it.id == painHelp?.id }.forEach { card ->
                                key(card.id) { TopicCard(card) { selectedId = card.id } }
                            }
                        }
                    }
                    KnowledgeSection(
                        Icons.Outlined.FavoriteBorder,
                        if (atDetail) "何时寻求帮助" else "需要帮助时",
                        HealthEducationNotice.HELP,
                        PillboxColor.TileLilac, Color(0xFF74588A),
                    )
                    key(selected?.id) { EvidenceSection(selected, snapshot, catalog?.catalogVersion) }
                }
            }
        }
    }
}

@Composable
private fun Notice(topic: HealthTopic) {
    val shape = RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(PillboxColor.AccentContainer)
            // Left accent spans the entire panel even with larger text.
            .drawBehind { drawRect(PillboxColor.JournalRose, size = Size(3.dp.toPx(), size.height)) }
            .padding(start = 15.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(HealthEducationNotice.TITLE, color = PillboxColor.OnAction,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(HealthEducationNotice.TEXT, color = PillboxColor.OnAction,
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        if (topic == HealthTopic.MEDICATION) {
            Text(HealthEducationNotice.MEDICATION, color = PillboxColor.OnAction,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ArticleArt(cardId: String?) {
    // Illustration is decorative and never a medical instruction. Future cards use neutral book art.
    val warm = cardId == "PAIN_WARM"
    Image(
        painterResource(if (warm) R.drawable.health_warm else R.drawable.health_book), null,
        modifier = Modifier.fillMaxWidth().aspectRatio(if (warm) 360f / 174f else 360f / 154f)
            .clip(RoundedCornerShape(18.dp)),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun PainHelpPanel(card: HealthCard, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF8E7DF)).padding(12.dp),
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

@Composable
private fun TopicCard(card: HealthCard, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(Color(0xFFFFFAFD)).border(1.dp, Divider, shape)
            .clickable(role = Role.Button, onClickLabel = "阅读全文", onClick = onOpen),
    ) {
        ArticleArt(card.id)
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("日常照护", color = PillboxColor.Accent, style = MaterialTheme.typography.labelMedium)
            Text(card.title, color = PillboxColor.OnSurface,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("了解适用方式与注意事项", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Text("阅读全文 ›", color = Rose, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun KnowledgeSection(
    icon: ImageVector,
    title: String,
    text: String,
    background: Color = PillboxColor.AccentContainer,
    accent: Color = PillboxColor.Accent,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).background(background, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = PillboxColor.OnSurface)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = PillboxColor.OnSurfaceVariant)
        }
    }
    HorizontalDivider(color = Divider)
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
