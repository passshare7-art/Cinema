package com.dctcinema.nativeapp

import android.app.Application
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

private const val alice = "00000000-0000-4000-8000-000000000007"
private fun movie(id: Long, title: String = "Aurora") = JSONObject().put("id",id).put("title",title)
    .put("date","2026-12-02").put("price",89.99).put("disc",10.01)
    .put("extra",JSONObject().put("future",true))

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28],application = Application::class)
class JournalTest {
    private lateinit var db: JournalDb
    private lateinit var media: Media
    private val dao get() = db.diary()

    @Before fun setup() {
        val ctx = RuntimeEnvironment.getApplication()
        db=Room.inMemoryDatabaseBuilder(ctx,JournalDb::class.java).allowMainThreadQueries().build()
        media=Media(File(ctx.cacheDir,"synthetic"))
    }
    @After fun shutdown() { db.close() }

    @Test fun importReplaysPreserveRepeatsAndPhotos() = runBlocking {
        val photo="data:image/jpeg;base64,/9j/2Q=="
        val memories=JSONArray().put(JSONObject().put("id","linked").put("movieId",1)
            .put("photos",JSONArray().put(JSONObject().put("data",photo).put("caption","Friday")))
            .put("collections",JSONArray().put("Family")))
            .put(JSONObject().put("id","standalone").put("story","Test"))
        val keys=JSONObject().put("mt_movies_v3_$alice",JSONArray().put(movie(1)).put(movie(2)).put(movie(3)).toString())
            .put("mt_movies_v2",JSONArray().put(movie(5)))
            .put("mt_movies_v3_guest",JSONArray().put(movie(4)))
            .put("mt_movies_v3_${alice}_seed_deleted","{\"3\":1}")
            .put("dct_memories_scrapbook_v2_$alice",memories.toString())
            .put("dct_spending_goal_v2_${alice}_m_2026-12","500.50")
            .put("dct_profile_avatar_v1_$alice",JSONObject().put("src",photo).toString())
            .put("dct_appearance_v1","amoled")
        val plan=Migration.read(JSONObject().put("app","dct-cinema-local-recovery").put("keys",keys).toString(),alice,media)
        assertEquals(7,Migration.apply(db,plan))
        assertEquals(0,Migration.apply(db,plan))
        assertEquals(setOf(1L,2L),dao.list(alice).filter {it.visible}.map {it.id}.toSet())
        assertEquals(DELETED,dao.get(alice,3)!!.state)
        assertTrue(dao.list(GUEST).isEmpty())
        assertEquals("500.50",dao.preference(alice,"limit","m_2026-12")!!.value)
        assertEquals(photo,JSONObject(dao.preference(alice,"avatar","profile")!!.value).getString("src"))
        val linked=JSONObject(dao.memory(alice,"linked")!!.payload)
        val saved=linked.getJSONArray("photos").getJSONObject(0)
        assertEquals(photo,media.export(saved.getString("file")))
        assertEquals("Friday",saved.getString("caption"))
        assertEquals("Family",linked.getJSONArray("collections").getString(0))
        assertNotNull(dao.memory(alice,"standalone"))
    }

    @Test fun importFromBrowserRecoveryPage() = runBlocking {
        val raw = javaClass.getResource("/recovery.json")!!.readText()
        val plan = Archive.unpack(raw,GUEST,media,"")
        assertEquals(8,Migration.apply(db,plan))
        assertEquals(0,Migration.apply(db,plan))
        assertEquals(setOf(111L,112L),dao.list(GUEST).filter { it.visible }.map { it.id }.toSet())
        assertEquals(DELETED,dao.get(GUEST,113)!!.state)
        assertNull(dao.get(GUEST,123))
        assertEquals("900",dao.preference(GUEST,"limit","m_2026-12")!!.value)
        assertEquals("12000",dao.preference(GUEST,"limit","y_2026")!!.value)
        assertEquals("amoled",dao.preference(GUEST,"theme","appearance")!!.value)
        val avatar=JSONObject(dao.preference(GUEST,"avatar","profile")!!.value).getString("src")
        val story=JSONObject(dao.memory(GUEST,"first")!!.payload)
        assertEquals(111,story.getInt("movieId"))
        assertEquals(0,story.getInt("coverIndex"))
        val photo=story.getJSONArray("photos").getJSONObject(0)
        assertEquals("Cinema",photo.getString("caption"))
        assertEquals(avatar,media.export(photo.getString("file")))
        assertEquals("No screening attached",JSONObject(dao.memory(GUEST,"second")!!.payload).getString("story"))
    }

