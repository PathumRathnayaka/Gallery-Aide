package com.example.offlinegallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SynonymExpanderTest {

    private val expander = SynonymExpander()

    @Test
    fun `expands bike and person synonyms while dropping stop words`() {
        val ftsQuery = expander.toFtsQuery("all photos of a person with bike!")

        assertFalse(ftsQuery.contains("photos"))
        assertFalse(ftsQuery.contains("with"))
        assertTrue(ftsQuery.contains("(person OR people OR man OR woman OR men OR women OR friends OR group)"))
        assertTrue(ftsQuery.contains("(bike OR motorcycle OR motorbike OR bicycle OR scooter)"))
    }

    @Test
    fun `returns empty string when query only contains punctuation or stop words`() {
        assertEquals("", expander.toFtsQuery("all the photos of a"))
        assertEquals("", expander.toFtsQuery("??? ***"))
    }
}
