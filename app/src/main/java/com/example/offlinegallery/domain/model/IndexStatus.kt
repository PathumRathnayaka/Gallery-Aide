package com.example.offlinegallery.domain.model

/** Indexing lifecycle states for a photo stored in the local database. */
enum class IndexStatus {
    PENDING,
    PROCESSING,
    INDEXED,
    FAILED
}
