package com.dctcinema.nativeapp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import org.json.JSONObject
import java.time.Instant
import java.time.YearMonth
import java.util.Locale

@Composable fun Insights(start: Int) {
    val journal=LocalJournal.current
    var year by rememberSaveable { mutableStateOf(start.toString()) }
    val all=year=="All time"
    val rows=journal.shown.filter { all || it.date.startsWith(year) }
    Page {
        Display("Insights",38)
        Choices(listOf("All time",start.toString())+journal.shown.map { it.date.take(4) },year) {year=it}
        Panel(tint=Lilac) {
            Kicker("Visits · $year")
            Display(rows.size.toString(),48)
            Line("Total paid",rupees(rows.paid()))
            Line("Saved",rupees(rows.saved()),Mint)
            Line("Average price",rupees(rows.paid()/rows.size.coerceAtLeast(1)))
            val annual = if(all) rows.mapNotNull {it.date.take(4).toIntOrNull()}.minOrNull()
                ?.let { (YearMonth.now().year-it+1).coerceAtLeast(1) } ?: 1 else 1
            Line("Monthly average","%.1f".format(Locale.US,rows.size/(annual*12.0)))
            Kicker("Monthly attendance")
            Chart((1..12).map { m -> rows.count { it.date.substring(5,7).toIntOrNull()==m }.toLong() })
        }
        listOf("Genres" to rows.groupBy {it.genre},"Cinemas" to rows.groupBy {it.cinema},
            "Projection" to rows.groupBy {it.format}).forEach { (title,groups) ->
            Panel {
                Display(title,25)
                groups.entries.sortedByDescending {it.value.size}.forEach { (k,v) ->
                    Line(k.ifBlank { "Unspecified" },"${v.size} · ${rupees(v.paid())}")
                    Meter(v.size.toFloat()/rows.size,Lilac)
                }
            }
        }
    }
}

@Composable private fun Chart(values: List<Long>, start: Int = 1) {
    val max = (values.maxOrNull() ?: 1).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom) {
        values.forEachIndexed { i,value ->
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.width(12.dp).height((3+68*value.toFloat()/max).dp)
                    .background(if(value>0) Lilac else Mist.copy(.4f),MaterialTheme.shapes.small))
                Note("JFMAMJJASOND"[(i+start-1)%12].toString())
            }
        }
    }
}

@Composable fun Spending(start: YearMonth) {
    val j=LocalJournal.current
    val s=LocalStudio.current
    val visits=j.shown.filterNot {it.legacy}
    var period by remember {mutableStateOf(start)}
    var yearly by rememberSaveable {mutableStateOf(false)}
    val prefix=if(yearly) period.year.toString() else period.toString()
    val prev=if(yearly) (period.year-1).toString() else period.minusMonths(1).toString()
    val key=(if(yearly) "y_" else "m_")+prefix
    val goal=j.get("limit",key).orEmpty()
    var input by remember(key,goal) {mutableStateOf(goal)}
    var query by rememberSaveable {mutableStateOf("")}
    var sort by rememberSaveable {mutableStateOf("Newest")}
    val rows=visits.filter {it.date.startsWith(prefix)}
    val paid=rows.paid()
    Page {
        Display("Spending Tracker")
        Choices(listOf("Monthly","Yearly"), if(yearly)"Yearly" else "Monthly") {yearly=it=="Yearly"}
        Period(if(yearly) prefix else period.label()) {period=period.plusMonths(if(yearly) 12*it else it)}
        Panel(tint=Gold) {
            Kicker("Actual amount paid")
            Display(rupees(paid),44)
            Line("Previous period",rupees(visits.filter {it.date.startsWith(prev)}.paid()))
            Line("Original",rupees(paid+rows.saved()))
            Line("Savings · ${rows.rate()}%",rupees(rows.saved()),Mint)
            Line("Average per visit",rupees(paid/rows.size.coerceAtLeast(1)))
            rows.maxByOrNull { it.paid }?.let {Line("Highest · ${it.title}",rupees(it.paid))}
        }
        Panel {
            Kicker("Personal limit")
            Field("Limit ₹",input,true) {input=it}
            Button({
                if(runCatching {input.ifBlank {"0"}.toPaise()}.getOrDefault(-1)>=0)
                    s.prefer(j.owner,"limit",key,input.ifBlank {"0"})
                else s.notify("Enter a valid limit")
            }) {Text("Save limit")}
            val limit=runCatching {goal.toPaise()}.getOrDefault(0)
            if(limit>0) {
                Meter(paid.toFloat()/limit,if(paid>limit)Gold else Mint)
                Note("${rupees(limit-paid)} remaining")
            }
        }
        Panel {
            Display("Spending trend",26)
            val from=if(yearly) period.withMonth(1) else period.minusMonths(5)
            Chart((0 until if(yearly)12 else 6).map {i -> visits.filter {it.date.startsWith(from.plusMonths(i.toLong()).toString())}.paid()},from.monthValue)
            rows.groupBy {it.cinema}.entries.sortedByDescending {it.value.paid()}.take(5).forEach {
                Line(it.key.ifBlank {"Unspecified"},rupees(it.value.paid()))
            }
        }
        Field("Find a ticket",query) {query=it}
        Choices(listOf("Newest","Oldest","Highest","Lowest"),sort) {sort=it}
        val sorted=when(sort) {
            "Oldest"->rows.reversed()
            "Highest"->rows.sortedByDescending {it.paid}
            "Lowest"->rows.sortedBy {it.paid}
            else->rows
        }
        sorted.filter { "${it.title} ${it.cinema}".contains(query,true) }.forEach {Line("${it.title} · ${it.date}",rupees(it.paid))}
    }
}

