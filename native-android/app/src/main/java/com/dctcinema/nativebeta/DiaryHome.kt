package com.dctcinema.nativebeta

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val ink = DctForeground
private val muted = DctMuted
private val edge = Color.White.copy(alpha = .12f)
private val LocalHomeGap = staticCompositionLocalOf { 20.dp }
private val LocalCompactHomeHeader = staticCompositionLocalOf { false }

@Composable
private fun Modifier.homeGlass(radius: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape)
        .background(dctGlass(MaterialTheme.colorScheme.background == Color.Black))
        .border(1.dp, edge, shape)
        .drawBehind { drawRect(Color.White.copy(alpha = .08f), size = size.copy(height = 1.dp.toPx())) }
}

@Composable
internal fun CinemaHeader(
    tab: String, amoled: Boolean, photo: String?,
    onCalendar: () -> Unit, onVault: () -> Unit, onSettings: () -> Unit,
    onChooseMonth: () -> Unit, onRefresh: () -> Unit, refreshing: Boolean,
    onReviews: (() -> Unit)? = null, onSpending: (() -> Unit)? = null, onMemories: (() -> Unit)? = null
) {
    var menu by remember(tab) { mutableStateOf(false) }
    val home = tab == "Home"
    // Both page layouts already apply safeDrawing. Only add the gap left by a short status bar.
    val topGap = (12.dp - WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()).coerceAtLeast(0.dp)
    val hideSubtitle = (home && LocalCompactHomeHeader.current) ||
        ((tab == "Masterpiece" || tab == "Insights" || tab == "Reviews" || tab == "Spending" || tab == "Memories" || tab == "Calendar") && LocalConfiguration.current.screenWidthDp <= 340)
    val control = Modifier.size(40.dp).clip(CircleShape)
        .background(dctGlass(amoled)).border(1.dp, edge, CircleShape)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = topGap, bottom = LocalHomeGap.current),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { menu = true }
                    .semantics {
                        contentDescription = "Open Cinema Hub"
                        stateDescription = if (menu) "Expanded" else "Collapsed"
                    },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (photo == null) CinemaEmblem(Modifier.size(40.dp))
                else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, edge, RoundedCornerShape(12.dp))) {
                    NativePosterImage(photo, "", Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    Text("DCT CINEMA", letterSpacing = 2.2.sp, color = muted, fontSize = 11.sp,
                        lineHeight = 16.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!hideSubtitle) {
                        Text(if (home) "Every film. Every memory." else tab,
                            fontFamily = DctSerif, fontWeight = FontWeight.Normal,
                            fontSize = if (home) 22.sp else 24.sp, lineHeight = if (home) 24.sp else 30.sp,
                            color = ink, maxLines = if (home) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (menu) CinemaHub(amoled, close = { menu = false }, calendar = { menu = false; onCalendar() }) {
                if (onReviews != null) HubShortcut("Personal Reviews") { menu = false; onReviews() }
                if (onMemories != null) HubShortcut("Cinema Memories") { menu = false; onMemories() }
                if (onSpending != null) HubShortcut("Spending Tracker") { menu = false; onSpending() }
                if (home) {
                    HubShortcut("Choose viewing month") { menu = false; onChooseMonth() }
                    HubShortcut("Refresh diary", enabled = !refreshing) { menu = false; onRefresh() }
                }
            }
        }
        if (home) Box(control.clickable(role = Role.Button, onClick = onVault)
            .semantics { contentDescription = "Gift card vault" }, contentAlignment = Alignment.Center) {
            CinemaTabIcon("Gift Cards", ink, Modifier.size(20.dp))
        }
        Box(control.clickable(role = Role.Button, onClick = onSettings)
            .semantics { contentDescription = "Settings" }, contentAlignment = Alignment.Center) {
            CinemaSettingsIcon(ink, Modifier.size(20.dp))
        }
    }
}

@Composable
private fun CinemaHub(amoled: Boolean, close: () -> Unit, calendar: () -> Unit, shortcuts: @Composable () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            progress.animateTo(1f, tween(180, easing = CubicBezierEasing(0f, 0f, .58f, 1f)))
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val compact = maxWidth <= 380.dp
            val top = if (maxHeight < 360.dp) 16.dp else 76.dp
            val shape = RoundedCornerShape(24.dp)
            val panel = if (amoled) Modifier.background(Color(0xFF080808))
                else Modifier.background(Brush.linearGradient(listOf(Color(0xF7232742), Color(0xFA0A0F1E))))
            Box(Modifier.matchParentSize().clickable(indication = null, interactionSource = null, onClick = close)
                .semantics { contentDescription = "Close Cinema Hub" })
            Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = top, bottom = 16.dp)) {
                Column(Modifier.widthIn(max = 350.dp).fillMaxWidth()
                    .graphicsLayer {
                        alpha = progress.value
                        translationY = -7.dp.toPx() * (1f - progress.value)
                        scaleX = .985f + .015f * progress.value
                        scaleY = scaleX
                    }
                    .testTag("cinema-hub").semantics { paneTitle = "Cinema Hub" }
                    .shadow(if (amoled) 0.dp else 18.dp, shape).clip(shape).then(panel)
                    .border(1.dp, if (amoled) edge else Color(0x3DD3BEFF), shape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()).padding(if (compact) 14.dp else 17.dp)) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("YOUR PERSONAL THEATRE", color = Color(0xFFAEB8D3), fontSize = 10.sp,
                                lineHeight = 20.sp, letterSpacing = 1.sp)
                            Text("Cinema Hub", Modifier.semantics { heading() }, color = ink, fontSize = 14.sp,
                                fontWeight = FontWeight.Bold, lineHeight = 21.sp, letterSpacing = .7.sp)
                        }
                        Canvas(Modifier.size(24.dp)) {
                            val color = Color(0xFFB9A4DC)
                            drawRoundRect(color, Offset(2.dp.toPx(), 5.dp.toPx()), Size(20.dp.toPx(), 15.dp.toPx()),
                                CornerRadius(2.dp.toPx()), style = Stroke(1.6.dp.toPx()))
                            drawLine(color, Offset(2.dp.toPx(), 10.dp.toPx()), Offset(22.dp.toPx(), 10.dp.toPx()), 1.6.dp.toPx())
                            for (x in listOf(5, 11, 17)) drawLine(color, Offset(x.dp.toPx(), 5.dp.toPx()),
                                Offset((x+3).dp.toPx(), 10.dp.toPx()), 1.6.dp.toPx())
                        }
                    }
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HubTile("Cinema Calendar", compact, amoled, calendar)
                        HubTile("Cinema Wrapped", compact, amoled, null)
                    }
                    // Retain the native diary actions below the website's two destinations.
                    Spacer(Modifier.height(8.dp))
                    shortcuts()
                }
            }
        }
    }
}