    @Test fun duplicatesRequireConsentAndDeletedVisitsStayHidden() = runBlocking {
        val a=Visit(GUEST,1,movie(1).put("bookingId","AB-1122").toString())
        val b=Visit(GUEST,2,movie(2,"Different OCR").put("bookingId","ab 1122").toString())
        val c=Visit(GUEST,3,movie(3," AURORA ").put("time","21:10").toString())
        dao.addScreening(a,false)
        assertTrue(runCatching {dao.addScreening(b,false)}.exceptionOrNull() is SimilarScreening)
        assertTrue(runCatching {dao.addScreening(c,false)}.exceptionOrNull() is SimilarScreening)
        dao.addScreening(c,true)
        assertEquals(2,dao.list(GUEST).size)
        dao.commit(a,a.copy(state=DELETED,revision=2))
        assertTrue(runCatching {dao.commit(a,a.edited {put("title","Outdated draft")})}.isFailure)
        assertTrue(runCatching {dao.addScreening(a,true)}.isFailure)
        assertFalse(dao.get(GUEST,1)!!.visible)
        assertTrue(dao.get(GUEST,3)!!.visible)
    }

    @Test fun oldLinkedMemoriesRespectExplicitEmptyScrapbookAndHiddenFilms() {
        val memory=JSONObject().put("id","old").put("mood","Fun").put("highlight","Opening night")
        val films=JSONArray().put(movie(1).put("memories",JSONArray().put(memory)))
        val keys=JSONObject().put("mt_movies_v3_guest",films)
        val doc=JSONObject().put("app","dct-cinema-local-recovery").put("keys",keys)
        fun read() = Migration.read(doc.toString(),GUEST,media).memories
        val recovered=JSONObject(read().single().payload)
        assertEquals("Opening night",recovered.getString("story"))
        assertEquals("Fun",recovered.getJSONArray("moods").getString(0))
        assertEquals(1,recovered.getInt("movieId"))
        keys.put("mt_movies_v3_guest_seed_deleted", JSONObject().put("1",1))
        assertTrue(read().isEmpty())
        keys.remove("mt_movies_v3_guest_seed_deleted")
        keys.put("dct_memories_scrapbook_v2_guest","[]")
        assertTrue(read().isEmpty())
    }

    @Test fun encryptedGuestRoundTrip() = runBlocking {
        val key = "fixture-passphrase"
        val photo = "data:image/jpeg;base64,/9j/2Q=="
        val file = media.put(photo)
        val memory = JSONObject().put("id","m1").put("title","A day out")
            .put("photos",JSONArray().put(JSONObject().put("file",file).put("caption","Test caption")))
        val j=Journal(GUEST,listOf(Visit(GUEST,1,movie(1).toString()),Visit(GUEST,2,"{}",DELETED)),
            listOf(Preference(GUEST,"limit","m_2026-12","80"),Preference(GUEST,"theme","appearance","amoled")),
            listOf(Memory(GUEST,"m1",memory.toString())))
        val packed=Archive.pack(j,media,key)
        assertFalse(packed.contains("Test caption"))
        assertTrue(runCatching { Archive.unpack(packed,alice,media,key) }.isFailure)
        assertTrue(runCatching { Archive.unpack(packed,GUEST,media,"wrong") }.isFailure)
        val restored=Archive.unpack(packed,GUEST,media,key)
        assertEquals(4,Migration.apply(db,restored))
        assertEquals("Aurora",dao.get(GUEST,1)!!.title)
        assertEquals(DELETED,dao.get(GUEST,2)!!.state)
        val pic=JSONObject(dao.memory(GUEST,"m1")!!.payload).getJSONArray("photos").getJSONObject(0)
        assertEquals("Test caption",pic.getString("caption"))
        assertEquals(photo,media.export(pic.getString("file")))
        assertEquals("80",dao.preference(GUEST,"limit","m_2026-12")!!.value)
    }

