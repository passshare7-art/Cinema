package com.dctcinema.nativebeta

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val journalMuted = Color(0xFFADB8D2)
private val journalEdge = Color(0xFFDADFFF).copy(alpha = .15f)
private val journalPurple = Color(0xFFD8B4FF)
private val journalBlue = Color(0xFFA9CAFF)

private enum class JournalFilter(val label: String) {
    All("All films"), Reviewed("Reviewed"), Pending("Need a review")
}

private enum class JournalSort(val label: String) {
    Recent("Most recent"), Oldest("Oldest first"), Highest("Highest rated")
}

private data class JournalEntry(val screening: Screening, val diaryRating: Double, val reviewScore: Double?, val excerpt: String)

internal fun writtenReview(film: Screening): JSONObject? =
    runCatching { JSONObject(film.raw).optJSONObject("review") }.getOrNull()

private fun journalEntries(films: List<Screening>) = films.mapNotNull { film ->
    val diary = film.rating?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
    if (film.legacy || film.date.isBlank()) return@mapNotNull null
    val review = writtenReview(film)
    val score = review?.optDouble("overall", 0.0)?.takeIf { it.isFinite() && it > 0.0 }
    JournalEntry(film, diary, score, review?.optString("text").orEmpty())
}.sortedWith(compareByDescending<JournalEntry> { it.screening.date }.thenByDescending { it.screening.id.toLongOrNull() ?: 0L })

