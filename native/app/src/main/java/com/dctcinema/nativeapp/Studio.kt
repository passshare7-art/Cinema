package com.dctcinema.nativeapp

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

data class Journal(
    val owner: String, val visits: List<Visit> = emptyList(), val settings: List<Preference> = emptyList(),
    val memories: List<Memory> = emptyList()
) {
    val shown = visits.filter { it.visible }.sortedWith(compareByDescending<Visit> { it.date }.thenByDescending { it.id })
    fun get(kind: String, key: String) = settings.firstOrNull { it.kind == kind && it.key == key }?.value
}

@OptIn(ExperimentalCoroutinesApi::class)
class Studio(application: Application) : AndroidViewModel(application) {
    val app = application as CinemaApplication
    val accounts = app.accounts
    val db = app.db
    private val dao = db.diary()
    val journal = accounts.owner.flatMapLatest { owner ->
        combine(dao.watch(owner), dao.settings(owner),dao.memories(owner)) { movies, settings, memories ->
            Journal(owner,movies,settings,memories)
        }.onStart { emit(Journal(owner)) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Journal(accounts.owner.value))

    fun media(owner: String) = Media(File(app.filesDir,"media/$owner"))
    fun notify(message: String) = Toast.makeText(app,message,Toast.LENGTH_LONG).show()
    fun task(success: String = "", done: () -> Unit = {}, job: suspend () -> Unit) {
        val owner = accounts.owner.value
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { job() }
                if (accounts.owner.value == owner) {
                    if (success.isNotEmpty()) notify(success)
                    done()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                notify(when(e) {
                    is ApiError -> e.message ?: "Service unavailable"
                    is IllegalStateException -> "Could not save safely. Check the latest version and retry."
                    else -> "Could not complete this action. Check the details and retry."
                })
            }
        }
    }
    suspend fun save(old: Visit?, next: Visit, allowRepeat: Boolean = false) {
        check(next.owner == accounts.owner.value)
        if (old == null) dao.addScreening(next,allowRepeat) else dao.commit(old,next)
        SyncWorker.enqueue(app,next.owner)
    }
    fun change(visit: Visit, block: JSONObject.() -> Unit) = task {
        save(visit,visit.edited(block))
    }
    fun delete(visit: Visit) = task("Screening removed") {
        save(visit,visit.copy(state=if (visit.owner == GUEST) DELETED else DELETING,revision=visit.revision+1))
    }
    fun prefer(owner: String, kind: String, key: String, value: String) = task {
        check(accounts.owner.value == owner)
        dao.save(Preference(owner,kind,key,value))
    }
    fun demo() = task("Sample screenings added") {
        check(accounts.owner.value == GUEST)
        db.withTransaction {
            listOf(
                listOf("Dune: Part Two","PVR IMAX","IMAX","Sci-Fi","/1pdfLvkbY9ohJlCjQH2CZjjYVvJ.jpg"),
                listOf("Interstellar","Cinépolis VIP","Premium","Sci-Fi","/gEU2QniE6E77NI6lCU6MxlNBvIx.jpg"),
                listOf("La La Land","INOX Luxe","Dolby","Drama","/uDO8zWDhfWwoFdKS4fzkUJt0Rf0.jpg")
            ).forEachIndexed { i, row ->
                val id = 900000000001L + i
                if (dao.get(GUEST,id) == null) {
                    val json = JSONObject().put("id",id).put("date",LocalDate.now().withDayOfMonth(1).plusDays(i.toLong().coerceAtMost(LocalDate.now().dayOfMonth-1L)).toString())
                        .put("title",row[0]).put("cin",row[1]).put("fmt",row[2]).put("g",row[3])
                        .put("img","https://image.tmdb.org/t/p/w342"+row[4])
                        .put("price",430-i*65).put("disc",120-i*20).put("rating",5.0-0.5*i)
                        .put("masterpiece",i==0).put("sample",true)
                    dao.insert(Visit(GUEST,id,json.toString()))
                }
            }
        }
    }
}
