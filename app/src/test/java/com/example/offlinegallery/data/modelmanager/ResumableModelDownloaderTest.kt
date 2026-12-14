package com.example.offlinegallery.data.modelmanager

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class ResumableModelDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var downloader: ResumableModelDownloader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        downloader = ResumableModelDownloader(OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `resumes partial file using HTTP Range header and verifies SHA-256`() = runTest {
        val fullPayload = "0123456789ABCDEF"
        val expectedSha = sha256Hex(fullPayload.toByteArray())
        val partFile = tempFolder.newFile("model.gguf.part")
        partFile.writeText("012345")

        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 6-15/16")
                .setBody("6789ABCDEF")
        )

        val spec = ModelArtifactSpec(
            id = "test",
            group = ModelGroup.VLM_SMOLVLM,
            displayName = "Test Model",
            fileName = "model.gguf",
            downloadUrl = server.url("/model.gguf").toString(),
            approxSizeBytes = 16L,
            expectedSha256 = expectedSha
        )

        val verified = downloader.downloadAndVerify(
            spec = spec,
            partFile = partFile,
            onProgress = { _, _ -> },
            onVerifying = {}
        )

        val recordedRequest = server.takeRequest()
        assertEquals("bytes=6-", recordedRequest.getHeader("Range"))
        assertEquals(fullPayload, partFile.readText())
        assertEquals(expectedSha, verified)
    }

    @Test(expected = ChecksumVerificationException::class)
    fun `throws ChecksumVerificationException when downloaded file does not match SHA-256`() = runTest {
        val partFile = tempFolder.newFile("bad.onnx.part")
        server.enqueue(MockResponse().setResponseCode(200).setBody("corrupted-bytes"))

        val spec = ModelArtifactSpec(
            id = "bad",
            group = ModelGroup.EMBEDDING_BGE_SMALL,
            displayName = "Bad Model",
            fileName = "bad.onnx",
            downloadUrl = server.url("/bad.onnx").toString(),
            approxSizeBytes = 15L,
            expectedSha256 = "f".repeat(64)
        )

        downloader.downloadAndVerify(
            spec = spec,
            partFile = partFile,
            onProgress = { _, _ -> },
            onVerifying = {}
        )
    }

    @Test
    fun `recovers from 416 Range Not Satisfiable by restarting from byte 0`() = runTest {
        val fullPayload = "fresh-download-data"
        val expectedSha = sha256Hex(fullPayload.toByteArray())
        val partFile = tempFolder.newFile("retry.onnx.part")
        partFile.writeText("stale-oversized-content-beyond-remote-eof")

        server.enqueue(MockResponse().setResponseCode(416))
        server.enqueue(MockResponse().setResponseCode(200).setBody(fullPayload))

        val spec = ModelArtifactSpec(
            id = "retry",
            group = ModelGroup.EMBEDDING_BGE_SMALL,
            displayName = "Retry Model",
            fileName = "retry.onnx",
            downloadUrl = server.url("/retry.onnx").toString(),
            approxSizeBytes = fullPayload.length.toLong(),
            expectedSha256 = expectedSha
        )

        val verified = downloader.downloadAndVerify(
            spec = spec,
            partFile = partFile,
            onProgress = { _, _ -> },
            onVerifying = {}
        )

        assertEquals(2, server.requestCount)
        assertEquals(fullPayload, partFile.readText())
        assertEquals(expectedSha, verified)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
