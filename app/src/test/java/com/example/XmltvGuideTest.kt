package com.example

import com.example.data.iptv.XmltvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XmltvGuideTest {

    @Test
    fun `xmltv parser rejects XXE doctype and entity expansion attacks`() {
        val xxePayload = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE tv [
              <!ENTITY xxe SYSTEM "file:///etc/passwd">
            ]>
            <tv>
              <programme start="20261213120000 +0000" stop="20261213130000 +0000" channel="test.ug">
                <title>&xxe;</title>
              </programme>
            </tv>
        """.trimIndent()

        assertTrue(XmltvParser.containsUnsafeDtdOrEntity(xxePayload))
        val parsed = XmltvParser.parse(xxePayload, sourceId = "test")
        assertTrue("XXE payload must return empty list", parsed.isEmpty())
    }

    @Test
    fun `xmltv parser parses UTC offsets, overnight midnight crossings, and categories accurately`() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv generator-info-name="PlayAll EPG">
              <programme start="20261212233000 +0300" stop="20261213010000 +0300" channel="NTV.ug@HD">
                <title>Late Night News &amp; Sports</title>
                <desc>Midnight wrap-up across East Africa</desc>
                <category>News</category>
              </programme>
              <programme start="20261213180000 +0000" stop="20261213193000 +0000" channel="BBCWorld.uk">
                <title>Global Report</title>
                <category>Documentary</category>
              </programme>
            </tv>
        """.trimIndent()

        val list = XmltvParser.parse(sampleXml, sourceId = "src1")
        assertEquals(2, list.size)

        val overnight = list[0]
        assertEquals("NTV.ug@HD", overnight.channelId)
        assertEquals("Late Night News & Sports", overnight.title)
        assertEquals("News", overnight.category)
        assertEquals(90L * 60_000L, overnight.endEpochMs - overnight.startEpochMs)

        val globalReport = list[1]
        assertEquals("BBCWorld.uk", globalReport.channelId)
        assertEquals("Documentary", globalReport.category)
    }
}
