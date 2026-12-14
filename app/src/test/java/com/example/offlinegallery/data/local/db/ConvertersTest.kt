package com.example.offlinegallery.data.local.db

import com.example.offlinegallery.domain.model.IndexStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `round trips all IndexStatus values`() {
        IndexStatus.entries.forEach { status ->
            val persisted = converters.fromIndexStatus(status)
            assertEquals(status, converters.toIndexStatus(persisted))
        }
    }

    @Test
    fun `unknown persisted status defaults safely to PENDING`() {
        assertEquals(IndexStatus.PENDING, converters.toIndexStatus("UNEXPECTED_VALUE"))
    }
}
