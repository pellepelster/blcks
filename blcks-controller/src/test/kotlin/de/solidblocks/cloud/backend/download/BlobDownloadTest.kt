package de.solidblocks.cloud.backend.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders

class BlobDownloadTest {
    private fun contentDisposition(filename: String): String =
        blobDownload(filename, 3, null, { "abc".byteInputStream() }, { _, _ -> null })!!
            .headers
            .getFirst(HttpHeaders.CONTENT_DISPOSITION)!!

    @Test
    fun `a plain filename is offered as an attachment`() {
        val header = ContentDisposition.parse(contentDisposition("takeout.zip"))

        header.isAttachment shouldBe true
        header.filename shouldBe "takeout.zip"
    }

    @Test
    fun `quotes and semicolons in the filename cannot add parameters`() {
        val filename = "a.txt\"; filename*=UTF-8''evil.exe"
        val raw = contentDisposition(filename)

        // `"` and `;` are encoded in both parameters, so neither ends the value early
        raw shouldBe
            "attachment; filename=\"=?UTF-8?Q?a.txt=22;_filename*=3DUTF-8''evil.exe?=\"; " +
            "filename*=UTF-8''a.txt%22%3B%20filename%2A%3DUTF-8%27%27evil.exe"
        ContentDisposition.parse(raw).filename shouldBe filename
    }

    @Test
    fun `a non ascii filename survives the round trip`() {
        ContentDisposition.parse(contentDisposition("größe.zip")).filename shouldBe "größe.zip"
    }
}
