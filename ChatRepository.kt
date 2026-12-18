package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.ChatConversation
import com.example.data.model.ChatMessage
import com.example.data.model.DeliveryState
import com.example.data.model.MessageType
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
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

class ChatRepository(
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
            ?: throw IllegalStateException("User must be signed in before accessing chats.")
    }

    fun observeUserChats(userId: String): Flow<List<ChatConversation>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Refusing cross-user chat list query." }
        val path = "chats"
        emitAll(
            db.collection("chats")
                .whereArrayContains("participantIds", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatConversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { conv ->
                        conv.lastMessageTimestamp ?: conv.updatedAt ?: conv.createdAt ?: Timestamp(0, 0)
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
                }
        )
    }

    fun observeChat(chatId: String): Flow<ChatConversation?> = flow {
        val uid = requireUserId()
        val path = "chats/$chatId"
        emitAll(
            db.collection("chats").document(chatId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            ChatConversation::class.java,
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

    fun observeMessages(chatId: String, userId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Refusing cross-user messages query." }
        val path = "chats/$chatId/messages"
        emitAll(
            db.collection("chats").document(chatId)
                .collection("messages")
                .whereArrayContains("participantIds", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { msg ->
                        msg.createdAt ?: Timestamp(Long.MAX_VALUE / 2, 0)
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
                }
        )
    }

    suspend fun getOrCreateConversation(
        currentUser: UserProfile,
        peer: PublicProfile
    ): Result<String> {
        val myUid = currentUser.userId
        val peerUid = peer.userId
        val chatId = stableChatId(myUid, peerUid)
        val path = "chats/$chatId"
        return try {
            val activeUid = requireUserId()
            check(activeUid == myUid) { "Authenticated user mismatch." }
            require(myUid != peerUid) { "Cannot start a chat with yourself." }

            val chatRef = db.collection("chats").document(chatId)
            val snap = chatRef.get().await()
            if (!snap.exists()) {
                val sortedParticipants = listOf(myUid, peerUid).sorted()
                val payload = mapOf(
                    "participantIds" to sortedParticipants,
                    "participantNames" to mapOf(
                        myUid to currentUser.displayName.ifBlank { UserRepository.DEFAULT_DISPLAY_NAME },
                        peerUid to peer.displayName.ifBlank { UserRepository.DEFAULT_DISPLAY_NAME }
                    ),
                    "participantPhotos" to mapOf(
                        myUid to (currentUser.photoUrl ?: ""),
                        peerUid to (peer.photoUrl ?: "")
                    ),
                    "lastMessageText" to "",
                    "lastMessageType" to MessageType.NONE.raw,
                    "lastMessageSenderId" to "",
                    "unreadCounts" to mapOf(myUid to 0L, peerUid to 0L),
                    "typing" to mapOf(myUid to false, peerUid to false),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                chatRef.set(payload).await()
            }
            Result.success(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        chat: ChatConversation,
        senderProfile: UserProfile,
        messageType: MessageType,
        text: String = "",
        attachmentUrl: String? = null,
        attachmentName: String? = null,
        attachmentMimeType: String? = null,
        attachmentSizeBytes: Long? = null,
        durationMs: Long? = null,
        replyTo: ChatMessage? = null
    ): Result<Unit> {
        val chatId = chat.id
        val senderId = senderProfile.userId
        val path = "chats/$chatId/messages"
        return try {
            val activeUid = requireUserId()
            check(activeUid == senderId) { "Sender mismatch." }
            require(chat.participantIds.size == 2 && senderId in chat.participantIds) {
                "Invalid conversation participants."
            }

            val cleanText = text.trim().take(4000)
            if (messageType == MessageType.TEXT && cleanText.isBlank()) {
                return Result.success(Unit)
            }

            val peerId = chat.peerId(senderId)
            val msgRef = db.collection("chats").document(chatId).collection("messages").document()
            val messagePayload = buildMap<String, Any> {
                put("chatId", chatId)
                put("participantIds", chat.participantIds)
                put("senderId", senderId)
                put("messageType", messageType.raw)
                put("text", cleanText)
                attachmentUrl?.takeIf { it.isNotBlank() }?.let { put("attachmentUrl", it.take(1500)) }
                attachmentName?.takeIf { it.isNotBlank() }?.let { put("attachmentName", it.take(260)) }
                attachmentMimeType?.takeIf { it.isNotBlank() }?.let { put("attachmentMimeType", it.take(120)) }
                attachmentSizeBytes?.takeIf { it >= 0L }?.let { put("attachmentSizeBytes", it) }
                durationMs?.takeIf { it >= 0L }?.let { put("durationMs", it) }
                replyTo?.let { reply ->
                    put("replyToMessageId", reply.id)
                    val snippet = when {
                        reply.deleted -> "Deleted message"
                        reply.text.isNotBlank() -> reply.text
                        else -> reply.attachmentName ?: reply.messageType
                    }.take(300)
                    put("replyToText", snippet)
                    put("replyToSenderId", reply.senderId)
                }
                put("deliveryState", DeliveryState.SENT.raw)
                put("readBy", listOf(senderId))
                put("reactions", emptyMap<String, String>())
                put("deleted", false)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            val previewText = when (messageType) {
                MessageType.TEXT -> cleanText.take(500)
                MessageType.IMAGE -> if (cleanText.isNotBlank()) "📷 $cleanText" else "📷 Photo"
                MessageType.VIDEO -> if (cleanText.isNotBlank()) "🎥 $cleanText" else "🎥 Video"
                MessageType.DOCUMENT -> "📄 ${attachmentName ?: "Document"}".take(500)
                MessageType.VOICE -> "🎤 Voice message"
                MessageType.NONE -> ""
            }.take(500)

            val updatedNames = chat.participantNames.toMutableMap().apply {
                put(senderId, senderProfile.displayName.ifBlank { UserRepository.DEFAULT_DISPLAY_NAME })
            }
            val updatedPhotos = chat.participantPhotos.toMutableMap().apply {
                put(senderId, senderProfile.photoUrl ?: "")
            }

            val chatUpdate = mapOf(
                "lastMessageText" to previewText,
                "lastMessageType" to messageType.raw,
                "lastMessageSenderId" to senderId,
                "lastMessageTimestamp" to FieldValue.serverTimestamp(),
                "unreadCounts.$peerId" to FieldValue.increment(1L),
                "unreadCounts.$senderId" to 0L,
                "typing.$senderId" to false,
                "participantNames" to updatedNames,
                "participantPhotos" to updatedPhotos,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(msgRef, messagePayload)
            batch.update(db.collection("chats").document(chatId), chatUpdate)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun markConversationRead(
        chat: ChatConversation,
        myUid: String,
        messages: List<ChatMessage>
    ): Result<Unit> {
        val chatId = chat.id
        val path = "chats/$chatId"
        return try {
            val activeUid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (activeUid != myUid) return Result.success(Unit)

            val unreadIncoming = messages.filter { msg ->
                msg.senderId != myUid && (msg.deliveryState != DeliveryState.READ.raw || myUid !in msg.readBy)
            }
            val hasUnreadCount = chat.unreadCountFor(myUid) > 0
            if (unreadIncoming.isEmpty() && !hasUnreadCount) {
                return Result.success(Unit)
            }

            val batch = db.batch()
            if (hasUnreadCount) {
                batch.update(
                    db.collection("chats").document(chatId),
                    mapOf(
                        "unreadCounts.$myUid" to 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            unreadIncoming.take(50).forEach { msg ->
                batch.update(
                    db.collection("chats").document(chatId).collection("messages").document(msg.id),
                    mapOf(
                        "deliveryState" to DeliveryState.READ.raw,
                        "readBy" to chat.participantIds,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markMessagesDelivered(
        chatId: String,
        myUid: String,
        messages: List<ChatMessage>
    ): Result<Unit> {
        return try {
            val activeUid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (activeUid != myUid) return Result.success(Unit)
            val toDeliver = messages.filter {
                it.senderId != myUid && it.deliveryState == DeliveryState.SENT.raw
            }
            if (toDeliver.isEmpty()) return Result.success(Unit)
            val batch = db.batch()
            toDeliver.take(50).forEach { msg ->
                batch.update(
                    db.collection("chats").document(chatId).collection("messages").document(msg.id),
                    mapOf(
                        "deliveryState" to DeliveryState.DELIVERED.raw,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId/messages")
            Result.failure(e)
        }
    }

    suspend fun setTyping(chatId: String, myUid: String, isTyping: Boolean): Result<Unit> {
        return try {
            val activeUid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (activeUid != myUid) return Result.success(Unit)
            db.collection("chats").document(chatId)
                .update(
                    mapOf(
                        "typing.$myUid" to isTyping,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId")
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(
        chatId: String,
        message: ChatMessage,
        myUid: String,
        emoji: String
    ): Result<Unit> {
        val path = "chats/$chatId/messages/${message.id}"
        return try {
            requireUserId()
            val updatedReactions = message.reactions.toMutableMap()
            if (updatedReactions[myUid] == emoji) {
                updatedReactions.remove(myUid)
            } else {
                updatedReactions[myUid] = emoji
            }
            db.collection("chats").document(chatId)
                .collection("messages").document(message.id)
                .update(
                    mapOf(
                        "reactions" to updatedReactions,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteOwnMessage(chatId: String, messageId: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "deleted" to true,
                        "text" to "",
                        "attachmentUrl" to FieldValue.delete(),
                        "attachmentName" to FieldValue.delete(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    companion object {
        fun stableChatId(uid1: String, uid2: String): String =
            listOf(uid1, uid2).sorted().joinToString("_")
    }
}
