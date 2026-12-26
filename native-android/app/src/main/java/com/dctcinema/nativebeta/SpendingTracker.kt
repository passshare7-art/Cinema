package com.dctcinema.nativebeta

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import android.content.SharedPreferences
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val spendingMuted = Color(0xFFACB5CF)
private val spendingGreen = Color(0xFFA7EFD7)
private val spendingEdge = Color.White.copy(alpha = .13f)
private enum class SpendingOrder(val label: String) {
    Newest("Newest first"), Oldest("Oldest first"), Highest("Highest paid"), Lowest("Lowest paid")
}

private fun money(value: Double?) = value?.takeIf { it.isFinite() }?.let(BigDecimal::valueOf) ?: BigDecimal.ZERO
private fun List<Screening>.paidTotal() = fold(BigDecimal.ZERO) { total, item -> total + money(item.paid) }
private fun List<Screening>.savedTotal() = fold(BigDecimal.ZERO) { total, item -> total + money(item.saved) }
private fun BigDecimal.formatted() = compactMoney(toDouble())
private fun monthLabel(period: YearMonth) = period.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

internal class SpendingLimits(private val preferences: SharedPreferences, private val accountId: String) {
    private fun key(scope: String) = "$accountId:$scope"

    fun load(scope: String): BigDecimal? =
        preferences.getString(key(scope), null)?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

    fun save(scope: String, limit: BigDecimal?) {
        val edit = preferences.edit()
        if (limit == null || limit.signum() == 0) edit.remove(key(scope))
        else edit.putString(key(scope), limit.toPlainString())
        edit.apply()
    }
}

private val spendingLimitPattern = Regex("[0-9]{1,9}(?:[.,][0-9]{1,2})?")