@Composable
private fun RowScope.HubTile(label: String, compact: Boolean, amoled: Boolean, action: (() -> Unit)?) {
    // The website's global button rule overrides the local tile radius.
    val shape = CircleShape
    val active = action != null
    Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = 58.dp).graphicsLayer { alpha = if (active) 1f else .72f }
        .clip(shape).background(if (amoled) Color(0xFF111111) else Color.White.copy(alpha = .055f))
        .border(1.dp, Color(0x1FCDD7FF), shape).clickable(enabled = active, role = Role.Button) { action?.invoke() }
        .padding(if (compact) 9.dp else 11.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)) {
        Canvas(Modifier.size(20.dp)) {
            val color = Color(0xFFD3A0FF)
            val stroke = 1.5.dp.toPx()
            fun line(x: Int, y: Int, toX: Int, toY: Int) = drawLine(color,
                Offset(x.dp.toPx(), y.dp.toPx()), Offset(toX.dp.toPx(), toY.dp.toPx()), stroke, StrokeCap.Round)
            if (active) {
                drawRoundRect(color, Offset(2.dp.toPx(), 4.dp.toPx()), Size(16.dp.toPx(), 14.dp.toPx()),
                    CornerRadius(2.dp.toPx()), style = Stroke(stroke))
                line(6, 2, 6, 6)
                line(14, 2, 14, 6)
                line(2, 8, 18, 8)
                for (x in 6..14 step 4) for (y in 11..14 step 3) drawCircle(color, stroke / 2, Offset(x.dp.toPx(), y.dp.toPx()))
            } else {
                line(10, 6, 10, 17)
                for (x in listOf(2, 18)) {
                    line(x, 4, x, 15)
                    line(x, 4, 10, 6)
                    line(x, 15, 10, 17)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = Color(0xFFF4F3FF), fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 11.sp else 12.sp, lineHeight = if (compact) 16.5.sp else 18.sp)
            if (!active) Text("Coming soon", Modifier.padding(top = 4.dp), color = Color(0xCCF4F3FF),
                fontSize = 10.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun HubShortcut(label: String, enabled: Boolean = true, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = if (enabled) ink else muted, fontSize = 13.sp, lineHeight = 18.sp)
        Text("›", color = muted, fontSize = 18.sp)
    }
}

/** Only the diary sits under this lens. No system screenshots or bitmaps are taken. */
@Composable
internal fun HomeSurface(
    amoled: Boolean, onTab: (String) -> Unit,
    indicator: TabIndicator = rememberTabIndicator("Home"), content: @Composable () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        // Apply each safe area once. Reserve room for the navigation lens on short screens.
        val status = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(12.dp)
        val availableHeight = maxHeight - status - bottom
        // The website drops the tagline at 340px. Share the recovered height
        // between the four section gaps before the summary.
        val compactHeader = maxWidth <= 340.dp
        val reserved = if (compactHeader) 530.dp else 560.dp
        val gap = ((availableHeight - reserved) / 4).coerceIn(8.dp, 20.dp)
        val scene = if (Build.VERSION.SDK_INT >= 31) rememberGraphicsLayer() else null
        val background = if (scene != null && Build.VERSION.SDK_INT >= 31) {
            val radius = with(LocalDensity.current) { 28.dp.toPx() }
            val effect = remember(radius) {
                val saturation = android.graphics.ColorMatrix().apply { setSaturation(1.8f) }
                android.graphics.RenderEffect.createColorFilterEffect(
                    android.graphics.ColorMatrixColorFilter(saturation),
                    android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
                ).asComposeRenderEffect()
            }
            Modifier.graphicsLayer { renderEffect = effect }.drawBehind {
                translate((size.width - scene.size.width) / 2f, size.height - scene.size.height + bottom.toPx()) {
                    drawLayer(scene)
                }
            }
        } else Modifier.background(MaterialTheme.colorScheme.background.copy(alpha = .85f))
        val record = if (scene == null) Modifier else Modifier.drawWithContent {
            scene.record { this@drawWithContent.drawContent() }
            drawLayer(scene)
        }
        CompositionLocalProvider(
            LocalContentColor provides ink,
            LocalCompactHomeHeader provides compactHeader,
            LocalHomeGap provides gap
        ) {
            Box(Modifier.fillMaxSize().then(record).dctBackdrop(amoled)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) { content() }
            Box(Modifier.align(Alignment.BottomCenter)) { CinemaTabBar("Home", amoled, background, indicator, onTab) }
        }
    }
}

@Composable
private fun DiarySearch(query: String, onQuery: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).homeGlass(99.dp).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.size(18.dp)) {
            val r = size.width * .30f
            val center = Offset(size.width * .42f, size.height * .42f)
            drawCircle(muted, r, center, style = Stroke(1.6.dp.toPx()))
            drawLine(muted, center + Offset(r * .73f, r * .73f), Offset(size.width * .90f, size.height * .90f),
                1.6.dp.toPx(), cap = StrokeCap.Round)
        }
        BasicTextField(query, onQuery, singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focusRequester).testTag("diary-search")
                .semantics { contentDescription = "Search your diary" },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            textStyle = TextStyle(fontFamily = DctInter, color = ink, fontSize = 15.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(DctPrimary), decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) Text("Search your diary", fontSize = 15.sp, lineHeight = 20.sp, color = muted)
                    inner()
                }
            })
        if (query.isNotBlank()) Box(Modifier.size(32.dp).clickable(role = Role.Button) {
            onQuery("")
            focusRequester.requestFocus()
        }
            .semantics { contentDescription = "Clear search" }, contentAlignment = Alignment.Center) {
            Text("×", fontSize = 20.sp, color = muted)
        }
    }
}

