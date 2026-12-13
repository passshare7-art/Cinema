package com.dctcinema.nativeapp

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackendTest {
    private val owner="00000000-0000-4000-8000-000000000003"
    private val movie="""{"id":42,"user_id":"$owner","data":{"id":42,"title":"Synthetic","future":true},"updated_at":"version-2"}"""
    private fun mock(test: (MockWebServer,Supabase)->Unit) {
        MockWebServer().use { server ->
            server.start()
            val rest=Rest(server.url("/").toString().removeSuffix("/"),"publishable-test") {"test-token"}
            test(server,Supabase(owner,rest))
        }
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
