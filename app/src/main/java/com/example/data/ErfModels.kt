package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class ErfPin(
    val label: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val orderIndex: Long = 0L,
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "label" to label.take(32),
        "latitude" to latitude,
        "longitude" to longitude,
        "accuracyMeters" to accuracyMeters,
        "orderIndex" to orderIndex,
    )
}

@Keep
@IgnoreExtraProperties
data class ErfSurvey(
    @DocumentId val id: String = "",
    val userId: String = "",
    val erfNumber: String = "",
    val suburbOrLocation: String = "",
    val notes: String = "",
    val pins: List<ErfPin> = emptyList(),
    val areaSqMeters: Double = 0.0,
    val perimeterMeters: Double = 0.0,
    val pinCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)
