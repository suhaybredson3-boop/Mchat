package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ChatConversation
import com.example.data.model.ChatMessage
import com.example.data.model.MessageType
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
import com.example.data.repository.ChatRepository
import com.example.data.repository.StorageRepository
import com.example.data.repository.StorageUploadState
import com.example.data.repository.UserRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val userRepository: UserRepository,
    private val storageRepository: StorageRepository,
    private val chatId: String,
    private val peerId: String,
    private val currentUserId: String
) : ViewModel() {

    val chatState: StateFlow<ChatConversation?> = chatRepository.observeChat(chatId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing chat $chatId", firestoreError ?: error)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val peerProfileState: StateFlow<PublicProfile?> = userRepository.observePublicProfile(peerId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing peer profile $peerId", firestoreError ?: error)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = chatRepository.observeMessages(chatId, currentUserId)
        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing messages for $chatId", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load messages"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private val _uploadProgress = MutableStateFlow<Float?>(null)
    val uploadProgress: StateFlow<Float?> = _uploadProgress.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private var typingResetJob: Job? = null

    fun clearError() {
        _chatError.value = null
    }

    fun onInputChanged(isNonEmpty: Boolean) {
        typingResetJob?.cancel()
        if (isNonEmpty) {
            viewModelScope.launch {
                chatRepository.setTyping(chatId, currentUserId, true)
            }
            typingResetJob = viewModelScope.launch {
                delay(3000L)
                chatRepository.setTyping(chatId, currentUserId, false)
            }
        } else {
            viewModelScope.launch {
                chatRepository.setTyping(chatId, currentUserId, false)
            }
        }
    }

    fun sendTextMessage(
        chat: ChatConversation,
        sender: UserProfile,
        text: String,
        replyTo: ChatMessage?
    ) {
        if (text.isBlank()) return
        typingResetJob?.cancel()
        viewModelScope.launch {
            chatRepository.sendMessage(
                chat = chat,
                senderProfile = sender,
                messageType = MessageType.TEXT,
                text = text,
                replyTo = replyTo
            ).onFailure { error ->
                _chatError.value = error.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun sendMediaAttachment(
        context: Context,
        chat: ChatConversation,
        sender: UserProfile,
        uri: Uri,
        messageType: MessageType,
        caption: String,
        replyTo: ChatMessage?
    ) {
        viewModelScope.launch {
            _chatError.value = null
            _uploadProgress.value = 0f
            val isVideo = messageType == MessageType.VIDEO
            val defaultMime = when (messageType) {
                MessageType.IMAGE -> "image/jpeg"
                MessageType.VIDEO -> "video/mp4"
                else -> "application/octet-stream"
            }
            storageRepository.uploadChatAttachment(
                context = context,
                chatId = chatId,
                uri = uri,
                isVideo = isVideo,
                defaultMimeType = defaultMime
            ).collect { state ->
                when (state) {
                    is StorageUploadState.Progress -> {
                        _uploadProgress.value = state.fraction
                    }
                    is StorageUploadState.Success -> {
                        _uploadProgress.value = null
                        chatRepository.sendMessage(
                            chat = chat,
                            senderProfile = sender,
                            messageType = messageType,
                            text = caption,
                            attachmentUrl = state.downloadUrl,
                            attachmentName = state.fileName,
                            attachmentMimeType = state.mimeType,
                            attachmentSizeBytes = state.sizeBytes,
                            replyTo = replyTo
                        ).onFailure { error ->
                            _chatError.value = error.localizedMessage ?: "Failed to send attachment"
                        }
                    }
                    is StorageUploadState.Error -> {
                        _uploadProgress.value = null
                        _chatError.value = state.message
                    }
                }
            }
        }
    }

    fun sendVoiceMessage(
        chat: ChatConversation,
        sender: UserProfile,
        voiceFile: File,
        durationMs: Long,
        replyTo: ChatMessage?
    ) {
        viewModelScope.launch {
            _chatError.value = null
            _uploadProgress.value = 0f
            storageRepository.uploadVoiceFile(chatId = chatId, file = voiceFile).collect { state ->
                when (state) {
                    is StorageUploadState.Progress -> {
                        _uploadProgress.value = state.fraction
                    }
                    is StorageUploadState.Success -> {
                        _uploadProgress.value = null
                        chatRepository.sendMessage(
                            chat = chat,
                            senderProfile = sender,
                            messageType = MessageType.VOICE,
                            text = "",
                            attachmentUrl = state.downloadUrl,
                            attachmentName = state.fileName,
                            attachmentMimeType = state.mimeType,
                            attachmentSizeBytes = state.sizeBytes,
                            durationMs = durationMs,
                            replyTo = replyTo
                        ).onFailure { error ->
                            _chatError.value = error.localizedMessage ?: "Failed to send voice message"
                        }
                        voiceFile.delete()
                    }
                    is StorageUploadState.Error -> {
                        _uploadProgress.value = null
                        _chatError.value = state.message
                        voiceFile.delete()
                    }
                }
            }
        }
    }

    fun markRead(chat: ChatConversation, messages: List<ChatMessage>) {
        viewModelScope.launch {
            chatRepository.markConversationRead(chat, currentUserId, messages)
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            chatRepository.toggleReaction(chatId, message, currentUserId, emoji)
                .onFailure { error ->
                    _chatError.value = error.localizedMessage ?: "Could not react to message"
                }
        }
    }

    fun deleteOwnMessage(messageId: String) {
        viewModelScope.launch {
            chatRepository.deleteOwnMessage(chatId, messageId)
                .onFailure { error ->
                    _chatError.value = error.localizedMessage ?: "Could not delete message"
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        typingResetJob?.cancel()
    }

    private companion object {
        const val TAG = "ChatViewModel"
    }
}
