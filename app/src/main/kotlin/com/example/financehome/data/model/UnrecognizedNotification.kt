package com.example.financehome.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Stores notifications from monitored banking or payment apps that could not be parsed
 * by automated regex rules, allowing the user to review, manually log, or create rules.
 */
@Entity(tableName = "unrecognized_notifications")
data class UnrecognizedNotification(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val rawText: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isResolved: Boolean = false
)