@Composable
internal fun SpendingTracker(
    films: List<Screening>, initialPeriod: YearMonth, limits: SpendingLimits, onVisit: (Screening) -> Unit,
    currentYear: Int = YearMonth.now(ZoneId.of("Asia/Kolkata")).year
) {
    var month by remember(initialPeriod) { mutableStateOf(initialPeriod) }
    var year by remember(initialPeriod) { mutableIntStateOf(initialPeriod.year) }
    var yearly by remember { mutableStateOf(false) }
    var yearMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf(SpendingOrder.Newest) }
    var query by remember { mutableStateOf("") }
    val expenses = remember(films) { films.filter { !it.legacy && SpendingReport.period(it.date.take(7), false) != null } }
    val years = remember(expenses, currentYear, month.year, year) {
        (expenses.map { it.date.take(4).toInt() } + listOf(currentYear, month.year, year)).distinct().sortedDescending()
    }
    val scope = if (yearly) "y_$year" else "m_$month"
    var limit by remember(limits, scope) { mutableStateOf(limits.load(scope)) }
    var limitInput by remember(limits, scope) { mutableStateOf(limit?.stripTrailingZeros()?.toPlainString().orEmpty()) }
    val limitText = limitInput.trim()
    val limitError = limitText.isNotEmpty() && !spendingLimitPattern.matches(limitText)
    val focus = LocalFocusManager.current
    val saveLimit = {
        if (!limitError) {
            val value = limitText.replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            limits.save(scope, value)
            limit = value
            limitInput = value?.stripTrailingZeros()?.toPlainString().orEmpty()
            focus.clearFocus()
        }
    }
    val prefix = if (yearly) "$year-" else "$month-"
    val priorPrefix = if (yearly) "${year - 1}-" else "${month.minusMonths(1)}-"
    val periodVisits = remember(expenses, prefix) {
        expenses.filter { it.date.startsWith(prefix) }.sortedByDescending { it.date }
    }
    val paid = periodVisits.paidTotal()
    val saved = periodVisits.savedTotal()
    val original = paid + saved
    val average = if (periodVisits.isEmpty()) BigDecimal.ZERO else paid.divide(BigDecimal(periodVisits.size), 2, RoundingMode.HALF_UP)
    val rate = if (original.signum() == 0) BigDecimal.ZERO else saved.multiply(BigDecimal(100)).divide(original, 1, RoundingMode.HALF_UP)
    val difference = paid - expenses.filter { it.date.startsWith(priorPrefix) }.paidTotal()
    val trend = if (yearly) (1..12).map { YearMonth.of(year, it) } else (5 downTo 0).map { month.minusMonths(it.toLong()) }
    val amounts = trend.map { period -> expenses.filter { it.date.startsWith("$period-") }.paidTotal() }
    val maximum = amounts.maxOrNull()?.coerceAtLeast(BigDecimal.ONE) ?: BigDecimal.ONE
    val tickets = remember(periodVisits, query, order) {
        val filtered = periodVisits.filter { (it.title + " " + it.cinema).contains(query.trim(), ignoreCase = true) }
        when (order) {
            SpendingOrder.Newest -> filtered
            SpendingOrder.Oldest -> filtered.asReversed()
            SpendingOrder.Highest -> filtered.sortedByDescending { money(it.paid) }
            SpendingOrder.Lowest -> filtered.sortedBy { money(it.paid) }
        }
    }
    val cinemas = periodVisits.groupBy { it.cinema.trim().ifBlank { "Not specified" } }
        .map { (name, rows) -> name to rows.paidTotal() }.sortedByDescending { it.second }.take(5)
    LazyColumn(Modifier.fillMaxSize().testTag("spending-tracker"),
        contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item {
            Text("YOUR CINEMA FINANCES", color = spendingMuted, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp)
            Text("Spending Tracker", fontFamily = DctSerif, fontSize = 34.sp, lineHeight = 39.sp)
            Text("Every ticket. Every saving. Your complete cinema story.", color = spendingMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
        item {
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color.White.copy(alpha = .06f))
                .border(1.dp, spendingEdge, CircleShape).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Monthly", "Yearly").forEachIndexed { index, title ->
                    val active = yearly == (index == 1)
                    Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                        .background(if (active) Color.White.copy(alpha = .15f) else Color.Transparent)
                        .clickable(role = Role.Tab) { yearly = index == 1 }.semantics { selected = active },
                        contentAlignment = Alignment.Center) {
                        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (active) DctForeground else spendingMuted)
                    }
                }
            }
        }
        item {
            if (yearly) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SELECT YEAR", fontSize = 11.sp, lineHeight = 15.sp, color = spendingMuted)
                Box {
                    OutlinedButton(onClick = { yearMenu = true }, modifier = Modifier.testTag("spending-year")) { Text("$year ⌄") }
                    DropdownMenu(expanded = yearMenu, onDismissRequest = { yearMenu = false }) {
                        years.forEach { value ->
                            DropdownMenuItem(text = { Text(value.toString()) }, onClick = { year = value; yearMenu = false })
                        }
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = month.year > 1900 || month.monthValue > 1, onClick = { month = month.minusMonths(1) },
                    modifier = Modifier.semantics { contentDescription = "Previous spending month" }) { Text("‹", fontSize = 22.sp) }
                Text(monthLabel(month), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                TextButton(enabled = month.year < 9999 || month.monthValue < 12, onClick = { month = month.plusMonths(1) },
                    modifier = Modifier.semantics { contentDescription = "Next spending month" }) { Text("›", fontSize = 22.sp) }
            }
        }
        item {
            SpendingPanel(hero = true) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("ACTUAL AMOUNT PAID", Modifier.weight(1f), fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = .7.sp, color = spendingMuted)
                    Text("●  FROM YOUR DIARY", fontSize = 9.sp, color = spendingGreen, fontWeight = FontWeight.Bold)
                }
                Text(paid.formatted(), Modifier.testTag("spending-total-paid"), fontFamily = DctSerif, fontSize = 42.sp, lineHeight = 46.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${periodVisits.size} cinema " + if (periodVisits.size == 1) "visit" else "visits", Modifier.weight(1f),
                        fontSize = 11.sp, lineHeight = 15.sp, color = spendingMuted)
                    Text(when (difference.signum()) {
                        0 -> "Same as previous period"
                        1 -> "+${difference.formatted()} vs previous"
                        else -> "−${difference.abs().formatted()} vs previous"
                    }, fontSize = 11.sp, lineHeight = 15.sp, color = spendingMuted)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Original ticket value" to original.formatted(), "Total savings" to saved.formatted(),
                    "Average per visit" to average.formatted(), "Discount rate" to rate.setScale(1).toPlainString() + "%")
                    .chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (label, value) ->
                                SpendingPanel(Modifier.weight(1f).fillMaxHeight().testTag("spending-stat-$label")) {
                                    Text(label, fontSize = 11.sp, lineHeight = 15.sp, color = spendingMuted)
                                    Text(value, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                                        color = if (label == "Total savings") spendingGreen else DctForeground)
                                }
                            }
                        }
                    }
            }
        }
        item {
            SpendingPanel(Modifier.testTag("spending-limit-card")) {
                SpendingHeading("Spending limit", "Set a personal target for this " + if (yearly) "year" else "month")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(limitInput, { limitInput = it.take(32) },
                        modifier = Modifier.weight(1f).testTag("spending-limit-input"),
                        singleLine = true, label = { Text("Your limit (₹)") },
                        placeholder = { Text("e.g. 1500") }, isError = limitError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { saveLimit() }),
                        shape = RoundedCornerShape(15.dp))
                    OutlinedButton(enabled = !limitError, onClick = saveLimit) { Text("Save") }
                }
                if (limitError) Text("Enter a whole amount or up to two decimal places.", color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp, lineHeight = 16.sp)
                val target = limit
                if (target == null) {
                    Text("Set a limit to track how close you are to your target.", color = spendingMuted, fontSize = 12.sp, lineHeight = 16.sp)
                } else {
                    val progress = (paid.toDouble() / target.toDouble()).coerceIn(0.0, 1.0).toFloat()
                    val percent = paid.multiply(BigDecimal(100)).divide(target, 0, RoundingMode.HALF_UP).coerceIn(BigDecimal.ZERO, BigDecimal(100))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${percent.toPlainString()}% used", fontSize = 12.sp)
                        Text((target - paid).coerceAtLeast(BigDecimal.ZERO).formatted() + " left", color = spendingGreen, fontSize = 12.sp)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFB38DF9), trackColor = spendingEdge)
                }
            }
        }
        item {
            SpendingPanel {
                SpendingHeading("Spending trend", if (yearly) "Month-by-month overview" else "Last six months")
                Row(Modifier.fillMaxWidth().height(102.dp), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    trend.forEachIndexed { index, period ->
                        val amount = amounts[index]
                        val value = (amount.toDouble() / maximum.toDouble()).coerceIn(0.0, 1.0)
                        val height = if (value == 0.0) 0.dp else (72 * value).coerceAtLeast(3.0).dp
                        Column(Modifier.weight(1f).semantics { contentDescription = monthLabel(period) + ", " + amount.formatted() },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!yearly && value > 0) Text(amount.formatted(), fontSize = 8.sp, lineHeight = 10.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFF90C7FF), Color(0xFF9476DC)))))
                            Text(period.format(monthShort).let { if (yearly) it.take(1) else it },
                                color = spendingMuted, fontSize = 9.sp, lineHeight = 12.sp)
                        }
                    }
                }
            }
        }
        if (cinemas.isNotEmpty()) item {
            SpendingPanel {
                SpendingHeading("Where you watched", "Top cinemas by actual spending")
                cinemas.forEach { (name, amount) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(name, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 16.sp)
                        Text(amount.formatted(), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SpendingHeading("Ticket history", "${periodVisits.size} recorded cinema " + if (periodVisits.size == 1) "visit" else "visits")
                OutlinedTextField(query, { query = it.take(120) }, singleLine = true, label = { Text("Search movie or cinema") },
                    modifier = Modifier.fillMaxWidth().testTag("spending-search"), shape = RoundedCornerShape(15.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
                Box {
                    OutlinedButton(onClick = { sortMenu = true }, modifier = Modifier.testTag("spending-sort")) { Text("${order.label} ⌄") }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SpendingOrder.entries.forEach { choice ->
                            DropdownMenuItem(text = { Text(choice.label) }, onClick = { order = choice; sortMenu = false })
                        }
                    }
                }
            }
        }
        if (tickets.isEmpty()) item {
            SpendingPanel { Text(if (periodVisits.isEmpty()) "No ticket expenses in this period" else "No tickets match your search",
                fontSize = 13.sp, lineHeight = 17.sp, color = spendingMuted) }
        } else items(tickets, key = { it.id }) { visit ->
            FilmCard(visit) { onVisit(visit) }
        }
    }
}

@Composable
private fun SpendingPanel(modifier: Modifier = Modifier, hero: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(if (hero) 24.dp else 19.dp)
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    val fill = if (amoled) listOf(Color(0xFF111111), Color(0xFF111111)) else if (hero)
        listOf(Color(0xFF3A4361), Color(0xFF1A2036)) else listOf(Color(0xFF22263A), Color(0xFF141725))
    Column(modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(fill)).border(1.dp, spendingEdge, shape)
        .padding(if (hero) 16.dp else 13.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun SpendingHeading(title: String, detail: String) {
    Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
    Text(detail, fontSize = 11.sp, lineHeight = 15.sp, color = spendingMuted)
}
