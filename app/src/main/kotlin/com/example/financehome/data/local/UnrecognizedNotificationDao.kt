package com.example.financehome.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.financehome.data.model.UnrecognizedNotification
import kotlinx.coroutines.flow.Flow

@Dao
interface UnrecognizedNotificationDao {

    @Query("SELECT * FROM unrecognized_notifications WHERE isResolved = 0 ORDER BY timestampMillis DESC")
    fun getUnresolvedNotifications(): Flow<List<UnrecognizedNotification>>

    @Query("SELECT COUNT(*) FROM unrecognized_notifications WHERE isResolved = 0")
    fun getUnresolvedCount(): Flow<Int>

    @Query("SELECT * FROM unrecognized_notifications ORDER BY timestampMillis DESC LIMIT :limit")
    fun getAllRecent(limit: Int = 50): Flow<List<UnrecognizedNotification>>

    @Query("SELECT * FROM unrecognized_notifications ORDER BY timestampMillis DESC")
    suspend fun getAllList(): List<UnrecognizedNotification>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(notification: UnrecognizedNotification)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notifications: List<UnrecognizedNotification>)

    @Query("UPDATE unrecognized_notifications SET isResolved = 1 WHERE id = :id")
    suspend fun markResolved(id: String)

    @Query("DELETE FROM unrecognized_notifications WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM unrecognized_notifications WHERE isResolved = 1")
    suspend fun clearResolved()
}
