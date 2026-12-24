package com.example

import com.example.data.remote.UniversalVideoDownloader
import com.example.data.remote.UniversalVideoDownloader.Companion.TelegramLinkInfo
import com.example.data.remote.VideoPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramDownloaderParserTest {

    @Test
    fun detectPlatform_recognizesTelegramVariantsOnly() {
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("https://t.me/movie_recap/42"))
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("https://t.me/s/movie_recap/42"))
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("https://telegram.me/movie_recap/42"))
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("https://telegram.dog/movie_recap/42"))
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("t.me/movie_recap/42"))
        assertEquals(VideoPlatform.TELEGRAM, UniversalVideoDownloader.detectPlatform("Check this out: t.me/movie_recap/42!"))
        assertEquals(VideoPlatform.UNIVERSAL, UniversalVideoDownloader.detectPlatform("https://example-t.me/video"))
    }

    @Test
    fun extractUrl_normalizesBareTelegramLinksAndTrimsPunctuation() {
        assertEquals(
            "https://t.me/my_channel/123",
            UniversalVideoDownloader.extractUrl("t.me/my_channel/123။"),
        )
        assertEquals(
            "https://t.me/s/my_channel/456?single",
            UniversalVideoDownloader.extractUrl("link: https://t.me/s/my_channel/456?single)"),
        )
    }

    @Test
    fun parseTelegramLink_handlesPublicAndRejectsPrivateOrIncomplete() {
        val publicPost = UniversalVideoDownloader.parseTelegramLink("https://t.me/s/recap_hub/99?single")
        assertTrue(publicPost is TelegramLinkInfo.PublicPost)
        publicPost as TelegramLinkInfo.PublicPost
        assertEquals("recap_hub", publicPost.channel)
        assertEquals("99", publicPost.postId)
        assertEquals("https://t.me/recap_hub/99?single", publicPost.canonicalUrl)
        assertEquals("https://t.me/recap_hub/99?embed=1&mode=tme&single=1", publicPost.embedUrl)
        assertEquals("https://t.me/s/recap_hub/99", publicPost.previewPageUrl)
        assertTrue(publicPost.singleOnly)

        assertTrue(UniversalVideoDownloader.parseTelegramLink("https://t.me/c/1234567890/55") is TelegramLinkInfo.PrivateOrUnsupported)
        assertTrue(UniversalVideoDownloader.parseTelegramLink("https://t.me/+AbCdEfGhIjK") is TelegramLinkInfo.PrivateOrUnsupported)
        assertTrue(UniversalVideoDownloader.parseTelegramLink("https://t.me/joinchat/AbCdEf") is TelegramLinkInfo.PrivateOrUnsupported)
        assertTrue(UniversalVideoDownloader.parseTelegramLink("https://t.me/recap_hub") is TelegramLinkInfo.PrivateOrUnsupported)
    }

    @Test
    fun parseTelegramEmbedHtml_extractsSingleVideoAndMetadata() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Movie Hub" />
                <meta property="og:image" content="https://cdn4.telesco.pe/file/thumb.jpg" />
              </head>
              <body>
                <div class="tgme_widget_message_author">
                  <a class="tgme_widget_message_author_name"><span dir="auto">Movie Hub</span></a>
                </div>
                <i class="tgme_widget_message_video_thumb" style="background-image:url('https://cdn4.telesco.pe/file/cover.jpg')"></i>
                <video src="https://cdn4.telesco.pe/file/video123.mp4?token=abc&amp;exp=999" class="tgme_widget_message_video"></video>
                <time class="message_video_duration">02:15</time>
                <div class="tgme_widget_message_text" dir="auto">Ep 1 &amp; 2 Recap<br/>More details</div>
              </body>
            </html>
        """.trimIndent()

        val result = UniversalVideoDownloader.parseTelegramEmbedHtml(
            html = html,
            channel = "movie_hub",
            postId = "77",
            canonicalUrl = "https://t.me/movie_hub/77",
        )
        val info = result.info
        assertNotNull(info)
        info!!
        assertEquals("tg_movie_hub_77", info.bvid)
        assertEquals("Telegram", info.platformLabel)
        assertEquals("Movie Hub - Ep 1 & 2 Recap", info.title)
        assertEquals("https://cdn4.telesco.pe/file/cover.jpg", info.coverUrl)
        assertEquals(135, info.durationSec)
        assertEquals(1, info.pages.size)
        assertEquals("https://cdn4.telesco.pe/file/video123.mp4?token=abc&exp=999", info.pages[0].directUrl)
    }

    @Test
    fun parseTelegramEmbedHtml_handlesAlbumAndTooBigHint() {
        val albumHtml = """
            <video src="https://cdn4.telesco.pe/file/part1.mp4"></video>
            <time class="message_video_duration">01:05</time>
            <video src="https://cdn4.telesco.pe/file/part2.mp4"></video>
            <time class="message_video_duration">1:02:03</time>
        """.trimIndent()
        val album = UniversalVideoDownloader.parseTelegramEmbedHtml(
            albumHtml, "chan", "10", "https://t.me/chan/10"
        ).info!!
        assertEquals(2, album.pages.size)
        assertEquals(65, album.pages[0].durationSec)
        assertEquals(3723, album.pages[1].durationSec)

        val tooBigHtml = """<div class="tgme_widget_message_video_player">Media is too big, open in Telegram</div>"""
        val tooBigResult = UniversalVideoDownloader.parseTelegramEmbedHtml(
            tooBigHtml, "chan", "11", "https://t.me/chan/11"
        )
        assertNull(tooBigResult.info)
        assertNotNull(tooBigResult.errorHint)
    }

    @Test
    fun sliceTelegramPostBlock_isolatesTargetPost() {
        val html = """
            <div data-post="chan/10"><video src="https://cdn4.telesco.pe/file/wrong.mp4"></video></div>
            <div data-post="chan/11"><video src="https://cdn4.telesco.pe/file/right.mp4"></video></div>
            <div data-post="chan/12"><video src="https://cdn4.telesco.pe/file/other.mp4"></video></div>
        """.trimIndent()
        val sliced = UniversalVideoDownloader.sliceTelegramPostBlock(html, "chan", "11")
        assertNotNull(sliced)
        val parsed = UniversalVideoDownloader.parseTelegramEmbedHtml(
            sliced!!, "chan", "11", "https://t.me/chan/11"
        ).info!!
        assertEquals(1, parsed.pages.size)
        assertEquals("https://cdn4.telesco.pe/file/right.mp4", parsed.pages[0].directUrl)
    }
}
