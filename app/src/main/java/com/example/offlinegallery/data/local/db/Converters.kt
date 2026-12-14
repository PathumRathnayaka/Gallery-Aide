package com.example.offlinegallery.data.local.db

import androidx.room.TypeConverter
import com.example.offlinegallery.domain.model.IndexStatus

/** Room type converters for enum persistence. */
class Converters {
    @TypeConverter
    fun fromIndexStatus(status: IndexStatus): String = status.name

    @TypeConverter
    fun toIndexStatus(value: String): IndexStatus =
        runCatching { IndexStatus.valueOf(value) }.getOrDefault(IndexStatus.PENDING)
}
