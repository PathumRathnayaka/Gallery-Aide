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

            register("bike", "bikes", "motorcycle", "motorcycles", "motorbike", "bicycle", "scooter")
            register("person", "people", "man", "woman", "men", "women", "friends", "group", "crowd")
            register("man", "person", "people", "guy", "male", "men")
            register("woman", "person", "people", "lady", "female", "women")
            register("child", "kid", "kids", "boy", "girl", "children")
            register("car", "cars", "automobile", "sedan", "suv", "truck", "bus", "van")
            register("camera", "cameras", "dslr", "lens", "photography")
            register("phone", "phones", "smartphone", "mobile", "cellphone")
            register("dog", "dogs", "puppy", "hound")
            register("cat", "cats", "kitten", "feline")
            register("beach", "shore", "coast", "ocean", "sea", "sand")
            register("outdoor", "outdoors", "outside", "nature", "park", "street", "road", "sky", "tree", "trees")
            register("indoor", "indoors", "inside", "room", "house", "building")
            register("food", "meal", "dish", "plate", "dinner", "lunch", "breakfast")
            register("road", "street", "highway", "path")

            // Broad category aliases (registered after specific terms so they are not overwritten)
            val vehicleTerms = listOf(
                "vehicle", "vehicles", "car", "cars", "automobile", "sedan",
                "suv", "truck", "bus", "van", "bike", "bikes", "motorcycle",
                "motorcycles", "motorbike", "bicycle", "scooter"
            )
            put("vehicle", vehicleTerms)
            put("vehicles", vehicleTerms)

            val petTerms = listOf(
                "pet", "pets", "dog", "dogs", "puppy", "hound",
                "cat", "cats", "kitten", "feline", "bird", "animal"
            )
            put("pet", petTerms)
            put("pets", petTerms)
        }
    }
}
