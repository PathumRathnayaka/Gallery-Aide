package com.example.offlinegallery.domain.usecase

import com.example.offlinegallery.data.local.db.entities.PhotoFtsMatch
import com.example.offlinegallery.domain.model.SearchResult
import com.example.offlinegallery.domain.repository.SearchRepository
import com.example.offlinegallery.ml.embedding.TextEmbedder
import com.example.offlinegallery.ml.ocr.OcrText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/** Intermediate fused score record prior to hydrating full [PhotoItem] metadata. */
internal data class FusedCandidate(
    val mediaStoreId: Long,
    val finalScore: Float,
    val ftsScore: Float,
    val semanticScore: Float
)

/**
 * Pure hybrid score fusion:
 * - Normalizes SQLite FTS5 BM25 scores (`bm25` is negative; larger magnitude = better match) into `[0..1]`.
 * - Combines `0.4 * fts_norm + 0.6 * cosine_sim` when semantic vectors exist, or falls back to
 *   `fts_norm` when only lexical matches are available (e.g., before embedding model download).
 */
internal fun fuseHybridScores(
    ftsMatches: List<PhotoFtsMatch>,
    semanticScores: Map<Long, Float>,
    semanticAvailable: Boolean,
    minThreshold: Float = HybridSearchUseCase.DEFAULT_MIN_THRESHOLD,
    limit: Int = HybridSearchUseCase.DEFAULT_RESULT_LIMIT
): List<FusedCandidate> {
    val maxBm25Mag = ftsMatches
        .maxOfOrNull { abs(it.bm25Score).toFloat() }
        ?.takeIf { it > 0f }
        ?: 1f

    val ftsById = HashMap<Long, Float>(ftsMatches.size)
    for (match in ftsMatches) {
        val normalized = (abs(match.bm25Score).toFloat() / maxBm25Mag).coerceIn(0f, 1f)
        ftsById[match.mediaStoreId] = normalized
    }

    val candidateIds = HashSet<Long>(ftsById.size + semanticScores.size)
    candidateIds.addAll(ftsById.keys)
    candidateIds.addAll(semanticScores.keys)

    return candidateIds.asSequence()
        .map { id ->
            val ftsNorm = ftsById[id] ?: 0f
            val semSim = (semanticScores[id] ?: 0f).coerceIn(0f, 1f)
            val finalScore = if (semanticAvailable && semanticScores.isNotEmpty()) {
                HybridSearchUseCase.FTS_WEIGHT * ftsNorm + HybridSearchUseCase.SEMANTIC_WEIGHT * semSim
            } else {
                ftsNorm
            }
            FusedCandidate(
                mediaStoreId = id,
                finalScore = finalScore,
                ftsScore = ftsNorm,
                semanticScore = semSim
            )
        }
        .filter { candidate ->
            if (semanticAvailable && semanticScores.isNotEmpty()) {
                candidate.finalScore >= minThreshold || candidate.ftsScore > 0f
            } else {
                candidate.ftsScore > 0f
            }
        }
        .sortedByDescending { it.finalScore }
        .take(limit)
        .toList()
}

/**
 * Executes sub-second hybrid search combining SQLite FTS5 (`SynonymExpander` + BM25)
 * and `bge-small` 384-dim cosine similarity without touching image files on disk.
 */
@Singleton
class HybridSearchUseCase @Inject constructor(
    private val synonymExpander: SynonymExpander,
    private val searchRepository: SearchRepository,
    private val textEmbedder: TextEmbedder
) {
    suspend operator fun invoke(
        rawQuery: String,
        limit: Int = DEFAULT_RESULT_LIMIT
    ): List<SearchResult> = coroutineScope {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return@coroutineScope emptyList()

        val ftsQuery = synonymExpander.toFtsQuery(trimmed)
        val ftsDeferred = async(Dispatchers.IO) {
            if (ftsQuery.isEmpty()) emptyList() else searchRepository.searchFts(ftsQuery)
        }
        val exactDeferred = async(Dispatchers.IO) {
            searchRepository.findExactOcrMatches(OcrText.normalized(trimmed.take(512)), limit)
        }

        val semanticDeferred = async(Dispatchers.Default) {
            if (!textEmbedder.isModelAvailable()) {
                false to emptyMap()
            } else {
                runCatching {
                    val queryVector = textEmbedder.embed(trimmed)
                    true to searchRepository.scoreAllVectors(queryVector)
                }.getOrDefault(false to emptyMap())
            }
        }

        val ftsMatches = ftsDeferred.await()
        val (semanticAvailable, semanticScores) = semanticDeferred.await()

        val exactIds = exactDeferred.await()
        val exactSet = exactIds.toHashSet()
        val ranked = fuseHybridScores(
            ftsMatches = ftsMatches,
            semanticScores = semanticScores,
            semanticAvailable = semanticAvailable,
            limit = limit
        )
        val fused = (exactIds.map { id ->
            FusedCandidate(id, 1f, 1f, semanticScores[id] ?: 0f)
        } + ranked.filterNot { it.mediaStoreId in exactSet }).take(limit)
        if (fused.isEmpty()) return@coroutineScope emptyList()

        val photosById = searchRepository.getPhotosByIds(fused.map { it.mediaStoreId })
        fused.mapNotNull { candidate ->
            val photo = photosById[candidate.mediaStoreId] ?: return@mapNotNull null
            SearchResult(
                photo = photo,
                finalScore = candidate.finalScore,
                ftsScore = candidate.ftsScore,
                semanticScore = candidate.semanticScore,
                exactTextMatch = candidate.mediaStoreId in exactSet
            )
        }
    }

    companion object {
        const val FTS_WEIGHT = 0.4f
        const val SEMANTIC_WEIGHT = 0.6f
        const val DEFAULT_MIN_THRESHOLD = 0.25f
        const val DEFAULT_RESULT_LIMIT = 100
    }
}
