package com.dctcinema.nativebeta

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val reviewLabels = listOf(
    "story" to "Story",
    "visualEffects" to "Visual effects",
    "sound" to "Sound & score",
    "cinematography" to "Cinematography",
    "overall" to "Overall experience"
)
private val rewatchOptions = listOf("" to "Not decided", "yes" to "Absolutely", "maybe" to "Maybe", "no" to "Probably not")
private val reviewInk = Color(0xFFF5F4FF)
private val reviewMuted = Color(0xFFAAB4D0)
private val reviewAccent = Color(0xFFC5A5FF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativeReview(f: Screening, busy: Boolean, serverError: String, close: () -> Unit, save: (JSONObject) -> Unit) {
    val previous = remember(f.id) {
        runCatching { JSONObject(f.raw).optJSONObject("review") }.getOrNull() ?: JSONObject()
    }
    val ratings = remember(f.id) {
        mutableStateMapOf<String, Double>().apply {
            reviewLabels.forEach { (key, _) -> put(key, previous.optDouble(key, 0.0).takeIf { it.isFinite() && it in 0.0..5.0 } ?: 0.0) }
        }
    }
    var text by remember(f.id) { mutableStateOf(previous.optString("text", "")) }
    var highlight by remember(f.id) { mutableStateOf(previous.optString("highlight", "")) }
    var spoilers by remember(f.id) { mutableStateOf(previous.optBoolean("spoilers")) }
    var rewatch by remember(f.id) { mutableStateOf(previous.optString("rewatch", "")) }
    var error by remember(f.id) { mutableStateOf("") }
    val saving by rememberUpdatedState(busy)
    val date = remember(f.date) {
        runCatching { LocalDate.parse(f.date).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) }.getOrDefault(f.date)
    }
    val shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp)
    val surface = if (MaterialTheme.colorScheme.background == Color.Black) Color(0xFF111111) else Color(0xFF14182D)
    val edge = reviewInk.copy(alpha = .14f)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) close() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !saving || it != SheetValue.Hidden }),
        sheetMaxWidth = 560.dp,
        shape = shape,
        dragHandle = null,
        containerColor = surface,
        contentColor = reviewInk,
        scrimColor = Color(0xFF03050E).copy(alpha = .78f)
    ) {
        Column(Modifier.fillMaxWidth().border(1.dp, edge, shape)) {
            Row(Modifier.fillMaxWidth().padding(start = 19.dp, top = 18.dp, end = 19.dp, bottom = 13.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("YOUR PERSONAL REVIEW", color = reviewAccent, fontSize = 9.sp, lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text(f.title, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
                    Text(date, fontSize = 11.sp, lineHeight = 14.sp, color = reviewMuted)
                }
                Box(Modifier.size(36.dp).clip(CircleShape).background(reviewInk.copy(alpha = .07f))
                    .border(1.dp, edge, CircleShape).clickable(enabled = !busy, role = Role.Button, onClick = close)
                    .semantics { contentDescription = "Close review" }, contentAlignment = Alignment.Center) {
                    Text("×", fontSize = 22.sp, lineHeight = 24.sp)
                }
            }
            HorizontalDivider(color = edge)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val promptShape = RoundedCornerShape(15.dp)
                Row(Modifier.fillMaxWidth().clip(promptShape)
                    .background(Brush.horizontalGradient(listOf(Color(0x229B73FF), Color(0x1661B6FF))))
                    .border(1.dp, reviewAccent.copy(alpha = .17f), promptShape).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("✦", color = reviewAccent, fontSize = 21.sp)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("How did this film make you feel?", fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp)
                        Text("Rate each part of the experience. Your overall score is required.",
                            fontSize = 11.sp, lineHeight = 15.sp, color = reviewMuted)
                    }
                }
                val ratingShape = RoundedCornerShape(16.dp)
                Column(Modifier.fillMaxWidth().clip(ratingShape).background(reviewInk.copy(alpha = .028f))
                    .border(1.dp, edge, ratingShape)) {
                    reviewLabels.forEachIndexed { index, (key, label) ->
                        if (index > 0) HorizontalDivider(color = reviewInk.copy(alpha = .065f))
                        val rating = ratings.getValue(key)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(label, Modifier.weight(1f), fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                            DctRatingStars(rating, busy, {
                                ratings[key] = it
                                if (key == "overall") error = ""
                            }, Modifier.weight(1.65f), "review-$key",
                                "Rate $label", 21.dp, Color(0xFFE9C477))
                            val score = Modifier.width(44.dp).heightIn(min = 42.dp).testTag("review-score-$key")
                            val clear = if (rating == 0.0) Modifier else Modifier.clickable(
                                enabled = !busy, role = Role.Button
                            ) { ratings[key] = 0.0 }.semantics { contentDescription = "Clear $label rating" }
                            Box(score.then(clear), contentAlignment = Alignment.CenterEnd) {
                                Text(if (rating == 0.0) "Not rated" else "${rating.toString().removeSuffix(".0")}/5 ×",
                                    fontSize = 9.sp, lineHeight = 12.sp, color = reviewMuted,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
                            }
                        }
                    }
                }
                OutlinedTextField(text, { text = it.take(1800) }, label = { Text("Your review") },
                    modifier = Modifier.fillMaxWidth(), minLines = 4, enabled = !busy, shape = RoundedCornerShape(13.dp))
                Text("${text.length} / 1800", color = reviewMuted, fontSize = 10.sp)
                OutlinedTextField(highlight, { highlight = it.take(180) }, label = { Text("Favourite moment / highlight") },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy, shape = RoundedCornerShape(13.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(spoilers, { spoilers = it }, enabled = !busy, modifier = Modifier.testTag("review-spoilers"))
                    Text("Contains spoilers", fontSize = 12.sp)
                }
                Text("Would you watch it again?", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                var rewatchMenu by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { rewatchMenu = true }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("review-rewatch"), shape = RoundedCornerShape(13.dp)) {
                        Text(rewatchOptions.firstOrNull { it.first == rewatch }?.second ?: "Not decided",
                            Modifier.weight(1f), color = reviewInk)
                        Text("⌄", color = reviewMuted)
                    }
                    DropdownMenu(expanded = rewatchMenu && !busy, onDismissRequest = { rewatchMenu = false }) {
                        rewatchOptions.forEach { (value, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { rewatch = value; rewatchMenu = false })
                        }
                    }
                }
            }
            HorizontalDivider(color = edge)
            Column(Modifier.fillMaxWidth().background(Color(0xFF0B0F1D)).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error.isNotBlank() || serverError.isNotBlank()) Text(error.ifBlank { serverError },
                    color = Color(0xFFFF97AD), fontSize = 12.sp, lineHeight = 16.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    val actionShape = RoundedCornerShape(14.dp)
                    OutlinedButton(onClick = close, enabled = !busy, shape = actionShape, modifier = Modifier.weight(1f)) {
                        Text("Cancel", color = reviewMuted, fontSize = 12.sp)
                    }
                    Box(Modifier.weight(2f).heightIn(min = 46.dp).clip(actionShape)
                        .background(if (busy) Brush.horizontalGradient(listOf(surface, surface))
                            else Brush.horizontalGradient(listOf(Color(0xFFBD8CFF), Color(0xFF82BAFF))))
                        .clickable(role = Role.Button, enabled = !busy) {
                            if (ratings.getValue("overall") <= 0.0) {
                                error = "Please choose your overall rating before saving."
                            } else {
                                error = ""
                                val review = JSONObject()
                                reviewLabels.forEach { (key, _) -> review.put(key, ratings.getValue(key)) }
                                review.put("text", text.trim()).put("highlight", highlight.trim()).put("spoilers", spoilers)
                                    .put("rewatch", rewatch).put("updatedAt", Instant.now().toString())
                                save(review)
                            }
                        }.padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(if (busy) "Saving…" else "Save review", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            color = if (busy) reviewMuted else Color(0xFF15152A))
                    }
                }
            }
        }
    }
}
