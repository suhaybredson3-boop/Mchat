package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ChatConversation
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
import com.example.data.repository.ChatRepository
import com.example.data.repository.StorageRepository
import com.example.data.repository.StorageUploadState
import com.example.data.repository.UserRepository
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class UsernameAvailability {
    IDLE,
    INVALID,
    CHECKING,
    AVAILABLE,
    TAKEN,
    ERROR
}

sealed interface UserLookupState {
    data object Idle : UserLookupState
    data object Searching : UserLookupState
    data class Found(val profile: PublicProfile) : UserLookupState
    data object NotFound : UserLookupState
    data class Error(val message: String) : UserLookupState
}

class MainSessionViewModel(
    private val userRepository: UserRepository,
    private val chatRepository: ChatRepository,
    private val storageRepository: StorageRepository,
    private val currentUserId: String
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> = userRepository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing user profile", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load profile"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val chatsState: StateFlow<UiState<List<ChatConversation>>> = chatRepository.observeUserChats(currentUserId)
        .map<List<ChatConversation>, UiState<List<ChatConversation>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing chats", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Failed to load conversations"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val peerProfilesState: StateFlow<Map<String, PublicProfile>> = chatsState
        .map { state ->
            (state as? UiState.Success)?.data
                ?.map { it.peerId(currentUserId) }
                ?.filter { it != currentUserId }
                ?.distinct()
                .orEmpty()
        }
        .distinctUntilChanged()
        .flatMapLatest { peerIds ->
            if (peerIds.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(
                    peerIds.map { peerId ->
                        userRepository.observePublicProfile(peerId)
                            .catch { emit(null) }
                            .map { peerId to it }
                    }
                ) { pairs ->
                    pairs.mapNotNull { (id, prof) -> prof?.let { id to it } }.toMap()
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyMap()
        )

    private val _usernameAvailability = MutableStateFlow(UsernameAvailability.IDLE)
    val usernameAvailability: StateFlow<UsernameAvailability> = _usernameAvailability.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _avatarUploadProgress = MutableStateFlow<Float?>(null)
    val avatarUploadProgress: StateFlow<Float?> = _avatarUploadProgress.asStateFlow()

    private val _uploadedAvatarUrl = MutableStateFlow<String?>(null)
    val uploadedAvatarUrl: StateFlow<String?> = _uploadedAvatarUrl.asStateFlow()

    private val _userLookupState = MutableStateFlow<UserLookupState>(UserLookupState.Idle)
    val userLookupState: StateFlow<UserLookupState> = _userLookupState.asStateFlow()

    fun bootstrapProfile(firebaseUser: FirebaseUser) {
        viewModelScope.launch {
            userRepository.ensureUserProfileExists(firebaseUser)
                .onFailure { error ->
                    _actionError.value = error.localizedMessage ?: "Failed to initialize profile"
                }
        }
    }

    fun checkUsername(rawUsername: String, currentUsername: String) {
        val normalized = rawUsername.trim().lowercase()
        if (normalized.isEmpty()) {
            _usernameAvailability.value = UsernameAvailability.IDLE
            return
        }
        if (normalized == currentUsername && currentUsername.isNotBlank()) {
            _usernameAvailability.value = UsernameAvailability.AVAILABLE
            return
        }
        if (!UserRepository.USERNAME_REGEX.matches(normalized)) {
            _usernameAvailability.value = UsernameAvailability.INVALID
            return
        }
        viewModelScope.launch {
            _usernameAvailability.value = UsernameAvailability.CHECKING
            userRepository.isUsernameAvailable(normalized, currentUserId)
                .onSuccess { available ->
                    _usernameAvailability.value = if (available) {
                        UsernameAvailability.AVAILABLE
                    } else {
                        UsernameAvailability.TAKEN
                    }
                }
                .onFailure {
                    _usernameAvailability.value = UsernameAvailability.ERROR
                }
        }
    }

    fun resetUsernameAvailability() {
        _usernameAvailability.value = UsernameAvailability.IDLE
    }

    fun clearActionError() {
        _actionError.value = null
    }

    fun clearUploadedAvatar() {
        _uploadedAvatarUrl.value = null
        _avatarUploadProgress.value = null
    }

    fun uploadAvatar(context: Context, imageUri: Uri) {
        viewModelScope.launch {
            _actionError.value = null
            _avatarUploadProgress.value = 0f
            storageRepository.uploadProfileAvatar(context, imageUri).collect { state ->
                when (state) {
                    is StorageUploadState.Progress -> {
                        _avatarUploadProgress.value = state.fraction
                    }
                    is StorageUploadState.Success -> {
                        _avatarUploadProgress.value = null
                        _uploadedAvatarUrl.value = state.downloadUrl
                    }
                    is StorageUploadState.Error -> {
                        _avatarUploadProgress.value = null
                        _actionError.value = state.message
                    }
                }
            }
        }
    }

    fun saveProfile(
        currentUsername: String,
        newUsername: String,
        currentPhoneNumber: String = "",
        newPhoneNumber: String = "",
        displayName: String,
        bio: String,
        photoUrl: String?,
        clearPhoto: Boolean = false,
        showOnlineStatus: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            _actionError.value = null
            userRepository.saveUserProfileSetup(
                userId = currentUserId,
                currentUsername = currentUsername,
                newUsername = newUsername,
                currentPhoneNumber = currentPhoneNumber,
                newPhoneNumber = newPhoneNumber,
                displayName = displayName,
                bio = bio,
                photoUrl = photoUrl,
                clearPhoto = clearPhoto,
                showOnlineStatus = showOnlineStatus
            ).onSuccess {
                _isSaving.value = false
                _uploadedAvatarUrl.value = null
                onSuccess()
            }.onFailure { error ->
                _isSaving.value = false
                _actionError.value = error.localizedMessage ?: "Could not save profile"
            }
        }
    }

    fun searchUserByUsernameOrMataanId(rawQuery: String) {
        if (rawQuery.trim().isBlank()) {
            _userLookupState.value = UserLookupState.Idle
            return
        }
        viewModelScope.launch {
            _userLookupState.value = UserLookupState.Searching
            userRepository.findUserByUsernameOrMataanId(rawQuery)
                .onSuccess { peer ->
                    _userLookupState.value = if (peer != null) {
                        UserLookupState.Found(peer)
                    } else {
                        UserLookupState.NotFound
                    }
                }
                .onFailure { error ->
                    _userLookupState.value = UserLookupState.Error(
                        error.localizedMessage ?: "Search failed"
                    )
                }
        }
    }

    fun resetUserLookup() {
        _userLookupState.value = UserLookupState.Idle
    }

    fun startChatWithPeer(
        currentUser: UserProfile,
        peer: PublicProfile,
        onChatReady: (chatId: String, peerId: String) -> Unit
    ) {
        viewModelScope.launch {
            _actionError.value = null
            chatRepository.getOrCreateConversation(currentUser, peer)
                .onSuccess { chatId ->
                    onChatReady(chatId, peer.userId)
                }
                .onFailure { error ->
                    _actionError.value = error.localizedMessage ?: "Could not open chat"
                }
        }
    }

    fun setOnline(online: Boolean) {
        viewModelScope.launch {
            userRepository.updatePresence(currentUserId, online)
        }
    }

    suspend fun markOfflineSuspend() {
        userRepository.updatePresence(currentUserId, false)
    }

    fun updateShowOnlineStatus(show: Boolean) {
        viewModelScope.launch {
            userRepository.updateShowOnlineStatus(currentUserId, show)
                .onFailure { error ->
                    _actionError.value = error.localizedMessage ?: "Failed to update privacy setting"
                }
        }
    }

    suspend fun deleteAccountDataSuspend(
        username: String,
        mataanId: String,
        phoneNumber: String = ""
    ): Result<Unit> {
        return userRepository.deleteUserAccountData(currentUserId, username, mataanId, phoneNumber)
    }

    private companion object {
        const val TAG = "MainSessionVM"
    }
}
