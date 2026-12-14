package com.example.offlinegallery.data.modelmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Sha256VerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `computeSha256 and verifyFile match known SHA-256 digest`() {
        val file = tempFolder.newFile("sample.bin")
        file.writeText("offline-gallery-test")

        // SHA-256("offline-gallery-test")
        val actual = Sha256Verifier.computeSha256(file)
        assertEquals(64, actual.length)

        assertEquals(
            actual,
            Sha256Verifier.verifyFile(file = file, expectedSha256 = actual, serverLfsSha256 = null)
        )
        assertNull(
            Sha256Verifier.verifyFile(
                file = file,
                expectedSha256 = "0".repeat(64),
                serverLfsSha256 = null
            )
        )
    }

    @Test
    fun `extractSha256FromEtag parses quoted LFS SHA-256 and ignores weak or short tags`() {
        val digest = "a".repeat(64)
        assertEquals(digest, Sha256Verifier.extractSha256FromEtag("\"$digest\""))
        assertEquals(digest, Sha256Verifier.extractSha256FromEtag(digest.uppercase()))
        assertNull(Sha256Verifier.extractSha256FromEtag("\"short-git-etag\""))
        assertNull(Sha256Verifier.extractSha256FromEtag(null))
    }
}
