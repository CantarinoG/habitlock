package com.habitlock.core

import com.habitlock.core.ai.*
import com.habitlock.core.model.*
import com.habitlock.core.net.*
import com.habitlock.core.sync.*
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.LocalDate
import kotlin.test.*

private val day = LocalDate.parse("2026-12-23")

class FakeHttp(private val reply: (method: String, url: String, body: String) -> HttpResponse) : HttpTransport {
    data class Call(val method: String, val url: String, val headers: Map<String, String>, val body: String)
    val calls = mutableListOf<Call>()
    override suspend fun get(url: String, headers: Map<String, String>) = run("GET", url, headers, "")
    override suspend fun post(url: String, headers: Map<String, String>, body: String) = run("POST", url, headers, body)
    private fun run(m: String, u: String, h: Map<String, String>, b: String): HttpResponse { calls += Call(m, u, h, b); return reply(m, u, b) }
}

class MergeTest {
    private fun e(status: Status, at: Long, auto: Boolean = false) = Entry.of("h", day, status, at, auto)

    @Test fun `latest edit wins`() {
        assertEquals(Status.Done, mergeEntry(e(Status.Failed, 1), e(Status.Done, 2)).status)
        assertEquals(Status.Failed, mergeEntry(e(Status.Failed, 3), e(Status.Done, 2)).status)
    }

    @Test fun `an automatic failure never beats something the user did`() {
        val done = e(Status.Done, 10); val auto = e(Status.Failed, 20, auto = true)
        assertEquals(done, mergeEntry(done, auto))
        assertEquals(done, mergeEntry(auto, done))
        assertEquals(auto, mergeEntry(e(Status.Open, 5), auto))
        assertEquals(Status.Open, mergeEntry(auto, e(Status.Open, 30)).status)
    }
}

class SyncEngineTest {
    private class Store(var rows: MutableMap<String, Entry> = mutableMapOf(), val dirty: MutableSet<String> = mutableSetOf()) : SyncStore {
        var saved: String? = null
        override suspend fun pending() = Changes(entries = rows.values.filter { it.id in dirty })
        override suspend fun merge(remote: Changes) = remote.entries.forEach { r ->
            val w = mergeEntry(rows[r.id], r); rows[r.id] = w; if (w == r) dirty -= r.id else dirty += r.id
        }
        override suspend fun markSent(sent: Changes) = sent.entries.forEach { if (rows[it.id] == it) dirty -= it.id }
        override suspend fun cursor() = saved
        override suspend fun setCursor(cursor: String) { saved = cursor }
    }

    private class Server : SyncRemote {
        val rows = mutableMapOf<String, Entry>()
        var beforePush: () -> Unit = {}
        override suspend fun pull(cursor: String?) = Changes(entries = rows.values.toList()) to "c"
        override suspend fun push(changes: Changes) { beforePush(); changes.entries.forEach { rows[it.id] = mergeEntry(rows[it.id], it) } }
    }

    @Test fun `two phones agree, and a completed habit survives the other phone's automatic failure`() = runTest {
        val server = Server()
        val done = Entry.of("h", day, Status.Done, 10); val auto = Entry.of("h", day, Status.Failed, 20, auto = true)
        val a = Store(mutableMapOf(done.id to done), mutableSetOf(done.id)); val b = Store(mutableMapOf(auto.id to auto), mutableSetOf(auto.id))
        SyncEngine(b, server).sync(); SyncEngine(a, server).sync(); SyncEngine(b, server).sync()
        assertEquals(done, a.rows[done.id]); assertEquals(done, b.rows[done.id]); assertEquals(done, server.rows[done.id])
        assertTrue(a.dirty.isEmpty() && b.dirty.isEmpty())
    }

    @Test fun `an edit made during upload is uploaded too`() = runTest {
        val server = Server(); val first = Entry.of("h", day, Status.Done, 10); val second = Entry.of("h", day, Status.Failed, 11)
        val store = Store(mutableMapOf(first.id to first), mutableSetOf(first.id))
        server.beforePush = { store.rows[first.id] = second }
        SyncEngine(store, server).sync()
        assertEquals(second, server.rows[first.id]); assertTrue(store.dirty.isEmpty())
    }
}

class SupabaseTest {
    private fun auth(status: Int, body: String) = SupabaseAuth(FakeHttp { _, _, _ -> HttpResponse(status, body) }, "https://x", "k") { 1000 }
    private suspend fun kind(block: suspend () -> Unit) = assertFailsWith<SupabaseException> { block() }.kind

    @Test fun `signs in and reports each failure`() = runTest {
        val ok = """{"access_token":"a","refresh_token":"r","expires_in":3600,"user":{"id":"u","email":"me@example.com"}}"""
        assertEquals(Session("u", "me@example.com", "a", "r", 3_601_000), auth(200, ok).signIn("me@example.com", "pw"))
        assertEquals(SupabaseException.Kind.ConfirmationRequired, kind { auth(200, """{"id":"u","email":"e"}""").signUp("e", "p") })
        assertEquals(SupabaseException.Kind.WrongCredentials, kind { auth(400, """{"code":400,"error_code":"invalid_credentials","msg":"x"}""").signIn("e", "p") })
        assertEquals(SupabaseException.Kind.EmailTaken, kind { auth(422, """{"error_code":"user_already_exists"}""").signUp("e", "p") })
        assertEquals(SupabaseException.Kind.SignedOut, kind { auth(400, """{"error_code":"refresh_token_not_found"}""").refresh(Session("u", "e", "a", "r", 0)) })
        assertEquals(SupabaseException.Kind.Network, kind { SupabaseAuth(FakeHttp { _, _, _ -> throw IOException() }, "x", "k").signIn("e", "p") })
    }

