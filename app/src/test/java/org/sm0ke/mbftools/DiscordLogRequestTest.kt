package org.sm0ke.mbftools

import kotlin.test.*
import org.json.JSONObject

class DiscordLogRequestTest {
    private val token = "abcd".repeat(8)
    private val plan = JSONObject("""{"steps":[{"action":"diagnostic"}]}""")
    private fun response(state: String) = JSONObject().put("state",state).put("destination","SmokeServer / #help")

    @Test fun openingDoesNotSendAndApprovalSendsOnlyOnce() {
        var uploads = 0
        val sent = mutableListOf<String>()
        val request = DiscordLogRequest.review(token, true, plan, { response("open") }) { url, code, _ ->
            assertEquals("https://botapi.sm0ke.org/api/discord-logs/$token", url)
            sent.add(code)
        }!!
        assertTrue(sent.isEmpty())
        assertEquals("SmokeServer / #help", request.destination)
        repeat(2) { request.accept { uploads++; "abc12" } }
        assertEquals(listOf("abc12"), sent)
        assertEquals(1, uploads)
    }

    @Test fun retriesReuseTheUploadAndReceipt() {
        val attempts = mutableListOf<Pair<String,String>>()
        val request = DiscordLogRequest.review(token,true,plan,{ response("open") }) { _,code,key ->
            attempts.add(code to key)
            if (attempts.size == 1) error("Lost response")
        }!!
        assertFails { request.accept { "abc12" } }
        request.accept { error("Second upload") }
        assertEquals(attempts.first(),attempts.last())
        assertEquals(2, attempts.size)
    }

    @Test fun onlyBoundSingleStaffDiagnosticsQualify() {
        assertNull(DiscordLogRequest.review(token,false,plan,{ error("unexpected lookup") }))
        assertNull(DiscordLogRequest.review(token,true,plan,{ response("manual") }))
        for (op in listOf("screenshot", "video", "log", "launch")) {
            val other = JSONObject("""{"steps":[{"action":"$op"}]}""")
            assertNull(DiscordLogRequest.review(token,true,other,{ error("unexpected lookup") }))
        }
        assertFailsWith<IllegalArgumentException> { DiscordLogRequest.review("$token?",true,plan,{ error("unexpected lookup") }) }
        for (state in listOf("pending","sent","open")) {
            val request = DiscordLogRequest.review(token,true,plan,{ response(state) }) { _,_,_ -> fail("Unexpected send") }!!
            var uploads = 0
            assertFailsWith<IllegalStateException> { request.accept { uploads++; "bad link" } }
            assertEquals(if (state == "open") 1 else 0, uploads)
        }
    }
}
