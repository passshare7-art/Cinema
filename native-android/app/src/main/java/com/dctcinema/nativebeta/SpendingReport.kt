package com.dctcinema.nativebeta

import java.math.BigDecimal
import java.time.YearMonth

internal object SpendingReport {
    data class Result(val csv:String,val count:Int)
    fun period(input:String,yearly:Boolean):String? {
        val v=input.trim()
        return if(yearly) v.takeIf{Regex("[0-9]{4}").matches(it)&&it.toInt() in 1900..9999}
        else v.takeIf{Regex("[0-9]{4}-[0-9]{2}").matches(it)&&runCatching{YearMonth.parse(it).year in 1900..9999}.getOrDefault(false)}
    }
    private fun quote(v:String)="\""+v.replace("\"","\"\"")+"\""
    // A quoted cell alone is not enough to prevent spreadsheet formula execution.
    internal fun textCell(v:String):String {
        val stripped=v.trimStart()
        val risky=v.startsWith("\t")||v.startsWith("\r")||v.startsWith("\n")||stripped.firstOrNull() in listOf('=','+','-','@')
        return quote(if(risky) "'"+v else v)
    }
    private fun amount(v:Double?)=v?.takeIf{it.isFinite()}?.let{BigDecimal.valueOf(it)}?:BigDecimal.ZERO
    private fun numeric(v:BigDecimal)=quote(v.stripTrailingZeros().toPlainString())
    fun generate(films:List<Screening>,requested:String):Result {
        require(period(requested,requested.length==4)==requested)
        val rows=films.filter{!it.legacy&&it.date.startsWith(requested+"-")}
        val header=listOf("Movie","Watch date","Cinema","Format","Original ticket value","Savings","Actual paid").joinToString(","){quote(it)}
        val lines=rows.map{f->
            val paid=amount(f.paid);val saved=amount(f.saved)
            listOf(textCell(f.title),textCell(f.date),textCell(f.cinema),textCell(f.format),numeric(paid+saved),numeric(saved),numeric(paid)).joinToString(",")
        }
        return Result("\uFEFF"+(listOf(header)+lines).joinToString("\r\n"),rows.size)
    }
}
