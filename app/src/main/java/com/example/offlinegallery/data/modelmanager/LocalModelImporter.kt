package com.example.offlinegallery.data.modelmanager

import android.content.Context
import android.net.Uri
import com.example.offlinegallery.ml.embedding.BertWordPieceTokenizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Imports user-selected local model files without network access. */
@Singleton
class LocalModelImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val storage: ModelStorageManager
) {
    private val lock = Mutex()

    suspend fun import(id: String, uri: Uri) = withContext(Dispatchers.IO) {
        lock.withLock {
            val spec = ModelManifest.artifacts.first { it.id == id }
            val temp = storage.getPartFile(spec)
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file")
                input.use { source ->
                    temp.outputStream().use { target ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            target.write(buffer, 0, count)
                        }
                    }
                }
                val digest = Sha256Verifier.verifyFile(temp, spec.expectedSha256, null)
                    ?: error("Model checksum does not match")
                if (spec.id == "bge_small_tokenizer") {
                    require(temp.length() <= 10L * 1024 * 1024) { "Tokenizer is too large" }
                    BertWordPieceTokenizer.fromFile(temp)
                }
                storage.markArtifactVerified(spec, digest)
            } finally {
                temp.delete()
                storage.refreshSnapshot()
            }
        }
    }
}
