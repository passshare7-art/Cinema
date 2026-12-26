package com.dctcinema.nativebeta

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val memoryMuted = Color(0xFFADB8D0)
private val memoryLilac = Color(0xFFD9C7FF)
private val memoryEdge = Color.White.copy(alpha = .12f)
private val memoryMoods = listOf("All", "Magical", "Exciting", "Emotional", "Mind-blown", "Nostalgic", "Fun", "Other")
private val memoryDate = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)

private data class CinemaMemory(
    val film: Screening, val id: String, val title: String, val story: String,
    val highlight: String, val mood: String, val createdAt: String
) {
    val dateLabel: String get() = runCatching { LocalDate.parse(film.date).format(memoryDate) }.getOrDefault(film.date)
    val movieLabel: String get() = listOf(film.title, film.cinema).filter { it.isNotBlank() }.joinToString(" · ")
}

internal data class MemoryDraft(val title: String, val mood: String, val story: String, val highlight: String)

internal sealed interface MemoryChange {
    val id: String
    data class Add(override val id: String, val draft: MemoryDraft) : MemoryChange
    data class Edit(override val id: String, val draft: MemoryDraft) : MemoryChange
    data class Remove(override val id: String) : MemoryChange
}

internal fun applyMemoryChange(film: Screening, change: MemoryChange, timestamp: String): JSONObject {
    check(!film.legacy) { "Record is a release entry." }
    val data = JSONObject(film.raw)
    val original = data.optJSONArray("memories")
    check(original != null || data.isNull("memories")) { "Record contains an unsupported memory format." }
    val records = original ?: JSONArray()
    val matches = (0 until records.length()).filter { records.optJSONObject(it)?.optString("id") == change.id }
    check(matches.size == if (change is MemoryChange.Add) 0 else 1) { "Record changed elsewhere. Refresh before editing again." }
    when (change) {
        is MemoryChange.Add -> records.put(updatedMemory(JSONObject().put("id", change.id).put("createdAt", timestamp),
            film, change.draft, timestamp))
        is MemoryChange.Edit -> updatedMemory(records.getJSONObject(matches.single()), film, change.draft, timestamp)
        is MemoryChange.Remove -> records.remove(matches.single())
    }
    if (records.length() == 0) data.remove("memories") else data.put("memories", records)
    return data
}

private fun updatedMemory(record: JSONObject, film: Screening, draft: MemoryDraft, timestamp: String): JSONObject {
    require(draft.story.isNotBlank() || draft.highlight.isNotBlank())
    return record.put("title", draft.title.trim().take(80).ifBlank { film.title })
        .put("mood", draft.mood).put("story", draft.story.trim().take(1600))
        .put("highlight", draft.highlight.trim().take(220)).put("updatedAt", timestamp)
}

private fun memoriesFrom(films: List<Screening>): List<CinemaMemory> = films.flatMap { film ->
    val records = runCatching { JSONObject(film.raw).optJSONArray("memories") }.getOrNull()
        ?: return@flatMap emptyList()
    buildList {
        for (index in 0 until records.length()) {
            val record = records.optJSONObject(index) ?: continue
            val id = record.optString("id").takeIf { !record.isNull("id") && it.isNotBlank() } ?: continue
            fun field(name: String) = if (record.isNull(name)) "" else record.optString(name)
            add(CinemaMemory(film, id, field("title").ifBlank { film.title }, field("story"),
                field("highlight"), field("mood"), field("createdAt").ifBlank { film.date }))
        }
    }.distinctBy { it.id }
}.sortedByDescending { it.createdAt }

