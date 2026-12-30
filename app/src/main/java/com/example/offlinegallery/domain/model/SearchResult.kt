package com.example.offlinegallery.domain.model

/** Ranked search match pairing a gallery photo with hybrid lexical & semantic scores. */
data class SearchResult(
    val photo: PhotoItem,
    val finalScore: Float,
    val ftsScore: Float,
    val semanticScore: Float,
    val exactTextMatch: Boolean = false
)