@Composable
private fun YearSelector(period: YearMonth, now: YearMonth, changeYear: (YearMonth) -> Unit, today: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.heightIn(min = 42.dp).homeGlass(99.dp).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(32.dp).clickable(enabled = period.year > 1900, role = Role.Button) {
                changeYear(period.minusYears(1))
            }.semantics { contentDescription = "Previous year" }, contentAlignment = Alignment.Center) { Text("‹", fontSize = 20.sp) }
            Text(period.year.toString(), Modifier.widthIn(min = 48.dp), fontSize = 14.sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Box(Modifier.size(32.dp).clickable(enabled = period.year < 9999, role = Role.Button) {
                changeYear(period.plusYears(1))
            }.semantics { contentDescription = "Next year" }, contentAlignment = Alignment.Center) { Text("›", fontSize = 20.sp) }
        }
        if (period != now) Text("Back to this month", Modifier.clickable(role = Role.Button, onClick = today)
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp), fontSize = 12.sp, color = DctPrimary, textAlign = TextAlign.End)
    }
}

@Composable
private fun MonthStrip(period: YearMonth, months: Map<String, List<Screening>>, choose: (YearMonth) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        val viewport = constraints.maxWidth
        LaunchedEffect(period, viewport, density) {
            val center = with(density) {
                16.dp.roundToPx() + (period.monthValue - 1) * (56.dp.roundToPx() + 8.dp.roundToPx()) + 28.dp.roundToPx()
            }
            scroll.scrollTo((center - viewport / 2).coerceAtLeast(0))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (index in 1..12) {
                val month = YearMonth.of(period.year, index)
                val active = period == month
                val count = months[month.toString()].orEmpty().size
                val shape = RoundedCornerShape(16.dp)
                val chip = if (active) Modifier.clip(shape).background(ink) else Modifier.homeGlass(16.dp)
                val color = if (active) MaterialTheme.colorScheme.background else muted
                Column(Modifier.width(56.dp).heightIn(min = 56.dp).then(chip)
                    .clickable(role = Role.Tab) { choose(month) }
                    .semantics { selected = active; contentDescription = month.format(monthLong) + if (count == 1) ", 1 visit" else ", $count visits" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                    Text(month.format(monthShort), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = color)
                    Text(count.toString(), fontSize = 12.sp, lineHeight = 16.sp, color = color)
                }
            }
        }
    }
}

