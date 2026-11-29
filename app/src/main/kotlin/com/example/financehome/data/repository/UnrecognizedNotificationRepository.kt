package com.example.financehome.data.repository

import com.example.financehome.data.local.UnrecognizedNotificationDao
import com.example.financehome.data.model.UnrecognizedNotification
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UnrecognizedNotificationRepository @Inject constructor(
    private val dao: UnrecognizedNotificationDao
) {
    val unresolvedNotifications: Flow<List<UnrecognizedNotification>> =
        dao.getUnresolvedNotifications()

    val unresolvedCount: Flow<Int> =
        dao.getUnresolvedCount()

    suspend fun saveUnrecognized(notification: UnrecognizedNotification) {
        dao.insert(notification)
    }

    suspend fun markResolved(id: String) {
        dao.markResolved(id)
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }

    suspend fun clearResolved() {
        dao.clearResolved()
    }
}
