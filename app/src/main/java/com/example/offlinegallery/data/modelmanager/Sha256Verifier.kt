package com.example.offlinegallery.data.modelmanager

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Streaming SHA-256 helper used to verify downloaded AI model artifacts without loading them into RAM. */
object Sha256Verifier {

    private const val BUFFER_SIZE = 64 * 1024
    private val HEX_64_REGEX = Regex("^[a-fA-F0-9]{64}$")

    /** Computes the lowercase hex SHA-256 digest of [file]. */
    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { byte ->
            "%02x".format(byte)
        }
    }

    /** Extracts a 64-hex-character SHA-256 digest from an HTTP ETag / X-Linked-ETag header if present. */
    fun extractSha256FromEtag(rawHeader: String?): String? {
        if (rawHeader.isNullOrBlank()) return null
        val cleaned = rawHeader.trim().removePrefix("W/").trim('"').lowercase()
        return cleaned.takeIf { HEX_64_REGEX.matches(it) }
    }

    /**
     * Verifies [file] against [expectedSha256] (if pinned) or [serverLfsSha256] (if provided by
     * Hugging Face LFS headers). Returns the verified SHA-256 digest on success, or null on mismatch.
     */
    fun verifyFile(
        file: File,
        expectedSha256: String?,
        serverLfsSha256: String?
    ): String? {
        if (!file.exists() || file.length() <= 0L) return null
        val actual = computeSha256(file)
        val required = expectedSha256?.trim()?.lowercase()
            ?: serverLfsSha256?.trim()?.lowercase()
        return if (required == null || actual == required) actual else null
    }
}