private data class Totals(val count: Int, val paid: Double, val saved: Double) {
    val original get() = paid + saved
    val percent get() = if (original > 0.0) (100 * (saved / original).coerceIn(0.0, 1.0)).roundToInt() else 0
}

private fun List<Screening>.totals() = Totals(size, paid(this), saved(this))

@Composable
private fun Comparison(delta: Int, label: String) {
    val color = when {
        delta > 0 -> DctSuccess
        delta < 0 -> DctDestructive
        else -> Color(0xFFB3B3BB)
    }
    val prefix = when {
        delta > 0 -> "↗ +"
        delta < 0 -> "↘ "
        else -> "— "
    }
    Text("$prefix$delta vs $label", Modifier.clip(CircleShape)
        .background(if (delta == 0) Color(0xFF242428) else color.copy(alpha = .15f))
        .padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp, lineHeight = 18.sp,
        color = color, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
}

@Composable
private fun SummaryCard(
    annual: Boolean, period: YearMonth, month: Totals, year: Totals, priorMonth: Int, priorYear: Int,
    modifier: Modifier
) {
    val data = if (annual) year else month
    val yearNumber = period.year
    val entries = if (annual) listOf("Movies" to year.count.toString(), "Saved" to compactMoney(year.saved),
        "Original" to compactMoney(year.original))
    else listOf("Original" to compactMoney(month.original), "Saved" to compactMoney(month.saved),
        "Paid" to compactMoney(month.paid))
    BoxWithConstraints(Modifier.fillMaxWidth().homeGlass(28.dp)) {
        val compact = maxWidth <= 328.dp
        val inset = if (compact) 17.dp else 21.dp
        val maxComparison = (maxWidth - inset * 2) * .46f
        // Leave the entire page selector tappable above the floating bar, including
        // the yearly page where the date label can take two lines.
        val shortDisplay = LocalHomeGap.current < 16.dp
        val verticalInset = if (shortDisplay) 12.dp else inset
        val sectionGap = if (shortDisplay) 12.dp else 16.dp
        Column(modifier.fillMaxWidth().padding(horizontal = inset, vertical = verticalInset),
            verticalArrangement = Arrangement.spacedBy(sectionGap)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (annual) "$yearNumber · January – December" else "Movies in " + period.format(monthLong),
                        fontSize = 14.sp, lineHeight = 20.sp, color = muted)
                    val size = if (annual) 36.sp else 60.sp
                    Text(if (annual) compactMoney(year.paid) else month.count.toString(),
                        fontFamily = DctSerif, fontSize = size, lineHeight = size, fontWeight = FontWeight.Normal,
                        style = TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)))
                    if (annual) Text("total paid", Modifier.padding(top = 5.dp), fontSize = 12.sp, lineHeight = 18.sp, color = muted)
                }
                Column(Modifier.widthIn(max = maxComparison), horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (!annual) {
                        Comparison(month.count - priorMonth, period.minusMonths(1).format(monthShort))
                        Text(year.count.toString() + " in $yearNumber", Modifier.padding(top = 5.dp),
                            fontSize = 12.sp, lineHeight = 18.sp, color = muted)
                    }
                    Comparison(year.count - priorYear, (yearNumber - 1).toString())
                }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { (label, amount) ->
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                        .background(ink.copy(alpha = .05f)).padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 10.dp)) {
                        Text(label.uppercase(Locale.ROOT), fontSize = 11.sp, lineHeight = 16.5.sp, letterSpacing = .55.sp, color = muted)
                        Text(amount, fontSize = if (compact) 14.sp else 16.sp, lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold, color = if (label == "Saved") DctSuccess else ink)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saved of original value", Modifier.weight(1f), fontSize = 12.sp, lineHeight = 18.sp, color = muted)
                    Text(data.percent.toString() + "%", fontSize = 12.sp, lineHeight = 18.sp, color = muted)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(ink.copy(alpha = .10f))) {
                    Box(Modifier.fillMaxWidth(data.percent / 100f).fillMaxHeight().clip(CircleShape).background(DctSuccess))
                }
            }
        }
    }
}