@Composable fun Reviews(open: (Visit)->Unit) {
    var filter by rememberSaveable {mutableStateOf("All")}
    var query by rememberSaveable {mutableStateOf("")}
    var order by rememberSaveable {mutableStateOf("Recent")}
    val rows=LocalJournal.current.shown.filter { !it.legacy && it.rating>0 }
    Page {
        Display("Personal reviews")
        Note("${rows.count { it.json.has("review") }} reviews · ${rows.size} rated films")
        Field("Search films, cinema or genre",query) {query=it}
        Choices(listOf("All","Reviewed","To review"),filter) {filter=it}
        Choices(listOf("Recent","Oldest","Highest"),order) {order=it}
        val sorted=when(order) {
            "Oldest"->rows.reversed()
            "Highest"->rows.sortedByDescending {it.json.optJSONObject("review")?.optDouble("overall",0.0) ?: 0.0}
            else->rows
        }
        sorted.filter { (filter=="All" || (filter=="Reviewed")==it.json.has("review")) &&
            "${it.title} ${it.cinema} ${it.genre}".contains(query,true) }.forEach { item ->
            VisitRow(item,open)
            item.json.optJSONObject("review")?.let { Note("★ ${it.optDouble("overall")}   "+it.optString("text")) }
        }
    }
}

@Composable fun ReviewForm(visit: Visit, close: ()->Unit) {
    val s=LocalStudio.current
    val startedAt = rememberSaveable { visit.revision }
    val r=visit.json.optJSONObject("review") ?: JSONObject()
    val groups=mapOf("story" to "Story","visualEffects" to "Visual effects","sound" to "Sound & score",
        "cinematography" to "Cinematography","overall" to "Overall experience")
    val values=remember { mutableStateMapOf<String,Double>().apply {groups.keys.forEach {put(it,r.optDouble(it,0.0))}} }
    var text by rememberSaveable {mutableStateOf(r.optString("text"))}
    var highlight by rememberSaveable {mutableStateOf(r.optString("highlight"))}
    var spoilers by rememberSaveable {mutableStateOf(r.optBoolean("spoilers"))}
    var rewatch by rememberSaveable {mutableStateOf(r.optString("rewatch"))}
    Sheet(close) {
        Display(visit.title)
        groups.forEach { (id,label) -> Rating(label,values.getValue(id)) {values[id]=it} }
        Field("Review",text,lines=4) {text=it.take(1800)}
        Field("Favourite moment",highlight) {highlight=it}
        Row(verticalAlignment=Alignment.CenterVertically) { Checkbox(spoilers,{spoilers=it}); Text("Contains spoilers") }
        Note("Would you watch it again?")
        Choices(listOf("yes","maybe","no"),rewatch) {rewatch=it}
        if(startedAt!=visit.revision) Note("This screening changed. Reopen it to review the latest copy.",Gold)
        Button({
            val next=JSONObject(r.toString()).put("text",text).put("highlight",highlight)
                .put("spoilers",spoilers).put("rewatch",rewatch).put("updatedAt",Instant.now().toString())
            values.forEach { (k,v)->next.put(k,v) }
            s.task("Review saved",close) {s.save(visit,visit.edited {put("review",next)})}
        },enabled=values.getValue("overall")>0 && visit.state!=CONFLICT && visit.revision==startedAt) {Text("Save review")}
    }
}