    @Test fun conflictingImportRollsBack() = runBlocking {
        dao.insert(Visit(GUEST,2,movie(2,"Do not overwrite").toString()))
        val plan=Migration.read(JSONObject().put("app","dct-cinema")
            .put("visits",JSONArray().put(movie(1)).put(movie(2))).toString(),GUEST,media)
        assertTrue(runCatching {Migration.apply(db,plan)}.isFailure)
        assertNull(dao.get(GUEST,1))
        assertFalse(dao.imported(GUEST,plan.digest))
        assertEquals("Do not overwrite",dao.get(GUEST,2)!!.title)
    }

    @Test fun editDuringUploadAndServerDeletion() = runBlocking {
        val before=Visit(alice,10,movie(10).toString())
        dao.insert(before)
        dao.insert(Visit(alice,11,movie(11).toString()))
        val api=object : MovieApi {
            override fun deleted()=setOf(11L)
            override fun movies()=listOf(CloudMovie(11,movie(11).toString(),"x"))
            override fun delete(id: Long)=error("Unexpected delete")
            override fun change(item: Visit): CloudMovie {
                check(item.id==10L)
                runBlocking { dao.commit(before,before.edited {put("title","New edit")}) }
                return CloudMovie(10,item.payload,"ack")
            }
        }
        Synchronizer(db,api,alice).run()
        val pending=dao.get(alice,10)!!
        assertEquals(DIRTY,pending.state)
        assertEquals("ack",pending.base)
        assertEquals("New edit",pending.title)
        assertEquals(DELETED,dao.get(alice,11)!!.state)
        assertTrue(runCatching {dao.commit(before,before.edited {put("title","Stale")})}.isFailure)
    }
}

class MergeTest {
    private val visit=Visit(alice,1,movie(1).toString(),base="a")
    @Test fun tombstonesAlwaysWin() {
        val remote=CloudMovie(1,visit.payload,"b")
        val removed=reconcile(alice,visit,remote,1,true)!!
        assertFalse(removed.visible)
        assertEquals(removed,reconcile(alice,removed,remote,1,false))
        assertEquals(visit,reconcile(alice,visit,null,1,false))
    }
    @Test fun conflictAndIdempotentRetry() {
        val remote=CloudMovie(1,movie(1,"Remote").toString(),"b")
        val conflicted=reconcile(alice,visit,remote,1,false)!!
        assertEquals(CONFLICT,conflicted.state)
        assertEquals(visit.payload,conflicted.payload)
        assertEquals(remote.data,conflicted.remote)
        assertEquals(CLEAN,reconcile(alice,visit,remote.copy(data=visit.payload),1,false)!!.state)
    }
    @Test fun decimalMoneyAndUnknownFieldsSurvive() {
        val edited=visit.edited { put("rating",4.5) }
        assertEquals(10000L,edited.original)
        assertTrue(edited.json.getJSONObject("extra").getBoolean("future"))
        assertThrows(IllegalArgumentException::class.java) {reconcile("different",edited,null,1,false)}
    }
    @Test fun offlineMatchingUsesVisibleTitlesOnce() {
        val repeat = visit.copy(id=2)
        val hidden = visit.copy(id=3,state=DELETED,payload=movie(3,"Aurora Return").toString())
        val sequel = visit.copy(id=4,payload=movie(4,"Aurora: Part II").toString())
        val rows = listOf(hidden,sequel,visit,repeat)
        assertEquals(listOf(1L,4L),localMatches(" AURORA ",rows).map { it.id })
        assertEquals(sequel,localMatches("Aurora Part II",rows).single())
        assertTrue(localMatches(" ",rows).isEmpty())
    }
    @Test fun parseTickets() {
        val result=TicketParser.parse("BookMyShow\nMovie: Aurora\nPVR INOX\nIMAX 3D\n02 Dec 2026\n10:45 PM\nSeats: G12, G13\nBooking ID: ABC1234\nTicket Amount ₹1,250.50\nTotal Paid INR 990.25")
        assertEquals("BookMyShow",result.platform)
        assertEquals("Aurora",result.title)
        assertEquals("2026-12-02",result.date)
        assertEquals("22:45",result.time)
        assertEquals("IMAX",result.format)
        assertEquals("G12, G13",result.seats)
        assertEquals("ABC1234",result.bookingId)
        assertEquals("1250.50",result.original)
        assertEquals("990.25",result.paid)
        assertEquals("",TicketParser.parse("District\n31/02/2026").date)
    }
}
