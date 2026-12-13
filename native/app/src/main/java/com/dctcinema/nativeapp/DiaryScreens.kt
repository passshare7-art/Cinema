package com.dctcinema.nativeapp

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

fun YearMonth.label() = format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ENGLISH))
fun List<Visit>.paid() = sumOf { it.paid }
fun List<Visit>.saved() = sumOf { it.saving }
fun List<Visit>.rate() = if (paid()+saved() == 0L) 0 else (100.0*saved()/(paid()+saved())).toInt()

@Composable fun Choices(items: List<String>, selected: String, pick: (String)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        items.distinct().forEach { item -> FilterChip(item==selected,{pick(item)},label={Text(item)}) }
    }
}

@Composable fun Period(label: String, change: (Long)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        OutlinedButton({change(-1)}) { Text("‹",fontSize=21.sp) }
        Display(label,27)
        OutlinedButton({change(1)}) { Text("›",fontSize=21.sp) }
    }
}

@Composable fun Line(label: String, value: String, color: Color = Paper) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Note(label,modifier=Modifier.weight(1f))
        Text(value,color=color,fontWeight=FontWeight.Medium,fontSize=15.sp)
    }
}

@Composable fun Meter(value: Float, color: Color = Gold) {
    val fraction by animateFloatAsState(value.coerceIn(0f,1f),tween(520),label="Progress")
    Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(.08f),CircleShape)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Brush.horizontalGradient(listOf(color.copy(.55f),color)),CircleShape))
    }
}

@Composable private fun Summary(page: Int, period: YearMonth, all: List<Visit>) {
    val month = page == 0
    val prefix = if (month) period.toString() else period.year.toString()
    val before = if (month) period.minusMonths(1).toString() else (period.year-1).toString()
    val rows = all.filter { it.date.startsWith(prefix) }
    val delta = rows.size-all.count { it.date.startsWith(before) }
    Panel(tint=if(month) Lilac else Gold) {
        Kicker(if(month) period.label() else "Year in cinema  ·  $prefix")
        Row(verticalAlignment=Alignment.CenterVertically) {
            Display("${rows.size}",52)
            Text("  visits",fontSize=18.sp,color=Paper)
            Spacer(Modifier.weight(1f))
            Note((if(delta>0) "+" else "")+"$delta vs last "+if(month) "month" else "year", if(delta>=0) Mint else Gold)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            listOf("Original" to rows.paid()+rows.saved(),"Saved" to rows.saved(),"Paid" to rows.paid()).forEach { (label,amount) ->
                Column { Note(label); Text(rupees(amount),color=if(label=="Saved") Mint else Paper,fontWeight=FontWeight.SemiBold) }
            }
        }
        Meter(rows.rate()/100f,Mint)
        Note("${rows.rate()}% saved on tickets")
    }
}