@Composable
private fun SummaryCarousel(
    pager: PagerState, period: YearMonth, month: Totals, year: Totals, priorMonth: Int, priorYear: Int
) {
    val scope = rememberCoroutineScope()
    // Measure both cards at their natural height so a long amount or a larger font
    // on either page cannot push the visits list up and down during a swipe.
    val heights = remember(period, month, year, priorMonth, priorYear) { mutableStateListOf(0, 0) }
    val height = with(LocalDensity.current) { maxOf(heights[0], heights[1]).toDp() }
    HorizontalPager(
        state = pager, pageSpacing = 14.dp, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().testTag("summary-carousel")
    ) { index ->
        SummaryCard(index == 1, period, month, year, priorMonth, priorYear,
            Modifier.testTag("summary-card-$index").heightIn(min = height).wrapContentHeight(Alignment.Top)
                .onSizeChanged { if (heights[index] != it.height) heights[index] = it.height })
    }
    // Match the website's half-viewport threshold. Page spacing is part of the
    // travel distance, but it does not count toward the viewport width.
    val yearlySelected by remember(pager) {
        derivedStateOf {
            val layout = pager.layoutInfo
            val position = (pager.currentPage + pager.currentPageOffsetFraction) *
                (layout.pageSize + layout.pageSpacing)
            position > layout.pageSize / 2f
        }
    }
    Row(Modifier.fillMaxWidth().testTag("summary-controls"), horizontalArrangement = Arrangement.Center) {
        listOf("Monthly summary", "Yearly summary").forEachIndexed { index, title ->
            val active = yearlySelected == (index == 1)
            val width = if (active) 20.dp else 6.dp
            Box(Modifier.width(26.dp + width).height(30.dp).clickable(role = Role.Tab) {
                scope.launch {
                    pager.animateScrollToPage(index, animationSpec = tween(
                        durationMillis = 320, easing = CubicBezierEasing(.4f, 0f, .6f, 1f)
                    ))
                }
            }.semantics { selected = active; contentDescription = title },
                contentAlignment = if (index == 0) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.padding(horizontal = 3.dp).width(width).height(6.dp).clip(CircleShape)
                    .background(ink.copy(alpha = if (active) 1f else .30f)))
            }
        }
    }
}

