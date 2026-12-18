package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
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

class UserRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Refusing cross-user profile observation." }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observePublicProfile(peerUserId: String): Flow<PublicProfile?> = flow {
        requireUserId()
        val path = "publicProfiles/$peerUserId"
        emitAll(
            db.collection("publicProfiles").document(peerUserId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            PublicProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfileExists(firebaseUser: FirebaseUser): Result<Unit> {
        val uid = firebaseUser.uid
        val path = "users/$uid"
        return try {
            val activeUid = requireUserId()
            check(activeUid == uid) { "Authenticated user mismatch." }
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val generatedMataanId = "MT-${uid.take(8).uppercase()}"

            if (!existing.exists()) {
                val cleanName = (firebaseUser.displayName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: firebaseUser.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                    ?: DEFAULT_DISPLAY_NAME).take(60)
                val photoStr = firebaseUser.photoUrl?.toString()?.takeIf { it.isNotBlank() }?.take(1000)
                val defaultBio = "Hey there! I am using MATAAN CHAT."

                val userPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("mataanId", generatedMataanId)
                    put("displayName", cleanName)
                    put("username", "")
                    put("phoneNumber", "")
                    firebaseUser.email?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        put("email", it.take(120))
                    }
                    put("bio", defaultBio)
                    photoStr?.let { put("photoUrl", it) }
                    put("online", true)
                    put("lastSeen", FieldValue.serverTimestamp())
                    put("profileCompleted", false)
                    put("showOnlineStatus", true)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }

                val publicPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("mataanId", generatedMataanId)
                    put("displayName", cleanName)
                    put("username", "")
                    put("bio", defaultBio)
                    photoStr?.let { put("photoUrl", it) }
                    put("online", true)
                    put("lastSeen", FieldValue.serverTimestamp())
                    put("showOnlineStatus", true)
                    put("discoverable", true)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }

                val mataanIdPayload = mapOf(
                    "userId" to uid,
                    "mataanId" to generatedMataanId,
                    "createdAt" to FieldValue.serverTimestamp()
                )

                val batch = db.batch()
                batch.set(docRef, userPayload)
                batch.set(db.collection("publicProfiles").document(uid), publicPayload)
                batch.set(db.collection("mataanIds").document(generatedMataanId), mataanIdPayload)
                batch.commit().await()
            } else {
                val existingProfile = existing.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                val batch = db.batch()
                batch.update(
                    docRef,
                    mapOf(
                        "online" to true,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                // Backfill publicProfile & mataanId registry for accounts created in Phases 1-4
                val publicRef = db.collection("publicProfiles").document(uid)
                val publicSnap = publicRef.get().await()
                if (!publicSnap.exists() && existingProfile != null) {
                    val mId = existingProfile.mataanId.ifBlank { generatedMataanId }
                    val publicPayload = buildMap<String, Any> {
                        put("userId", uid)
                        put("mataanId", mId)
                        put("displayName", existingProfile.displayName.ifBlank { DEFAULT_DISPLAY_NAME })
                        put("username", existingProfile.username)
                        put("bio", existingProfile.bio)
                        existingProfile.photoUrl?.takeIf { it.isNotBlank() }?.let { put("photoUrl", it) }
                        put("online", true)
                        put("lastSeen", FieldValue.serverTimestamp())
                        put("showOnlineStatus", existingProfile.showOnlineStatus)
                        put("discoverable", true)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    batch.set(publicRef, publicPayload)
                } else if (publicSnap.exists()) {
                    batch.update(
                        publicRef,
                        mapOf(
                            "online" to true,
                            "lastSeen" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                val mId = existingProfile?.mataanId?.ifBlank { generatedMataanId } ?: generatedMataanId
                val mIdRef = db.collection("mataanIds").document(mId)
                if (!mIdRef.get().await().exists()) {
                    batch.set(
                        mIdRef,
                        mapOf(
                            "userId" to uid,
                            "mataanId" to mId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun isUsernameAvailable(rawUsername: String, currentUid: String): Result<Boolean> {
        val normalized = rawUsername.trim().lowercase()
        if (!USERNAME_REGEX.matches(normalized)) {
            return Result.success(false)
        }
        val path = "usernames/$normalized"
        return try {
            requireUserId()
            val doc = db.collection("usernames").document(normalized).get().await()
            val available = !doc.exists() || doc.getString("userId") == currentUid
            Result.success(available)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun saveUserProfileSetup(
        userId: String,
        currentUsername: String,
        newUsername: String,
        currentPhoneNumber: String = "",
        newPhoneNumber: String = "",
        displayName: String,
        bio: String,
        photoUrl: String?,
        clearPhoto: Boolean = false,
        showOnlineStatus: Boolean
    ): Result<Unit> {
        val normalizedNew = newUsername.trim().lowercase()
        val oldDigits = normalizePhoneDigits(currentPhoneNumber)
        val newDigits = normalizePhoneDigits(newPhoneNumber)
        val cleanPhone = formatStoredPhoneNumber(newPhoneNumber)
        val cleanDisplayName = displayName.trim().ifBlank { DEFAULT_DISPLAY_NAME }.take(60)
        val cleanBio = bio.trim().take(160)
        val userPath = "users/$userId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == userId) { "Refusing cross-user profile write." }
            require(normalizedNew.isEmpty() || USERNAME_REGEX.matches(normalizedNew)) {
                "Username must be 3-24 lowercase letters, numbers, or underscores."
            }
            require(newPhoneNumber.trim().isEmpty() || PHONE_DIGITS_REGEX.matches(newDigits)) {
                "Phone number must contain 7 to 15 digits."
            }

            if (normalizedNew.isNotEmpty() && normalizedNew != currentUsername) {
                val existingReservation = db.collection("usernames").document(normalizedNew).get().await()
                if (existingReservation.exists() && existingReservation.getString("userId") != userId) {
                    return Result.failure(IllegalStateException("Username is already taken"))
                }
            }

            if (newDigits.isNotEmpty() && newDigits != oldDigits) {
                val existingPhone = db.collection("phoneNumbers").document(newDigits).get().await()
                if (existingPhone.exists() && existingPhone.getString("userId") != userId) {
                    return Result.failure(IllegalStateException("This phone number is already linked to another account"))
                }
            }

            val batch = db.batch()
            if (normalizedNew != currentUsername) {
                if (currentUsername.isNotBlank()) {
                    batch.delete(db.collection("usernames").document(currentUsername))
                }
                if (normalizedNew.isNotEmpty()) {
                    val reservationData = mapOf(
                        "userId" to userId,
                        "username" to normalizedNew,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    batch.set(db.collection("usernames").document(normalizedNew), reservationData)
                }
            }

            if (newDigits != oldDigits) {
                if (oldDigits.isNotEmpty()) {
                    batch.delete(db.collection("phoneNumbers").document(oldDigits))
                }
                if (newDigits.isNotEmpty()) {
                    val phoneReservationData = mapOf(
                        "userId" to userId,
                        "phoneDigits" to newDigits,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    batch.set(db.collection("phoneNumbers").document(newDigits), phoneReservationData)
                }
            } else if (newDigits.isNotEmpty()) {
                val existingPhoneDoc = db.collection("phoneNumbers").document(newDigits).get().await()
                if (!existingPhoneDoc.exists()) {
                    batch.set(
                        db.collection("phoneNumbers").document(newDigits),
                        mapOf(
                            "userId" to userId,
                            "phoneDigits" to newDigits,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val userUpdate = mutableMapOf<String, Any>(
                "displayName" to cleanDisplayName,
                "username" to normalizedNew,
                "phoneNumber" to cleanPhone,
                "bio" to cleanBio,
                "profileCompleted" to true,
                "showOnlineStatus" to showOnlineStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val publicUpdate = mutableMapOf<String, Any>(
                "displayName" to cleanDisplayName,
                "username" to normalizedNew,
                "bio" to cleanBio,
                "showOnlineStatus" to showOnlineStatus,
                "discoverable" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (clearPhoto) {
                userUpdate["photoUrl"] = FieldValue.delete()
                publicUpdate["photoUrl"] = FieldValue.delete()
            } else if (!photoUrl.isNullOrBlank()) {
                val cleanPhoto = photoUrl.trim().take(1000)
                userUpdate["photoUrl"] = cleanPhoto
                publicUpdate["photoUrl"] = cleanPhoto
            }

            batch.update(db.collection("users").document(userId), userUpdate)
            batch.update(db.collection("publicProfiles").document(userId), publicUpdate)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, userPath)
            Result.failure(e)
        }
    }

    suspend fun findUserByUsernameOrMataanId(rawQuery: String): Result<PublicProfile?> {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) return Result.success(null)
        return try {
            val activeUid = requireUserId()
            val cleanedHandle = trimmed.removePrefix("@").trim()

            // Try MATAAN ID lookup first when formatted like MT-...
            val upper = cleanedHandle.uppercase()
            var targetUid: String? = null
            if (upper.startsWith("MT-") && MATAAN_ID_REGEX.matches(upper)) {
                val mDoc = db.collection("mataanIds").document(upper).get().await()
                if (mDoc.exists()) {
                    targetUid = mDoc.getString("userId")
                }
            }

            // Try normalized phone number lookup when input looks like a phone number
            if (targetUid == null && isLikelyPhoneInput(trimmed)) {
                val phoneDigits = normalizePhoneDigits(trimmed)
                if (PHONE_DIGITS_REGEX.matches(phoneDigits)) {
                    val pDoc = db.collection("phoneNumbers").document(phoneDigits).get().await()
                    if (pDoc.exists()) {
                        targetUid = pDoc.getString("userId")
                    }
                }
            }

            // Fallback / direct username lookup
            if (targetUid == null) {
                val lowerUsername = cleanedHandle.lowercase()
                if (USERNAME_REGEX.matches(lowerUsername)) {
                    val uDoc = db.collection("usernames").document(lowerUsername).get().await()
                    if (uDoc.exists()) {
                        targetUid = uDoc.getString("userId")
                    }
                }
            }

            if (targetUid == null || targetUid == activeUid) {
                return Result.success(null)
            }

            val profileSnap = db.collection("publicProfiles").document(targetUid).get().await()
            val profile = if (profileSnap.exists()) {
                profileSnap.toObject(
                    PublicProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "publicProfiles")
            Result.failure(e)
        }
    }

    suspend fun updatePresence(userId: String, online: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            val activeUid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (activeUid != userId) return Result.success(Unit)
            val updateMap = mapOf(
                "online" to online,
                "lastSeen" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.update(db.collection("users").document(userId), updateMap)
            batch.update(db.collection("publicProfiles").document(userId), updateMap)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateShowOnlineStatus(userId: String, showOnlineStatus: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == userId) { "Refusing cross-user update." }
            val updateMap = mapOf(
                "showOnlineStatus" to showOnlineStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.update(db.collection("users").document(userId), updateMap)
            batch.update(db.collection("publicProfiles").document(userId), updateMap)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteUserAccountData(
        userId: String,
        username: String,
        mataanId: String,
        phoneNumber: String = ""
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == userId) { "Refusing cross-user deletion." }
            val batch = db.batch()
            if (username.isNotBlank()) {
                batch.delete(db.collection("usernames").document(username))
            }
            if (mataanId.isNotBlank()) {
                batch.delete(db.collection("mataanIds").document(mataanId))
            }
            val phoneDigits = normalizePhoneDigits(phoneNumber)
            if (PHONE_DIGITS_REGEX.matches(phoneDigits)) {
                batch.delete(db.collection("phoneNumbers").document(phoneDigits))
            }
            batch.delete(db.collection("publicProfiles").document(userId))
            batch.delete(db.collection("users").document(userId))
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_DISPLAY_NAME = "MATAAN User"
        val USERNAME_REGEX = Regex("^[a-z0-9_]{3,24}$")
        val MATAAN_ID_REGEX = Regex("^MT-[A-Z0-9]{4,24}$")
        val PHONE_DIGITS_REGEX = Regex("^[0-9]{7,15}$")

        fun normalizePhoneDigits(raw: String): String {
            val compact = raw.trim().replace(Regex("[\\s\\-().]"), "")
            val withoutIntlPrefix = when {
                compact.startsWith("+") -> compact.drop(1)
                compact.startsWith("00") -> compact.drop(2)
                else -> compact
            }
            return withoutIntlPrefix.filter { it.isDigit() }
        }

        fun formatStoredPhoneNumber(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            val digits = normalizePhoneDigits(trimmed)
            if (digits.isEmpty()) return ""
            return if (trimmed.startsWith("+") || trimmed.startsWith("00")) {
                "+$digits"
            } else {
                digits
            }
        }

        fun isLikelyPhoneInput(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("@")) return false
            if (!trimmed.all { it.isDigit() || it in "+- (). " }) return false
            return normalizePhoneDigits(trimmed).length in 7..15
        }
    }
}
