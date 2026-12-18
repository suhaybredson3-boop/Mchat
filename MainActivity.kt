package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.findComponentActivity
import com.example.auth.signOut
import com.example.data.model.ChatConversation
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
import com.example.data.preferences.AppLanguage
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.StorageRepository
import com.example.data.repository.UserRepository
import com.example.ui.components.MataanSplashOverlay
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.EditProfileScreen
import com.example.ui.screens.MainShellScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MataanChatTheme
import com.example.ui.viewmodel.ChatViewModel
import com.example.ui.viewmodel.MainSessionViewModel
import com.example.ui.viewmodel.SettingsPreferencesViewModel
import com.example.ui.viewmodel.UiState
import com.example.ui.viewmodel.UserLookupState
import com.example.ui.viewmodel.UsernameAvailability
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.Locale
import kotlinx.coroutines.delay

object Routes {
    const val MAIN_SHELL = "main_shell"
    const val SETTINGS = "settings"
    const val EDIT_PROFILE = "edit_profile"
    const val CHAT = "chat/{chatId}/{peerId}"

    fun chatRoute(chatId: String, peerId: String): String =
        "chat/${Uri.encode(chatId)}/${Uri.encode(peerId)}"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MataanAppRoot()
        }
    }
}

@Composable
fun MataanAppRoot() {
    val prefsViewModel: SettingsPreferencesViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                SettingsPreferencesViewModel(UserPreferencesRepository(app))
            }
        }
    )
    val prefs by prefsViewModel.preferences.collectAsStateWithLifecycle()

    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val localizedSetup = remember(prefs.language, baseContext, baseConfig) {
        createLocalizedContext(baseContext, baseConfig, prefs.language)
    }

    CompositionLocalProvider(
        LocalContext provides localizedSetup.first,
        LocalConfiguration provides localizedSetup.second,
        LocalLayoutDirection provides if (prefs.language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        MataanChatTheme(
            themeMode = prefs.themeMode,
            isArabic = prefs.language == AppLanguage.ARABIC
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                MataanAuthGate(
                    selectedLanguage = prefs.language,
                    selectedTheme = prefs.themeMode,
                    onLanguageSelected = prefsViewModel::setLanguage,
                    onThemeSelected = prefsViewModel::setThemeMode
                )
            }
        }
    }
}

private class LocalizedActivityContextWrapper(
    base: Context,
    private val localizedConfigContext: Context
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedConfigContext.resources
    override fun getAssets(): AssetManager = localizedConfigContext.assets
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        localizedConfigContext.createConfigurationContext(overrideConfiguration)
}

internal fun createLocalizedContext(
    baseContext: Context,
    baseConfig: Configuration,
    language: AppLanguage
): Pair<Context, Configuration> {
    val locale = Locale.forLanguageTag(language.code)
    Locale.setDefault(locale)
    val config = Configuration(baseConfig).apply {
        setLocale(locale)
        setLayoutDirection(locale)
    }
    val localizedConfigContext = baseContext.createConfigurationContext(config)
    val wrappedContext = LocalizedActivityContextWrapper(
        base = baseContext,
        localizedConfigContext = localizedConfigContext
    )
    return wrappedContext to config
}

@Composable
private fun MataanAuthGate(
    selectedLanguage: AppLanguage,
    selectedTheme: com.example.ui.theme.ThemeMode,
    onLanguageSelected: (AppLanguage) -> Unit,
    onThemeSelected: (com.example.ui.theme.ThemeMode) -> Unit
) {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val context = LocalContext.current
    val activity = (LocalActivity.current as? ComponentActivity) ?: context.findComponentActivity()
    val scope = rememberCoroutineScope()
    val credentialManager = remember(activity ?: context) {
        CredentialManager.create(activity ?: context)
    }
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(activity) {
        attemptAutoSignIn(
            activity = activity,
            credentialManager = credentialManager,
            onAuthSuccess = {},
            onUnauthenticated = {},
            scope = scope
        )
        delay(650L)
        showSplash = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                selectedLanguage = selectedLanguage,
                onLanguageSelected = onLanguageSelected,
                onAuthSuccess = {},
                activity = activity
            )
        } else {
            val uid = user.uid
            key(uid) {
                AuthenticatedAppContent(
                    firebaseUser = user,
                    currentUserId = uid,
                    selectedLanguage = selectedLanguage,
                    selectedTheme = selectedTheme,
                    onLanguageSelected = onLanguageSelected,
                    onThemeSelected = onThemeSelected
                )
            }
        }

        MataanSplashOverlay(visible = showSplash)
    }
}