@Composable
private fun VisitsHeading(searching: Boolean, period: YearMonth, add: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (searching) "Search results" else period.format(monthLong) + " visits",
            Modifier.weight(1f), fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        if (!searching) Box(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(DctGold)
            .clickable(role = Role.Button, onClick = add).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text("＋ Add movie", fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = DctGoldInk)
        }
    }
}

@Composable
private fun EmptyVisits(searching: Boolean, period: YearMonth) {
    Column(Modifier.fillMaxWidth().homeGlass(24.dp).padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.padding(bottom = 8.dp).size(32.dp)) {
            val w = size.width
            val stroke = Stroke(2.dp.toPx())
            drawRoundRect(muted, Offset(.1f*w, .22f*w), size.copy(width = .8f*w, height = .6f*w),
                androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = stroke)
            drawLine(muted, Offset(.1f*w, .42f*w), Offset(.9f*w, .42f*w), stroke.width)
            repeat(3) { i -> drawLine(muted, Offset((.22f+i*.22f)*w, .22f*w), Offset((.32f+i*.22f)*w, .42f*w), stroke.width) }
        }
        Text(if (searching) "No matching screenings" else "No screenings in " + period.format(monthLong) + " " + period.year,
            fontWeight = FontWeight.SemiBold, fontSize = 16.sp, textAlign = TextAlign.Center)
        Text(if (searching) "Try another title or cinema." else "Scan a ticket or add one manually to start.",
            color = muted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}


@Composable
internal fun Diary(
    all: List<Screening>, period: YearMonth, now: YearMonth, onPeriod: (YearMonth) -> Unit,
    onDetails: (Screening) -> Unit, onAdd: () -> Unit, onVault: () -> Unit,
    header: @Composable () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val searching = query.isNotBlank()
    val pager = rememberPagerState(pageCount = { 2 })
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rows = remember(all) { all.filter { it.date.isNotBlank() }.sortedWith(
        compareByDescending<Screening> { it.date }.thenByDescending { it.id.toLongOrNull() ?: 0L }
    ) }
    val groups = remember(rows) { rows.groupBy { it.date.take(7) } }
    val yearlyVisits = remember(rows, period.year) { yearRows(rows, period.year) }
    val year = remember(yearlyVisits) { yearlyVisits.totals() }
    val legacy = remember(yearlyVisits) { yearlyVisits.count { it.legacy } }
    val priorYear = remember(rows, period.year) { yearRows(rows, period.year - 1).size }
    val monthRows = groups[period.toString()].orEmpty()
    val month = remember(monthRows) { monthRows.totals() }
    val priorMonth = groups[period.minusMonths(1).toString()].orEmpty().size
    val shown = remember(rows, period, query) {
        if (!searching) monthRows else rows.filter {
            listOf(it.title, it.cinema, it.format, it.date).joinToString(" ").contains(query.trim(), ignoreCase = true)
        }
    }
    var expanded by remember(period) { mutableStateOf(false) }
    fun choose(p: YearMonth) {
        expanded = false
        query = ""
        onPeriod(p)
        scope.launch {
            list.scrollToItem(0)
            pager.scrollToPage(0)
        }
    }
    val inset = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = list, modifier = Modifier.widthIn(max = 768.dp).fillMaxSize().testTag("home-diary"),
            contentPadding = PaddingValues(bottom = 104.dp + bottom)
        ) {
            item("header") { header() }
            item("search") { Box(inset) { DiarySearch(query) { query = it } } }
            if (!searching) {
                item("calendar") {
                    Column(inset.padding(vertical = LocalHomeGap.current)) { YearSelector(period, now, onPeriod) { choose(now) } }
                    MonthStrip(period, groups, ::choose)
                }
                item("summary") {
                    Column(inset.padding(top = LocalHomeGap.current)) { SummaryCarousel(pager, period, month, year, priorMonth, priorYear) }
                }
                if (legacy > 0) item("imported") {
                    Text("Includes $legacy previously imported diary entries with release dates.", inset.padding(top = 8.dp),
                        fontSize = 11.sp, lineHeight = 16.5.sp, color = muted)
                }
            }
            item("visits") {
                Box(inset.padding(top = if (searching || legacy > 0) 20.dp else 8.dp)) { VisitsHeading(searching, period, onAdd) }
            }
            if (shown.isEmpty()) item("empty") { Box(inset.padding(top = 8.dp)) { EmptyVisits(searching, period) } }
            items(shown, key = { "visit-" + it.id }) { film ->
                Box(inset.padding(top = 8.dp)) { FilmCard(film) { onDetails(film) } }
            }
            if (!searching) {
                item("wallet") {
                    Row(inset.padding(top = 20.dp).homeGlass(28.dp).clickable(role = Role.Button, onClick = onVault)
                        .padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CinemaTabIcon("Gift Cards", DctGold, Modifier.size(19.dp))
                        Text("Gift card vault", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("›", color = muted, fontSize = 20.sp)
                    }
                }
                item("breakdown") {
                    Column(inset.padding(top = 20.dp)) {
                        HorizontalDivider(color = edge)
                        Row(Modifier.fillMaxWidth().testTag("year-breakdown")
                            .clickable(role = Role.Button) { expanded = !expanded }
                            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                            .padding(horizontal = 4.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (expanded) "▾" else "▸", fontSize = 12.sp, color = muted)
                            Text("Full year breakdown · " + period.year, fontSize = 12.sp, lineHeight = 18.sp, color = muted)
                        }
                    }
                }
                if (expanded) items((1..12).toList(), key = { "breakdown-$it" }) { index ->
                    val p = YearMonth.of(period.year, index)
                    val films = groups[p.toString()].orEmpty()
                    Column(inset.padding(horizontal = 4.dp)) {
                        Row(Modifier.fillMaxWidth().testTag("breakdown-$index").clickable(role = Role.Button) { choose(p) }
                            .padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.format(monthLong) + " · " + films.size + if (films.size == 1) " movie" else " movies", Modifier.weight(1f), fontSize = 12.sp)
                            Text(compactMoney(paid(films)), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        HorizontalDivider(color = edge)
                    }
                }
            }
        }
    }
}