@Composable fun VisitRow(row: Visit, open: (Visit)->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.06f))
        .clickable {open(row)}.padding(11.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Artwork(row.poster,row.title,Modifier.size(59.dp,86.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(row.title,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
            Note(listOf(row.cinema,row.format).filter(String::isNotBlank).joinToString(" · "))
            Note(row.date + if(row.legacy) " · Imported" else "")
            if(row.state==CONFLICT) Note("Review conflict",Gold)
            if (row.rating>0 || row.pinned) Note((if(row.rating>0)"★ ${row.rating}" else "") + if(row.pinned)"  Masterpiece" else "",Gold)
        }
        Column(horizontalAlignment=Alignment.End) {
            Text(rupees(row.paid),fontWeight=FontWeight.SemiBold)
            if(row.saving>0) Note("−"+rupees(row.saving),Mint)
        }
    }
}

@Composable fun Home(period: YearMonth, set: (YearMonth)->Unit, go: (String)->Unit, open: (Visit)->Unit) {
    val journal = LocalJournal.current
    val studio = LocalStudio.current
    val all = journal.shown
    var search by rememberSaveable { mutableStateOf("") }
    var expand by rememberSaveable { mutableStateOf(false) }
    val shown = all.filter { row -> if (search.isBlank()) row.date.startsWith(period.toString())
        else listOf(row.title,row.cinema,row.format,row.date).any { it.contains(search.trim(),true) } }
    val strip = rememberLazyListState()
    LaunchedEffect(period) { strip.animateScrollToItem((period.monthValue - 3).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(start=18.dp,end=18.dp,bottom=124.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,
                placeholder={Text("Search films, cinemas or dates")},shape=CircleShape,
                trailingIcon={if(search.isNotEmpty()) TextButton({search=""}) { Text("Clear") }})
        }
        if (search.isBlank()) {
            item { Period(period.year.toString()) {set(period.plusYears(it))} }
            item {
                LazyRow(state=strip,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(12) { i ->
                        val month=period.withMonth(i+1)
                        val color=if(month==period) Ink else Mist
                        Column(Modifier.size(57.dp,58.dp).clip(RoundedCornerShape(17.dp))
                            .background(if(month==period) Gold else Color.White.copy(.07f))
                            .clickable { set(month) },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Text(month.month.name.take(3),color=color,fontSize=12.sp,fontWeight=FontWeight.Bold)
                            Note(all.count { it.date.startsWith(month.toString()) }.toString(),color)
                        }
                    }
                }
            }
            if (period != YearMonth.now()) item { TextButton({set(YearMonth.now())}) {Text("Back to this month")} }
            item {
                val pages=rememberPagerState { 2 }
                val scope=rememberCoroutineScope()
                HorizontalPager(pages,pageSpacing=10.dp) { Summary(it,period,all) }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) {
                    repeat(2) { index ->
                        Box(Modifier.clickable {scope.launch { pages.animateScrollToPage(index) }}.padding(6.dp)
                            .size(if(pages.currentPage==index) 20.dp else 6.dp,6.dp)
                            .background(if(pages.currentPage==index) Gold else Mist.copy(.4f),CircleShape))
                    }
                }
            }
        }
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Display(if(search.isBlank()) "Screenings" else "Results",28,Modifier.weight(1f))
                Button({go("Add")}) {Text("＋ Add movie")}
            }
        }
        if(shown.isEmpty()) item {
            Panel {
                if(all.isEmpty() && journal.owner==GUEST) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) {
                        listOf("Vesper","Solstice","Azure").forEachIndexed { i,t ->
                            Artwork("",t,Modifier.rotate((i-1)*8f).size(72.dp,108.dp))
                        }
                    }
                    Display("Your first screening",28)
                    Note("Scan a ticket or enter the details yourself. This test diary stays on this device.")
                    OutlinedButton({ studio.demo() }) { Text("Explore with 3 sample films") }
                } else Note(if(search.isBlank()) "No visits this month." else "No matching screenings.")
            }
        }
        items(shown,key={it.id}) { VisitRow(it,open) }
        if (search.isBlank()) item {
            TextButton({expand=!expand}) {Text("Full year breakdown  ·  ${period.year}  "+if(expand)"−" else "＋")}
            if (expand) Panel {
                (1..12).forEach { i ->
                    val month = period.withMonth(i)
                    val rows = all.filter { it.date.startsWith(month.toString()) }
                    Box(Modifier.clickable {set(month)}.padding(vertical=6.dp)) {
                        Line("${month.month}  ·  ${rows.size}",rupees(rows.paid()))
                    }
                }
            }
            TextButton({go("Wallet")}) { Text("Gift card vault  ›") }
        }
    }
}

@Composable fun Masterpieces(open: (Visit)->Unit) {
    val rows = LocalJournal.current.shown.filter {it.pinned}
    var filter by rememberSaveable { mutableStateOf("All") }
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Display("Masterpiece")
        Note("${rows.size} selected  ·  ${rupees(rows.saved())} saved",Gold)
        Choices(listOf("All","Highest rated")+rows.map { it.genre }.filter {it.isNotBlank()}, filter) {filter=it}
        if (rows.isEmpty()) Note("Choose Masterpiece on a screening to put it on your shelf.")
        LazyVerticalGrid(GridCells.Adaptive(130.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),
            verticalArrangement=Arrangement.spacedBy(20.dp),contentPadding=PaddingValues(bottom=124.dp)) {
            items(rows.filter { filter=="All" || it.genre==filter || (filter=="Highest rated" && it.rating>=4) },key={it.id}) {
                Column(Modifier.clickable { open(it) }) {
                    Artwork(it.poster,it.title,Modifier.fillMaxWidth().aspectRatio(.68f))
                    Text(it.title,Modifier.padding(top=7.dp),fontWeight=FontWeight.Bold)
                    Note("${it.genre}  ·  ★ ${it.rating}",Gold)
                }
            }
        }
    }
}

@Composable fun Hub(go: (String)->Unit) {
    Page {
        Kicker("Your personal theatre")
        Display("Cinema Hub",40)
        listOf("Calendar" to "India releases and alerts", "Spending" to "Ticket history and limits",
            "Reviews" to "Your personal critic’s cut", "Memories" to "Photographs and stories",
            "Wallet" to "Gift card vault", "Backup" to "Import and export").forEach { (page,sub) ->
            Panel(Modifier.clip(RoundedCornerShape(26.dp)).clickable {go(page)}) {
                Line(sub,"›",Lilac); Display(page,27)
            }
        }
        Note("Coming soon  ·  Cinema Achievements  ·  My Cinema Yearbook")
    }
}