    @Test fun `pulls every page and overlaps the cursor`() = runTest {
        fun row(i: Int) = """{"user_id":"u","id":"h$i:2026-12-23","habit_id":"h$i","date":"2026-12-23","status":"done","auto":false,"note":null,"updated_at":$i,"synced_at":"2026-12-23T10:00:00.${"%06d".format(i)}+00:00"}"""
        val http = FakeHttp { _, url, _ ->
            val offset = Regex("offset=(\\d+)").find(url)!!.groupValues[1].toInt()
            HttpResponse(200, if ("/entries" !in url) "[]" else (offset until minOf(offset + 500, 501)).joinToString(",", "[", "]") { row(it) })
        }
        val (changes, cursor) = SupabaseRemote(http, "https://x", "k") { "token" }.pull("2026-12-23T09:00:00+00:00")
        assertEquals(501, changes.entries.size)
        assertEquals("2026-12-23T10:00:00.000500+00:00", cursor)
        assertTrue(http.calls.all { "synced_at=gte.2026-12-23T08%3A58Z" in it.url && it.headers["Authorization"] == "Bearer token" })
    }

    @Test fun `pushes column names the database knows`() = runTest {
        val http = FakeHttp { _, _, _ -> HttpResponse(201, "") }
        val habit = Habit("h", "T", categoryId = "c", startDate = "2026-12-23", time = 60, activeFrom = 1, updatedAt = 2)
        SupabaseRemote(http, "https://x", "k") { "t" }.push(Changes(habits = listOf(habit)))
        val call = http.calls.single()
        assertTrue("on_conflict=user_id,id" in call.url)
        for (key in listOf("category_id", "subcategory_id", "start_date", "remind_at", "every_minutes", "fail_at", "active_from", "open_app", "deleted", "updated_at")) {
            assertTrue("\"$key\":" in call.body, key)
        }
        assertTrue("\"reminder\":\"notify\"" in call.body)
    }
}

class PhotoJudgeTest {
    private suspend fun verdict(config: GeminiConfig? = GeminiConfig("k", "m"), reply: () -> HttpResponse) =
        PhotoJudge(GeminiClient(FakeHttp { _, _, _ -> reply() })) { config }.judge("Water", "Empty bottle", byteArrayOf(1))
    private fun answer(json: String) = HttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":${kotlinx.serialization.json.JsonPrimitive(json)}}]}}]}""")

    @Test fun `maps answers and failures`() = runTest {
        assertEquals(Verdict.Accepted("Empty."), verdict { answer("""{"passed":true,"feedback":"Empty."}""") })
        assertEquals(Verdict.Rejected("Half full."), verdict { answer("""{"passed":false,"feedback":"Half full."}""") })
        assertEquals(Verdict.Unavailable(Verdict.Reason.NoKey), verdict(null) { error("no call") })
        assertEquals(Verdict.Unavailable(Verdict.Reason.Offline), verdict { throw IOException("x") })
        assertEquals(Verdict.Unavailable(Verdict.Reason.RateLimited), verdict { HttpResponse(429, "") })
        assertEquals(Verdict.Unavailable(Verdict.Reason.BadKey), verdict { HttpResponse(400, "API key not valid") })
        assertEquals(Verdict.Unavailable(Verdict.Reason.Other), verdict { answer("nonsense") })
    }

    private val models = listOf("gemini-3.6-flash", "gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-4-carbon", "gemini-3.1-flash-image", "gemini-3.8-flash-tts", "gemini-flash-latest")

    @Test fun `falls back only to plain flash models, newest first`() {
        val all = models.map { GeminiModel(it, it) }
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.6-flash"), fallbackModels(all, "gemini-flash-latest"))
        assertEquals(listOf("gemini-3.6-flash", "gemini-3.5-flash-lite"), fallbackModels(all, "gemini-3.8-flash"))
    }

    /** What the judge says, and the models it asked, when each model replies as given. */
    private suspend fun asked(reply: (String) -> HttpResponse): Pair<Verdict, List<String>> {
        val list = models.joinToString(",") { """{"name":"models/$it","supportedGenerationMethods":["generateContent"]}""" }
        fun model(url: String) = url.substringAfter("/models/").substringBefore(':')
        val http = FakeHttp { method, url, _ -> if (method == "GET") HttpResponse(200, """{"models":[$list]}""") else reply(model(url)) }
        val verdict = PhotoJudge(GeminiClient(http)) { GeminiConfig("k", "gemini-flash-latest") }.judge("Water", "Empty bottle", byteArrayOf(1))
        return verdict to http.calls.filter { it.method == "POST" }.map { model(it.url) }
    }

    @Test fun `asks other models when the chosen one gives no answer`() = runTest {
        val yes = answer("""{"passed":true,"feedback":"Empty."}""")
        for (failure in listOf(HttpResponse(429, ""), HttpResponse(503, ""), HttpResponse(404, ""), answer("nonsense"))) {
            val (verdict, asked) = asked { if (it == "gemini-3.5-flash-lite") yes else failure }
            assertEquals(Verdict.Accepted("Empty."), verdict)
            assertEquals(listOf("gemini-flash-latest", "gemini-3.8-flash", "gemini-3.5-flash-lite"), asked)
        }
        val (none, all) = asked { HttpResponse(429, "") }
        assertEquals(Verdict.Unavailable(Verdict.Reason.RateLimited), none)
        assertEquals(4, all.size)
    }

    @Test fun `a rejection, a bad key or no connection is not taken elsewhere`() = runTest {
        assertEquals(1, asked { answer("""{"passed":false,"feedback":"Full."}""") }.second.size)
        assertEquals(1, asked { HttpResponse(403, "") }.second.size)
        assertEquals(1, asked { throw IOException("x") }.second.size)
    }
}
