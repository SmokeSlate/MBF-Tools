package org.sm0ke.mbftools

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory
import kotlin.test.*

class ChatLinksTest {
    private val base = "https://chat.mbf.tools/"

    @Test fun shareDialogUsesCurrentSupportSites() {
        val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
        val message = XPathFactory.newInstance().newXPath()
            .evaluate("/resources/string[@name='share_logs_message']", strings)
        assertContains(message, "https://logs.mbf.tools/%1\$s")
        assertContains(message, base)
        assertContains(message, "!s %1\$s")
    }

    @Test fun versionLabelIsSafeToInsertInChat() {
        assertEquals("document.documentElement.dataset.mbfVersion='3.6.3-studio';",
            ChatLinks.versionScript("3.6.3-studio"))
        for (version in listOf(null,"","3.6.3';alert(1);'","3.6.3\n")) {
            assertEquals("", ChatLinks.versionScript(version))
        }
    }

    @Test fun approvedCodeOnly() {
        assertEquals(base + "?embed=1", ChatLinks.start(base, null))
        assertEquals(base + "?embed=1&log=a3x9f", ChatLinks.start(base, "a3x9f"))
        assertEquals(base + "?embed=1", ChatLinks.start(base, "a3x9f&send=1"))
    }

    @Test fun embeddedSiteOnly() {
        assertTrue(ChatLinks.isChat(base + "?embed=1"))
        for (url in listOf("http://chat.mbf.tools/", "https://staff.mbf.tools/", base+"api/",
                "https://chat.mbf.tools@other.test/", "https://chat.mbf.tools.test/", "file:///")) {
            assertFalse(ChatLinks.isChat(url))
        }
    }

    @Test fun onlyPlanIdentifiersPassToReview() {
        val token = "abcd0123".repeat(4)
        val link = "mbftools://plan/" + token
        assertEquals(token, ChatLinks.planToken(link))
        assertNull(ChatLinks.planToken(link + "?run=1"))
        assertNull(ChatLinks.planToken("mbftools://plan/open"))
    }
}