@Composable
internal fun CinemaMemories(
    films: List<Screening>, busy: Boolean, error: String, clearError: () -> Unit,
    onChange: (Screening, MemoryChange, () -> Unit) -> Unit
) {
    val diary = remember(films) { films.filterNot { it.legacy } }
    val memories = remember(diary) { memoriesFrom(diary) }
    val months = remember(memories) { memories.mapNotNull { SpendingReport.period(it.createdAt.take(7), false) }.distinct().size }
    var query by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf("All") }
    var selected by remember { mutableStateOf<CinemaMemory?>(null) }
    var editing by remember { mutableStateOf<CinemaMemory?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    val eligible = remember(diary) { diary.filter { it.date.isNotBlank() && it.title.isNotBlank() }.sortedByDescending { it.date } }
    fun openEditor(memory: CinemaMemory?) {
        clearError()
        selected = null
        editing = memory
        editorOpen = true
    }
    val focus = LocalFocusManager.current
    val visible = remember(memories, query, mood) {
        val search = query.trim()
        memories.filter {
            (mood == "All" || it.mood == mood) &&
                listOf(it.film.title, it.film.cinema, it.title, it.story, it.highlight)
                    .joinToString(" ").contains(search, ignoreCase = true)
        }
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(305.dp), modifier = Modifier.fillMaxSize().testTag("cinema-memories"),
        verticalArrangement = Arrangement.spacedBy(11.dp), horizontalArrangement = Arrangement.spacedBy(9.dp),
        contentPadding = PaddingValues(bottom = 24.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            MemoryPanel(featured = true) {
                Text("YOUR PERSONAL CINEMA SCRAPBOOK", color = memoryLilac, fontSize = 9.sp, lineHeight = 14.sp,
                    letterSpacing = .8.sp, fontWeight = FontWeight.Bold)
                Text("Some films end.\nThe memories stay.", fontSize = 26.sp, lineHeight = 28.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-.7).sp)
                Text("Keep the moments that made a screening yours — the feeling, the scene, the people and everything you want to remember.",
                    color = memoryMuted, fontSize = 11.sp, lineHeight = 17.sp)
                Button(onClick = { openEditor(null) }, enabled = !busy && eligible.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = memoryLilac, contentColor = Color(0xFF231A38))) {
                    Text("Save a memory")
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("MEMORIES SAVED" to memories.size, "MONTHS CAPTURED" to months, "SCREENINGS IN DIARY" to diary.size)
                    .forEach { (label, count) ->
                        MemoryPanel(Modifier.weight(1f).heightIn(min = 63.dp)) {
                            Text(count.toString(), fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("memory-stat-$label"))
                            Text(label, color = memoryMuted, fontSize = 8.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
            }
        }
        memories.firstOrNull()?.let { latest ->
            item(span = { GridItemSpan(maxLineSpan) }) { MemorySection("Recently remembered", "Your latest entry") }
            item(span = { GridItemSpan(maxLineSpan) }) {
                MemoryCard(latest, featured = true) { selected = latest }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MemorySection("Your memory journal", "${visible.size} " + if (visible.size == 1) "entry" else "entries")
                OutlinedTextField(query, { query = it.take(120) }, label = { Text("Search memories") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth().testTag("memory-search"), shape = RoundedCornerShape(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(memoryMoods) { option ->
                        FilterChip(selected = mood == option, onClick = { focus.clearFocus(); mood = option },
                            label = { Text(option) }, modifier = Modifier.testTag("memory-mood-$option"), shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = memoryLilac.copy(alpha = .16f), selectedLabelColor = memoryLilac
                            ))
                    }
                }
            }
        }
        if (visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            MemoryPanel {
                Text(if (memories.isEmpty()) "Your scrapbook is waiting for its first story" else "No memories match this filter",
                    fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                Text(if (memories.isEmpty()) "Saved screening memories appear here." else "Try another search or mood.",
                    fontSize = 11.sp, lineHeight = 16.sp, color = memoryMuted)
            }
        }
        items(visible, key = { "${it.film.id.length}:${it.film.id}${it.id}" }) { memory ->
            MemoryCard(memory) { selected = memory }
        }
    }
    selected?.let { memory ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(memory.title, fontFamily = DctSerif) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(listOf(memory.dateLabel, memory.movieLabel, memory.mood).filter { it.isNotBlank() }.joinToString(" · "),
                        color = memoryMuted, fontSize = 12.sp)
                    if (memory.story.isNotBlank()) Text(memory.story)
                    if (memory.highlight.isNotBlank() && memory.highlight != memory.story) Text(memory.highlight, color = memoryLilac)
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { openEditor(memory) }) { Text("Edit memory") } })
    }
    if (editorOpen) {
        MemoryEditor(eligible, editing, busy, error, onClose = { editorOpen = false }) { film, change ->
            onChange(film, change) {
                editorOpen = false
                query = ""
                mood = "All"
            }
        }
    }
}

@Composable
private fun MemorySection(title: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = memoryMuted, fontSize = 10.sp, lineHeight = 14.sp)
    }
}

