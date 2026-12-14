# Keep Room and Hilt generated classes intact if R8 is enabled later.
-keepclassmembers class * extends androidx.room.RoomDatabase {
    void <init>();
}