@Composable
private fun AuthenticatedAppContent(
    firebaseUser: FirebaseUser,
    currentUserId: String,
    selectedLanguage: AppLanguage,
    selectedTheme: com.example.ui.theme.ThemeMode,
    onLanguageSelected: (AppLanguage) -> Unit,
    onThemeSelected: (com.example.ui.theme.ThemeMode) -> Unit
) {
    val sessionViewModel: MainSessionViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                MainSessionViewModel(
                    userRepository = UserRepository(db),
                    chatRepository = ChatRepository(db),
                    storageRepository = StorageRepository(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val profileState by sessionViewModel.profileState.collectAsStateWithLifecycle()
    val chatsState by sessionViewModel.chatsState.collectAsStateWithLifecycle()
    val peerProfiles by sessionViewModel.peerProfilesState.collectAsStateWithLifecycle()
    val usernameAvailability by sessionViewModel.usernameAvailability.collectAsStateWithLifecycle()
    val isSaving by sessionViewModel.isSaving.collectAsStateWithLifecycle()
    val actionError by sessionViewModel.actionError.collectAsStateWithLifecycle()
    val avatarUploadProgress by sessionViewModel.avatarUploadProgress.collectAsStateWithLifecycle()
    val uploadedAvatarUrl by sessionViewModel.uploadedAvatarUrl.collectAsStateWithLifecycle()
    val userLookupState by sessionViewModel.userLookupState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val activity = (LocalActivity.current as? ComponentActivity) ?: context.findComponentActivity()
    val scope = rememberCoroutineScope()
    val credentialManager = remember(activity ?: context) {
        CredentialManager.create(activity ?: context)
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Ensure profile exists in Firestore upon authentication
    LaunchedEffect(currentUserId) {
        sessionViewModel.bootstrapProfile(firebaseUser)
    }

    // Track real online/last-seen presence with Android lifecycle
    DisposableEffect(lifecycleOwner, currentUserId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> sessionViewModel.setOnline(true)
                Lifecycle.Event.ON_STOP -> sessionViewModel.setOnline(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    when (val state = profileState) {
        is UiState.Loading -> {
            LoadingProfileScreen()
        }
        is UiState.Error -> {
            ErrorProfileScreen(
                message = state.message,
                onRetry = { sessionViewModel.bootstrapProfile(firebaseUser) }
            )
        }
        is UiState.Success -> {
            val profile = state.data
            if (profile == null) {
                LoadingProfileScreen()
            } else if (!profile.profileCompleted) {
                ProfileSetupScreen(
                    profile = profile,
                    usernameAvailability = usernameAvailability,
                    isSaving = isSaving,
                    actionError = actionError,
                    avatarUploadProgress = avatarUploadProgress,
                    uploadedAvatarUrl = uploadedAvatarUrl,
                    onPickAvatar = { uri -> sessionViewModel.uploadAvatar(context, uri) },
                    onClearUploadedAvatar = sessionViewModel::clearUploadedAvatar,
                    onCheckUsername = { candidate ->
                        sessionViewModel.checkUsername(candidate, profile.username)
                    },
                    onResetUsernameAvailability = sessionViewModel::resetUsernameAvailability,
                    onSaveProfile = { displayName, username, phoneNumber, bio, photoUrl, clearPhoto ->
                        sessionViewModel.saveProfile(
                            currentUsername = profile.username,
                            newUsername = username,
                            currentPhoneNumber = profile.phoneNumber,
                            newPhoneNumber = phoneNumber,
                            displayName = displayName,
                            bio = bio,
                            photoUrl = photoUrl,
                            clearPhoto = clearPhoto,
                            showOnlineStatus = profile.showOnlineStatus
                        )
                    },
                    onSkipSetup = {
                        sessionViewModel.saveProfile(
                            currentUsername = profile.username,
                            newUsername = "",
                            currentPhoneNumber = profile.phoneNumber,
                            newPhoneNumber = profile.phoneNumber,
                            displayName = UserRepository.DEFAULT_DISPLAY_NAME,
                            bio = "",
                            photoUrl = null,
                            clearPhoto = false,
                            showOnlineStatus = profile.showOnlineStatus
                        )
                    }
                )
            } else {
                AuthenticatedNavigation(
                    profile = profile,
                    chatsState = chatsState,
                    peerProfiles = peerProfiles,
                    userLookupState = userLookupState,
                    sessionViewModel = sessionViewModel,
                    usernameAvailability = usernameAvailability,
                    isSaving = isSaving,
                    actionError = actionError,
                    avatarUploadProgress = avatarUploadProgress,
                    uploadedAvatarUrl = uploadedAvatarUrl,
                    selectedLanguage = selectedLanguage,
                    selectedTheme = selectedTheme,
                    onLanguageSelected = onLanguageSelected,
                    onThemeSelected = onThemeSelected,
                    onSignOut = {
                        signOut(
                            credentialManager = credentialManager,
                            scope = scope,
                            beforeSignOut = { sessionViewModel.markOfflineSuspend() }
                        )
                    },
                    onDeleteAccountData = {
                        signOut(
                            credentialManager = credentialManager,
                            scope = scope,
                            beforeSignOut = {
                                sessionViewModel.deleteAccountDataSuspend(
                                    username = profile.username,
                                    mataanId = profile.mataanId,
                                    phoneNumber = profile.phoneNumber
                                )
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedNavigation(
    profile: UserProfile,
    chatsState: UiState<List<ChatConversation>>,
    peerProfiles: Map<String, PublicProfile>,
    userLookupState: UserLookupState,
    sessionViewModel: MainSessionViewModel,
    usernameAvailability: UsernameAvailability,
    isSaving: Boolean,
    actionError: String?,
    avatarUploadProgress: Float?,
    uploadedAvatarUrl: String?,
    selectedLanguage: AppLanguage,
    selectedTheme: com.example.ui.theme.ThemeMode,
    onLanguageSelected: (AppLanguage) -> Unit,
    onThemeSelected: (com.example.ui.theme.ThemeMode) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccountData: () -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val savedMsg = stringResource(R.string.profile_saved)

    LaunchedEffect(actionError) {
        if (!actionError.isNullOrBlank()) {
            val currentRoute = navController.currentBackStackEntry?.destination?.route
            if (currentRoute == Routes.MAIN_SHELL) {
                Toast.makeText(context, actionError, Toast.LENGTH_LONG).show()
                sessionViewModel.clearActionError()
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.MAIN_SHELL
    ) {
        composable(Routes.MAIN_SHELL) {
            MainShellScreen(
                profile = profile,
                chatsState = chatsState,
                peerProfiles = peerProfiles,
                userLookupState = userLookupState,
                onSearchUser = sessionViewModel::searchUserByUsernameOrMataanId,
                onResetUserLookup = sessionViewModel::resetUserLookup,
                onStartChatWithPeer = { peer ->
                    sessionViewModel.startChatWithPeer(profile, peer) { chatId, peerId ->
                        navController.navigate(Routes.chatRoute(chatId, peerId))
                    }
                },
                onOpenChat = { chatId, peerId ->
                    navController.navigate(Routes.chatRoute(chatId, peerId))
                },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenEditProfile = {
                    sessionViewModel.clearActionError()
                    sessionViewModel.clearUploadedAvatar()
                    navController.navigate(Routes.EDIT_PROFILE)
                },
                onSignOut = onSignOut
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                profile = profile,
                selectedLanguage = selectedLanguage,
                selectedTheme = selectedTheme,
                onLanguageSelected = onLanguageSelected,
                onThemeSelected = onThemeSelected,
                onToggleShowOnlineStatus = sessionViewModel::updateShowOnlineStatus,
                onEditProfile = {
                    sessionViewModel.clearActionError()
                    sessionViewModel.clearUploadedAvatar()
                    navController.navigate(Routes.EDIT_PROFILE)
                },
                onSignOut = onSignOut,
                onDeleteAccountData = onDeleteAccountData,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.EDIT_PROFILE) {
            EditProfileScreen(
                profile = profile,
                usernameAvailability = usernameAvailability,
                isSaving = isSaving,
                actionError = actionError,
                avatarUploadProgress = avatarUploadProgress,
                uploadedAvatarUrl = uploadedAvatarUrl,
                onPickAvatar = { uri -> sessionViewModel.uploadAvatar(context, uri) },
                onClearUploadedAvatar = sessionViewModel::clearUploadedAvatar,
                onCheckUsername = { candidate ->
                    sessionViewModel.checkUsername(candidate, profile.username)
                },
                onResetUsernameAvailability = sessionViewModel::resetUsernameAvailability,
                onSaveProfile = { displayName, username, phoneNumber, bio, photoUrl, clearPhoto ->
                    sessionViewModel.saveProfile(
                        currentUsername = profile.username,
                        newUsername = username,
                        currentPhoneNumber = profile.phoneNumber,
                        newPhoneNumber = phoneNumber,
                        displayName = displayName,
                        bio = bio,
                        photoUrl = photoUrl,
                        clearPhoto = clearPhoto,
                        showOnlineStatus = profile.showOnlineStatus,
                        onSuccess = {
                            Toast.makeText(context, savedMsg, Toast.LENGTH_SHORT).show()
                            navController.popBackStack()
                        }
                    )
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.CHAT,
            arguments = listOf(
                navArgument("chatId") { type = NavType.StringType },
                navArgument("peerId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val chatId = backStackEntry.arguments?.getString("chatId").orEmpty()
            val peerId = backStackEntry.arguments?.getString("peerId").orEmpty()
            val chatViewModel: ChatViewModel = viewModel(
                key = "${profile.userId}_$chatId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        ChatViewModel(
                            chatRepository = ChatRepository(db),
                            userRepository = UserRepository(db),
                            storageRepository = StorageRepository(),
                            chatId = chatId,
                            peerId = peerId,
                            currentUserId = profile.userId
                        )
                    }
                }
            )

            val chat by chatViewModel.chatState.collectAsStateWithLifecycle()
            val peerProfile by chatViewModel.peerProfileState.collectAsStateWithLifecycle()
            val messagesState by chatViewModel.messagesState.collectAsStateWithLifecycle()
            val uploadProgress by chatViewModel.uploadProgress.collectAsStateWithLifecycle()
            val chatError by chatViewModel.chatError.collectAsStateWithLifecycle()

            ChatScreen(
                currentUser = profile,
                chat = chat,
                peerProfile = peerProfile,
                messagesState = messagesState,
                uploadProgress = uploadProgress,
                chatError = chatError,
                onClearError = chatViewModel::clearError,
                onInputChanged = chatViewModel::onInputChanged,
                onSendText = { conv, body, reply ->
                    chatViewModel.sendTextMessage(conv, profile, body, reply)
                },
                onSendMedia = { conv, uri, type, caption, reply ->
                    chatViewModel.sendMediaAttachment(context, conv, profile, uri, type, caption, reply)
                },
                onSendVoice = { conv, file, durationMs, reply ->
                    chatViewModel.sendVoiceMessage(conv, profile, file, durationMs, reply)
                },
                onMarkRead = chatViewModel::markRead,
                onToggleReaction = chatViewModel::toggleReaction,
                onDeleteMessage = chatViewModel::deleteOwnMessage,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

@Composable
private fun LoadingProfileScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.loading_profile),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorProfileScreen(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.error_loading_profile),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text(stringResource(R.string.btn_retry))
        }
    }
}
