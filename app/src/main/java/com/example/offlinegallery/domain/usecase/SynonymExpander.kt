package com.example.offlinegallery.domain.usecase

import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Expands natural-language queries with domain synonyms and builds safe SQLite FTS5
 * `MATCH` expressions (e.g., `bike` -> `(bike OR motorcycle OR motorbike OR bicycle)`).
 */
@Singleton
class SynonymExpander @Inject constructor() {

    fun toFtsQuery(rawQuery: String): String {
        val tokens = TOKEN_REGEX.findAll(rawQuery.lowercase(Locale.ROOT))
            .map { it.value }
            .filter { it.length >= 2 || it.all(Char::isDigit) }
            .filterNot { it in STOP_WORDS }
            .distinct()
            .toList()

        if (tokens.isEmpty()) return ""

        return tokens.joinToString(separator = " OR ") { token ->
            val group = SYNONYM_GROUPS[token]
            if (group != null) {
                group.joinToString(prefix = "(", postfix = ")", separator = " OR ")
            } else {
                token
            }
        }
    }

    private companion object {
        val TOKEN_REGEX = Regex("[a-z0-9]+")

        val STOP_WORDS = setOf(
            "a", "an", "the", "and", "or", "with", "near", "by", "next", "to",
            "in", "on", "at", "of", "for", "from", "all", "show", "me", "find",
            "photo", "photos", "picture", "pictures", "image", "images", "is", "are"
        )

        val SYNONYM_GROUPS: Map<String, List<String>> = buildMap {
            fun register(vararg terms: String) {
                val list = terms.toList()
                terms.forEach { put(it, list) }
            }

            register("bike", "motorcycle", "motorbike", "bicycle", "scooter")
            register("person", "people", "man", "woman", "men", "women", "friends", "group")
            register("people", "person", "man", "woman", "men", "women", "friends", "crowd")
            register("man", "person", "people", "guy", "male")
            register("woman", "person", "people", "lady", "female")
            register("child", "kid", "boy", "girl", "children")
            register("car", "vehicle", "automobile", "sedan", "suv", "truck")
            register("camera", "dslr", "lens", "photography")
            register("phone", "smartphone", "mobile", "cellphone")
            register("dog", "puppy", "hound", "pet")
            register("cat", "kitten", "feline", "pet")
            register("beach", "shore", "coast", "ocean", "sea", "sand")
            register("outdoor", "outdoors", "outside", "nature", "park", "street")
            register("indoor", "indoors", "inside", "room", "house")
            register("food", "meal", "dish", "plate", "dinner", "lunch")
            register("road", "street", "highway", "path")
        }
    }
}
