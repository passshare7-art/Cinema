package com.dctcinema.nativebeta

import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

internal data class TicketFields(val title:String?=null,val cinema:String?=null,val format:String?=null,val date:String?=null,val time:String?=null,val seats:String?=null,val bookingId:String?=null,val platform:String?=null,val original:BigDecimal?=null,val paid:BigDecimal?=null){
    fun fieldsCount()=listOf(title,cinema,format,date,time,seats,bookingId,platform,original,paid).count{it!=null}
}
internal object TicketParser{
    private fun rx(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE)
    private val venue=rx("""\b(?:PVR(?:\s*INOX)?|INOX|Cinépolis|Cinepolis|Cinemax|Miraj|Rajhans|MovieTime|MovieMax|Fun Cinemas|Carnival|Mukta|Gold Cinema|Wave Cinemas|City Pride|NY Cinemas|Asian Cinemas|Prasads|Gopalan|AGS Cinemas|SPI Cinemas|Sathyam|AMB Cinemas|Raj Mandir|CineSquare)\b""")
    private val noise=rx("""\b(?:booking|ticket|confirmed|admit|seat|screen|audi(?:torium)?|payment|total|paid|theatre|theater|qr code|amount|price|order|transaction|customer support|terms and conditions)\b""")
    private val seatCode=rx("""\b[A-Z]{1,3}\s*[- ]?\s*\d{1,3}\b""")
    private val seatLabel=rx("""^(?:YOUR\s+)?SEATS?(?:\(S\))?(?:\s*(?:NO\.?|NUMBERS?|DETAILS?|ALLOTTED))?\s*[:#-]?\s*(.*)$""")
    private fun date(y:Int,m:Int,d:Int)=runCatching{LocalDate.of(y,m,d).toString()}.getOrNull()
    fun parse(text:String):TicketFields{
        val lines=text.lineSequence().map{it.replace('\u00a0',' ').replace(rx("""[ \t]+""")," ").trim()}.filter{it.isNotBlank()}.take(500).toList()
        val all=lines.joinToString("\n")
        fun first(vararg rules:String)=rules.firstNotNullOfOrNull{rx(it).find(all)?.groupValues?.getOrNull(1)?.trim()}
        val platform=when{
            rx("""book\s*my\s*show|\bbms\b|m-ticket""").containsMatchIn(all)->"BookMyShow"
            rx("""\bpaytm\b""").containsMatchIn(all)->"Paytm"
            rx("""\bdistrict\b""").containsMatchIn(all)->"District"
            rx("""ticket\s*new""").containsMatchIn(all)->"TicketNew"
            else->null
        }
        fun cleanTitle(s:String)=s.replace(rx("""\s*\((?:U/A|U|A|UA|18\+|2D|3D)\)\s*$"""),"").replace(rx("""\s+(?:U/A|UA|2D|3D)$"""),"").trim()
        fun plausible(s:String)=s.length in 3..80&&s.count{it.isLetter()}>=3&&!noise.containsMatchIn(s)&&!venue.containsMatchIn(s)&&!rx("""\d{1,2}:\d{2}|20\d{2}|₹|\b(?:rs|inr)\b|bookmyshow|paytm|district|ticketnew""").containsMatchIn(s)
        val explicit=first("""(?:movie|film)\s*(?:name|title)?\s*[:\-]\s*([^\n|]{2,90})""","""(?:now showing|booking for|ticket for|tickets for|booking confirmed for|confirmed for)\s*[:\-]?\s*([^\n|]{2,90})""")?.let(::cleanTitle)?.takeIf(::plausible)
        val heading=lines.indexOfFirst{rx("""your ticket|your booking is confirmed|movie booking details|booking details|ticket details|movie tickets|m-ticket|booking confirmed""").containsMatchIn(it)}
        val candidates=if(heading>=0)lines.drop(heading+1).take(15)else lines.take(12)
        val fallback=candidates.mapIndexedNotNull{i,l->
            val t=cleanTitle(l)
            if(!plausible(t))null else {
                var score=t.count{it.isLetter()}.toDouble()/t.length+minOf(5,t.split(rx("""\s+""")).size)*.07
                if(rx("""\b(?:2d|3d|imax|u/a|ua|hindi|english)\b""").containsMatchIn(l))score+=.18
                if(t==t.uppercase(Locale.ROOT))score+=.1
                if(heading<0)score-=.12
                Triple(t,score,i)
            }
        }.sortedWith(compareByDescending<Triple<String,Double,Int>>{it.second}.thenBy{it.third}).firstOrNull()?.takeIf{it.second>.78}?.first
        val cinema=lines.firstOrNull{venue.containsMatchIn(it)&&!rx("""ticket|booking|cinema format|booking id""").containsMatchIn(it)&&it.length<=100}
        val fmtText=all.uppercase(Locale.ROOT).replace(rx("""\bI\s*MAX\b"""),"IMAX").replace(rx("""\b4\s*D\s*X\b"""),"4DX").replace(rx("""\bM\s*X\s*4\s*D\b"""),"MX4D").replace(rx("""\bSCREEN\s*X\b"""),"SCREENX")
        val format=listOf("""\bIMAX\b""" to "IMAX","""\b(?:4DX|MX4D)\b""" to "4DX","""\bDOLBY\b""" to "Dolby","""\b(?:SCREENX|ICE|ONYX|D[- ]?BOX|LASER)\b""" to "Premium","""\b(?:RECLINER|LUXE)\b""" to "Recliner","""\b3D\b""" to "Premium","""\b2D\b""" to "Standard").firstOrNull{rx(it.first).containsMatchIn(fmtText)}?.second
        // A labelled show date takes priority over an unlabelled timestamp in any format.
        val preferredDate = rx("""\b(?:show\s*date|date\s*watched|screening\s*date|show\s*time)\b""")
        val paymentDate = rx("""\b(?:booking\s*date|transaction\s*date|order\s*date)\b""")
        val monthPattern = "Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?"
        val iso = rx("""\b(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})\b""")
        val numeric = rx("""\b(\d{1,2})[-/.](\d{1,2})[-/.](20\d{2})\b""")
        val named = rx("""\b(\d{1,2})\s+($monthPattern)\s+(20\d{2})\b""")
        val reverse = rx("""\b($monthPattern)\s+(\d{1,2}),?\s+(20\d{2})\b""")
        fun month(s: String) = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(s.take(3).lowercase(Locale.ROOT)) + 1
        fun dateIn(line: String): String? {
            if (paymentDate.containsMatchIn(line)) return null
            return iso.findAll(line).firstNotNullOfOrNull { date(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
                ?: numeric.findAll(line).firstNotNullOfOrNull { date(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
                ?: named.findAll(line).firstNotNullOfOrNull { date(it.groupValues[3].toInt(), month(it.groupValues[2]), it.groupValues[1].toInt()) }
                ?: reverse.findAll(line).firstNotNullOfOrNull { date(it.groupValues[3].toInt(), month(it.groupValues[1]), it.groupValues[2].toInt()) }
        }
        val date = lines.firstNotNullOfOrNull { line -> if (preferredDate.containsMatchIn(line)) dateIn(line) else null }
            ?: lines.indices.firstNotNullOfOrNull { index ->
                if (preferredDate.matches(lines[index].trimEnd(':', '-', ' '))) lines.getOrNull(index + 1)?.let(::dateIn)
                else null
            }
            ?: lines.firstNotNullOfOrNull(::dateIn)
        val rawTime=first("""\b(?:show\s*time|start\s*time)\s*[:\-]?\s*(\d{1,2}:\d{2}\s*(?:AM|PM)?)""","""\b(\d{1,2}:\d{2}\s*(?:AM|PM))\b""")
        val tm=rawTime?.let{rx("""^(\d{1,2}):(\d{2})\s*(AM|PM)?$""").matchEntire(it)}
        val time=tm?.let{var h=it.groupValues[1].toInt();val m=it.groupValues[2].toInt();val ampm=it.groupValues[3].uppercase(Locale.ROOT);if(ampm.isNotBlank()){if(h !in 1..12)return@let null;h=h%12+if(ampm=="PM")12 else 0};if(h in 0..23&&m in 0..59)String.format(Locale.ROOT,"%02d:%02d",h,m)else null}
        var seats:String?=null
        for((i,line) in lines.withIndex()){
            val label=seatLabel.matchEntire(line)?:continue
            var value=label.groupValues[1]
            if(!seatCode.containsMatchIn(value)){
                for(next in lines.drop(i+1).take(2)){if(rx("""^(?:BOOKING|SCREEN|AUDI|CINEMA|DATE|TIME|SHOW)\b""").containsMatchIn(next)||seatLabel.matches(next))break;value+=" "+next;if(seatCode.containsMatchIn(value))break}
            }
            val codes=seatCode.findAll(value).map{it.value.replace(rx("""[\s-]+"""),"").uppercase(Locale.ROOT)}.distinct().toList()
            if(codes.isNotEmpty()){seats=codes.joinToString(", ").take(80);break}
            if(rx("""^\s*\d{1,3}(?:\s*[,;&/]\s*\d{1,3})*\s*$""").matches(value)){seats=value.trim();break}
        }
        if(seats==null)seats=first("""\b(?:CLASS\s+[A-Z0-9 -]{1,18}|BALCONY|RECLINER|GOLD|PLATINUM|PREMIUM)\s*[-:]\s*((?:[A-Z]{1,3}[- ]?\d{1,3})(?:\s*[,;&/]\s*[A-Z]{1,3}[- ]?\d{1,3})*)\b""")?.let{seatCode.findAll(it).map{m->m.value.replace(rx("""[\s-]+"""),"")}.joinToString(", ")}
        val booking=first("""(?:booking\s*(?:id|no\.?|ref(?:erence)?)|order\s*(?:id|no\.?)|transaction\s*id|confirmation\s*(?:no\.?|number))\s*[:#\-]\s*([A-Z0-9-]{5,40})""")
        fun verifiedAmount(value: String?) = value?.replace(",", "")?.toBigDecimalOrNull()
            ?.takeIf { it.signum() >= 0 && it <= BigDecimal("10000000") }
        fun amount(line:String):BigDecimal?{
            val match=rx("""(?:₹|rs\.?|inr)\s*([\d,]+(?:\.\d{1,2})?)|(?:^|\s)([\d,]+\.\d{2})(?=\s|$)""").find(line)
            val bare=rx("""(?:price|amount|fare|total|paid|payable|value)\D{0,12}([\d,]+(?:\.\d{1,2})?)""").find(line)
            return verifiedAmount(match?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() } ?: bare?.groupValues?.get(1))
        }
        fun labeled(pattern:String,skip:String?=null):BigDecimal?{
            for((i,l) in lines.withIndex())if(rx(pattern).containsMatchIn(l)&&(skip==null||!rx(skip).containsMatchIn(l))){
                amount(l)?.let{return it}
                val next=lines.getOrNull(i+1)
                if(next!=null&&rx("""^\s*(?:₹|rs\.?|inr)?\s*[\d,]+(?:\.\d{1,2})?\s*$""").matches(next))verifiedAmount(next.replace(rx("""[^\d.]"""), ""))?.let { return it }
            }
            return null
        }
        val original=labeled("""\b(?:original\s*(?:ticket\s*)?price|ticket\s*(?:price|amount)|base\s*fare|face\s*value|sub\s*total|subtotal|total\s*ticket\s*(?:price|amount))\b""","""\bnet\s*ticket\s*price\b""")
        val paid=labeled("""\b(?:total\s*amount\s*paid|amount\s*paid|grand\s*total|net\s*payable|total\s*payable|booking\s*amount|final\s*amount|paid\s*amount|total\s*paid|amount\s*payable|order\s*total)\b""")?:labeled("""^\s*(?:total|payable)\b""","""\btotal\s*ticket\b""")
        return TicketFields(explicit?:fallback,cinema,format,date,time,seats,booking,platform,original,paid)
    }
}