@Composable
internal fun ReviewLibrary(films: List<Screening>, onOpen: (Screening) -> Unit) {
    val entries = remember(films) { journalEntries(films) }
    val written = entries.count { it.reviewScore != null }
    val average = if (entries.isEmpty()) "—" else String.format(Locale.US, "%.1f", entries.map { it.diaryRating }.average())
    var filter by remember { mutableStateOf(JournalFilter.All) }
    var sort by remember { mutableStateOf(JournalSort.Recent) }
    var query by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    val shown = remember(entries, filter, sort, query) {
        val matches = entries.filter { entry ->
            val eligible = when (filter) {
                JournalFilter.All -> true
                JournalFilter.Reviewed -> entry.reviewScore != null
                JournalFilter.Pending -> entry.reviewScore == null
            }
            val film = entry.screening
            eligible && listOf(film.title, film.cinema, film.genre).joinToString(" ").contains(query.trim(), ignoreCase = true)
        }
        when (sort) {
            JournalSort.Recent -> matches
            JournalSort.Oldest -> matches.asReversed()
            JournalSort.Highest -> matches.sortedByDescending { it.reviewScore ?: 0.0 }
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("review-library"), verticalArrangement = Arrangement.spacedBy(15.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item { JournalHero(written, average, entries.size) }
        item {
            val shape = RoundedCornerShape(17.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(journalBlue.copy(alpha = .08f))
                .border(1.dp, journalBlue.copy(alpha = .16f), shape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("✦", color = journalBlue, fontSize = 22.sp)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Your voice. Your rating.", fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Review scores are separate from diary ratings.", color = journalMuted, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("THE REVIEW LIBRARY", color = journalPurple, fontSize = 9.sp, lineHeight = 13.sp, letterSpacing = 1.3.sp)
                    Text("Your film journal", fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                }
                Text("$written / ${entries.size} written", color = journalMuted, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
        item {
            val focusManager = LocalFocusManager.current
            OutlinedTextField(query, { query = it.take(120) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                label = { Text("Search a film, genre or cinema", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth().testTag("review-library-search"), shape = RoundedCornerShape(15.dp),
                trailingIcon = if (query.isNotEmpty()) ({ TextButton(onClick = { query = "" }) { Text("Clear", fontSize = 12.sp) } }) else null)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(JournalFilter.entries) { option ->
                    val selectedFilter = option == filter
                    val count = when (option) {
                        JournalFilter.All -> entries.size
                        JournalFilter.Reviewed -> written
                        JournalFilter.Pending -> entries.size - written
                    }
                    Box(Modifier.heightIn(min = 38.dp).clip(CircleShape)
                        .background(if (selectedFilter) journalPurple.copy(alpha = .19f) else Color.White.copy(alpha = .055f))
                        .border(1.dp, if (selectedFilter) journalPurple.copy(alpha = .46f) else journalEdge, CircleShape)
                        .clickable(role = Role.Tab) { filter = option }.semantics { selected = selectedFilter }
                        .padding(horizontal = 10.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                        Text("${option.label} $count", fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("YOUR SCREENINGS", color = journalMuted, fontSize = 9.sp, letterSpacing = 1.1.sp)
                Box {
                    OutlinedButton(onClick = { sortMenu = true }, modifier = Modifier.testTag("review-library-sort"),
                        shape = RoundedCornerShape(11.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Text("${sort.label} ⌄", fontSize = 11.sp, color = journalMuted)
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        JournalSort.entries.forEach { option ->
                            DropdownMenuItem(text = { Text(option.label) }, onClick = { sort = option; sortMenu = false })
                        }
                    }
                }
            }
        }
        if (shown.isEmpty()) item {
            val shape = RoundedCornerShape(20.dp)
            Column(Modifier.fillMaxWidth().border(1.dp, journalEdge, shape).padding(horizontal = 18.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (entries.isEmpty()) "Your review journal is ready" else "No films match this view", fontWeight = FontWeight.Bold)
                Text(if (entries.isEmpty()) "Add a rated screening to start writing your reviews." else "Try another filter or search.",
                    color = journalMuted, fontSize = 12.sp)
            }
        } else items(shown, key = { it.screening.id }) { entry ->
            JournalCard(entry) { onOpen(entry.screening) }
        }
    }
}

@Composable
private fun JournalHero(written: Int, average: String, total: Int) {
    val heroShape = RoundedCornerShape(27.dp)
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    val fill = if (amoled) listOf(Color(0xFF111111), Color(0xFF111111))
        else listOf(Color(0xFF382B55), Color(0xFF191D33), Color(0xFF202744))
    val glow = if (amoled) Modifier else Modifier.drawWithCache {
        val upper = Brush.radialGradient(
            listOf(Color(0x47E582FF), Color.Transparent), Offset(size.width * .85f, 0f), size.width * .58f)
        val lower = Brush.radialGradient(
            listOf(Color(0x385596FF), Color.Transparent), Offset(0f, size.height), size.width * .58f)
        onDrawBehind { drawRect(upper); drawRect(lower) }
    }
    Column(Modifier.fillMaxWidth().clip(heroShape).background(Brush.linearGradient(fill)).then(glow)
        .border(1.dp, journalPurple.copy(alpha = .25f), heroShape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("✦  YOUR PERSONAL CRITIC’S CUT", color = journalPurple, fontSize = 9.sp, lineHeight = 13.sp,
            letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
        Column {
            Text("Every film.", fontSize = 29.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
            Text("Your perspective.", color = journalPurple, fontSize = 29.sp, lineHeight = 31.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
        }
        Text("A private journal of what moved you, amazed you, and stayed with you after the credits.",
            color = journalMuted, fontSize = 11.sp, lineHeight = 17.sp)
        val statShape = RoundedCornerShape(17.dp)
        Row(Modifier.fillMaxWidth().clip(statShape).background(Color.White.copy(alpha = .075f))
            .border(1.dp, journalEdge, statShape).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(written.toString() to "REVIEWS WRITTEN", average to "AVG DIARY RATING", total.toString() to "RATED FILMS")
                .forEach { (value, label) ->
                    Column(Modifier.weight(1f).testTag("journal-stat-$label"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(value, fontSize = 22.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                        Text(label, fontSize = 8.sp, lineHeight = 11.sp, color = journalMuted, fontWeight = FontWeight.Bold)
                    }
                }
        }
    }
}

@Composable
private fun JournalCard(entry: JournalEntry, onClick: () -> Unit) {
    val film = entry.screening
    val shape = RoundedCornerShape(19.dp)
    val date = remember(film.date) {
        runCatching { LocalDate.parse(film.date).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) }.getOrDefault(film.date)
    }
    Row(Modifier.fillMaxWidth().clip(shape).background(dctGlass(MaterialTheme.colorScheme.background == Color.Black))
        .border(1.dp, journalEdge, shape).clickable(role = Role.Button, onClick = onClick)
        .testTag("journal-film-${film.id}").padding(9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Poster(film, Modifier.width(64.dp).height(96.dp), corner = 11.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listOf(date, film.cinema).filter(String::isNotBlank).joinToString(" · "),
                fontSize = 10.sp, lineHeight = 13.sp, color = journalMuted)
            Text(film.title.ifBlank { "Untitled movie" }, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            if (film.genre.isNotBlank()) Text(film.genre, Modifier.clip(CircleShape)
                .background(journalPurple.copy(alpha = .12f)).padding(horizontal = 7.dp, vertical = 3.dp),
                color = journalPurple, fontSize = 9.sp, lineHeight = 12.sp)
            Text("Diary rating · ${String.format(Locale.US, "%.1f/5", entry.diaryRating)}",
                color = journalBlue, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
            if (entry.reviewScore != null) {
                Text("Written review · ${String.format(Locale.US, "%.1f/5", entry.reviewScore)}",
                    color = Color(0xFFE9C477), fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                if (entry.excerpt.isNotBlank()) Text(entry.excerpt, color = journalMuted, fontSize = 11.sp,
                    lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Written review not added yet", color = journalMuted, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}
