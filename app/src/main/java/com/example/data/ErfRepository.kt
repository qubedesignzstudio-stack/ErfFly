package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ErfRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeErfs(userId: String): Flow<List<ErfSurvey>> = flow {
        val uid = userId.takeIf { it.isNotBlank() } ?: requireUserId()
        val path = "users/$uid/erfs"
        emitAll(
            db.collection("users").document(uid).collection("erfs")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ErfSurvey::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedByDescending {
                        it.updatedAt ?: it.createdAt ?: Timestamp(0, 0)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun saveErf(
        existingId: String?,
        erfNumber: String,
        suburbOrLocation: String,
        notes: String,
        pins: List<ErfPin>,
        areaSqMeters: Double,
        perimeterMeters: Double,
    ): Result<String> {
        val cleanErfNumber = erfNumber.trim()
        val cleanSuburb = suburbOrLocation.trim().take(120)
        val cleanNotes = notes.trim().take(500)

        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/erfs"
        var opType = OperationType.WRITE

        return try {
            val uid = requireUserId()
            require(cleanErfNumber.length in 1..60) {
                "ERF number must be between 1 and 60 characters."
            }
            require(pins.size <= 50) {
                "Maximum 50 boundary pins supported per ERF."
            }

            val orderedPins = pins.mapIndexed { idx, pin ->
                pin.copy(
                    label = pin.label.ifBlank { "P${idx + 1}" },
                    orderIndex = idx.toLong(),
                ).toFirestoreMap()
            }

            val collectionRef = db.collection("users").document(uid).collection("erfs")
            if (existingId.isNullOrBlank()) {
                opType = OperationType.CREATE
                val docRef = collectionRef.document()
                docPath = docRef.path
                val payload = mapOf(
                    "userId" to uid,
                    "erfNumber" to cleanErfNumber,
                    "suburbOrLocation" to cleanSuburb,
                    "notes" to cleanNotes,
                    "pins" to orderedPins,
                    "areaSqMeters" to areaSqMeters.coerceAtLeast(0.0),
                    "perimeterMeters" to perimeterMeters.coerceAtLeast(0.0),
                    "pinCount" to orderedPins.size.toLong(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                docRef.set(payload).await()
                Result.success(docRef.id)
            } else {
                opType = OperationType.UPDATE
                val docRef = collectionRef.document(existingId)
                docPath = docRef.path
                val updatePayload = mapOf(
                    "erfNumber" to cleanErfNumber,
                    "suburbOrLocation" to cleanSuburb,
                    "notes" to cleanNotes,
                    "pins" to orderedPins,
                    "areaSqMeters" to areaSqMeters.coerceAtLeast(0.0),
                    "perimeterMeters" to perimeterMeters.coerceAtLeast(0.0),
                    "pinCount" to orderedPins.size.toLong(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updatePayload).await()
                Result.success(existingId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, opType, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteErf(erfId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/erfs/$erfId"
        return try {
            val uid = requireUserId()
            require(erfId.isNotBlank()) { "ERF ID must not be blank for deletion." }
            val docRef = db.collection("users").document(uid).collection("erfs").document(erfId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