@Composable
private fun MemoryCard(memory: CinemaMemory, featured: Boolean = false, onOpen: () -> Unit) {
    MemoryPanel(Modifier.clickable(role = Role.Button, onClick = onOpen)
        .testTag(if (featured) "memory-featured" else "memory-entry-${memory.id}"), featured) {
        if (featured) Text("✦  A MOMENT TO REMEMBER", color = memoryLilac, letterSpacing = .9.sp, fontSize = 9.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(if (featured) 68.dp else 51.dp).aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
                if (memory.film.poster.isBlank()) Text("▣", color = memoryLilac, fontSize = 19.sp)
                else NativePosterImage(memory.film.poster, "", Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(memory.dateLabel, color = memoryMuted, fontSize = 10.sp, lineHeight = 14.sp)
                Text(memory.title, fontSize = if (featured) 15.sp else 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                Text(memory.movieLabel, color = memoryLilac, fontSize = 10.sp, lineHeight = 14.sp)
                val excerpt = if (featured) memory.story.ifBlank { memory.highlight } else memory.highlight.ifBlank { memory.story }
                if (excerpt.isNotBlank()) Text(excerpt, color = memoryMuted, fontSize = 11.sp, lineHeight = 15.sp,
                    maxLines = if (featured) 4 else 3, overflow = TextOverflow.Ellipsis)
                if (memory.mood.isNotBlank()) Text(memory.mood, color = memoryLilac, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun MemoryPanel(modifier: Modifier = Modifier, featured: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(if (featured) 22.dp else 17.dp)
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    val colors = when {
        amoled -> listOf(Color(0xFF151515), Color(0xFF101010))
        featured -> listOf(Color(0xFF302747), Color(0xFF171D30))
        else -> listOf(Color(0xFF20263A), Color(0xFF171D2C))
    }
    Column(modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(colors))
        .border(1.dp, memoryEdge, shape).padding(if (featured) 15.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryEditor(
    films: List<Screening>, existing: CinemaMemory?, busy: Boolean, error: String, onClose: () -> Unit,
    submit: (Screening, MemoryChange) -> Unit
) {
    var film by remember { mutableStateOf(existing?.film ?: films.firstOrNull()) }
    val memoryId = remember { existing?.id ?: UUID.randomUUID().toString() }
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var mood by remember { mutableStateOf(existing?.mood.orEmpty()) }
    var story by remember { mutableStateOf(existing?.story.orEmpty()) }
    var highlight by remember { mutableStateOf(existing?.highlight.orEmpty()) }
    var selectingFilm by remember { mutableStateOf(false) }
    var selectingMood by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var validation by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val saving by rememberUpdatedState(busy)
    val amoled = MaterialTheme.colorScheme.background == Color.Black
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !saving || it != SheetValue.Hidden }),
        sheetMaxWidth = 520.dp, containerColor = if (amoled) Color(0xFF141414) else Color(0xFF1C2135),
        contentColor = DctForeground
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("YOUR PERSONAL CINEMA SCRAPBOOK", color = memoryLilac, fontSize = 9.sp, letterSpacing = 1.sp)
            Text(if (existing == null) "Save this moment" else "Edit your memory", fontSize = 21.sp, lineHeight = 28.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .testTag("memory-editor-fields"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Screening", fontSize = 12.sp, color = memoryMuted)
                if (existing == null) OutlinedButton(onClick = { focus.clearFocus(); selectingFilm = true }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("memory-screening")) {
                    Text(film?.let { "${it.title} · ${it.date}" } ?: "Choose a screening",
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else Text("${existing.film.title} · ${existing.dateLabel}", fontSize = 13.sp)
                OutlinedTextField(title, { title = it.take(80) }, enabled = !busy, singleLine = true,
                    label = { Text("Memory title") }, modifier = Modifier.fillMaxWidth().testTag("memory-title"))
                Box {
                    OutlinedButton(onClick = { focus.clearFocus(); selectingMood = true }, enabled = !busy) {
                        Text(mood.ifBlank { "Choose a feeling (optional)" })
                    }
                    DropdownMenu(expanded = selectingMood, onDismissRequest = { selectingMood = false }) {
                        (listOf("") + memoryMoods.drop(1)).forEach { value ->
                            DropdownMenuItem(text = { Text(value.ifBlank { "No feeling selected" }) },
                                onClick = { mood = value; selectingMood = false })
                        }
                    }
                }
                OutlinedTextField(story, { story = it.take(1600); validation = false }, enabled = !busy, minLines = 2, maxLines = 5,
                    label = { Text("The story behind this screening") }, modifier = Modifier.fillMaxWidth().testTag("memory-story"))
                OutlinedTextField(highlight, { highlight = it.take(220); validation = false }, enabled = !busy, minLines = 1, maxLines = 3,
                    label = { Text("Favourite moment") }, modifier = Modifier.fillMaxWidth().testTag("memory-highlight"))
                if (existing != null) TextButton(onClick = { focus.clearFocus(); confirmingDelete = true },
                    enabled = !busy, modifier = Modifier.testTag("memory-delete")) {
                    Text("Delete this memory", color = MaterialTheme.colorScheme.error)
                }
            }
            if (validation) Text("Add a story or a favourite moment before saving.", color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp, lineHeight = 16.sp)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 16.sp)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") }
                Button(enabled = !busy && film != null, onClick = {
                    focus.clearFocus()
                    val target = film ?: return@Button
                    validation = story.isBlank() && highlight.isBlank()
                    if (!validation) {
                        val draft = MemoryDraft(title, mood, story, highlight)
                        submit(target, if (existing == null) MemoryChange.Add(memoryId, draft) else MemoryChange.Edit(memoryId, draft))
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = memoryLilac, contentColor = Color(0xFF231A38))) {
                    Text(if (busy) "Saving…" else if (existing == null) "Save memory" else "Save changes")
                }
            }
        }
    }
    if (selectingFilm) AlertDialog(onDismissRequest = { selectingFilm = false }, title = { Text("Choose a screening") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(films, key = { it.id }) { visit ->
                    TextButton(onClick = { film = visit; selectingFilm = false }) {
                        Text("${visit.title} · ${visit.date}")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { selectingFilm = false }) { Text("Cancel") } })
    if (confirmingDelete && existing != null) AlertDialog(onDismissRequest = { confirmingDelete = false },
        title = { Text("Delete this memory?") }, text = { Text("The screening will stay in your diary.") },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                confirmingDelete = false
                submit(existing.film, MemoryChange.Remove(existing.id))
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } })
}
