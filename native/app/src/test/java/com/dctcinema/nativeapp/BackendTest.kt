package com.dctcinema.nativeapp

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackendTest {
    private val owner="00000000-0000-4000-8000-000000000003"
    private val movie="""{"id":42,"user_id":"$owner","data":{"id":42,"title":"Synthetic","date":"2026-12-11","future":true},"updated_at":"version-2"}"""
    private fun mock(test: (MockWebServer,Supabase)->Unit) {
        MockWebServer().use { server ->
            server.start()
            val rest=Rest(server.url("/").toString().removeSuffix("/"),"publishable-test") {"test-token"}
            test(server,Supabase(owner,rest))
        }
    }
    @Test fun testAuthRequestsStayOnMockServer() = mock { server,_ ->
        val auth = TestProjectAuth(Rest(server.url("/").toString().removeSuffix("/"),"test-only"))
        val email = "cinema@example.invalid"
        repeat(5) { server.enqueue(MockResponse().setBody("{}")) }
        auth.signup("Sample", email, "synthetic")
        auth.password(" $email ", "synthetic")
        auth.refresh("fixture-token")
        auth.email(email, false)
        auth.email(email, true)
        for (path in listOf("signup","token?grant_type=password","token?grant_type=refresh_token","recover","resend")) {
            val req = server.takeRequest()
            assertEquals("/auth/v1/$path", req.path)
            assertEquals("POST", req.method)
            assertNull(req.getHeader("Authorization"))
            val body = JSONObject(req.body.readUtf8())
            if (path.endsWith("refresh_token")) {
                assertEquals("fixture-token",body.getString("refresh_token"))
            } else assertEquals(email,body.getString("email"))
            if (path=="resend") assertEquals("signup",body.getString("type"))
            if (path=="signup") assertEquals("Sample",body.getJSONObject("data").getString("display_name"))
        }
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(401,assertThrows(ApiError::class.java) { auth.password(email,"synthetic") }.status)
    }
    @Test fun paginatedAndScoped() = mock { server,api ->
        server.enqueue(MockResponse().setBody("[$movie]"))
        server.enqueue(MockResponse().setBody("[]"))
        assertEquals(42L,api.movies().single().id)
        val first=server.takeRequest()
        assertEquals("Bearer test-token",first.getHeader("Authorization"))
        assertEquals("eq.$owner",first.requestUrl!!.queryParameter("user_id"))
        assertEquals("gt.42",server.takeRequest().requestUrl!!.queryParameter("id"))
    }
    @Test fun rejectWrongOwnerAndInconsistentMovieId() = mock { server,api ->
        val wrong = JSONObject(movie).put("user_id","different")
        val swapped = JSONObject(movie).put("id",43)
        for (bad in listOf(wrong,swapped)) {
            server.enqueue(MockResponse().setBody("[$bad]"))
            server.enqueue(MockResponse().setBody("[]"))
            assertThrows(IllegalArgumentException::class.java) {api.movies()}
        }
        server.enqueue(MockResponse().setBody("""[{"user_id":"different","movie_id":42}]"""))
        server.enqueue(MockResponse().setBody("[]"))
        assertThrows(IllegalArgumentException::class.java) {api.deleted()}
    }
    @Test fun stalePatchNeverOverwrites() = mock { server,api ->
        server.enqueue(MockResponse().setBody("[]"))
        val item=Visit(owner,42,JSONObject(movie).getJSONObject("data").toString(),base="version-1")
        assertNull(api.change(item))
        val request=server.takeRequest()
        assertEquals("PATCH",request.method)
        assertEquals("eq.version-1",request.requestUrl!!.queryParameter("updated_at"))
        assertEquals("eq.42",request.requestUrl!!.queryParameter("id"))
        assertTrue(JSONObject(request.body.readUtf8()).getJSONObject("data").getBoolean("future"))
    }
    @Test fun insertCollisionsDoNotUpsert() = mock { server,api ->
        server.enqueue(MockResponse().setResponseCode(409))
        assertThrows(ApiError::class.java) { api.change(Visit(owner,42,"{}")) }
        val request=server.takeRequest()
        assertEquals("POST",request.method)
        assertFalse(request.getHeader("Prefer")!!.contains("merge-duplicates"))
        assertEquals(owner,JSONObject(request.body.readUtf8()).getString("user_id"))
    }
    @Test fun deletesUseOnlyOwnerRpc() = mock {server,api ->
        server.enqueue(MockResponse().setBody("1"))
        api.delete(42)
        val request=server.takeRequest()
        assertEquals("/rest/v1/rpc/dct_delete_movies",request.path)
        assertEquals(42L,JSONObject(request.body.readUtf8()).getJSONArray("p_ids").getLong(0))
    }
    @Test fun movieEndpointsStayOnTestServer() = mock {server,api->
        repeat(3) {server.enqueue(MockResponse().setBody("""{"results":[]}"""))}
        api.search("Example")
        api.releases("2026-01-01","2026-02-01",1)
        api.artwork(7)
        for (name in listOf("tmdb-search","tmdb-calendar","tmdb-profile-artwork"))
            assertEquals("/functions/v1/$name",server.takeRequest().path)
    }
}
