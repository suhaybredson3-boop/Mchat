package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.UserProfile
import com.example.ui.viewmodel.UsernameAvailability

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    profile: UserProfile,
    usernameAvailability: UsernameAvailability,
    isSaving: Boolean,
    actionError: String?,
    avatarUploadProgress: Float?,
    uploadedAvatarUrl: String?,
    onPickAvatar: (Uri) -> Unit,
    onClearUploadedAvatar: () -> Unit,
    onCheckUsername: (String) -> Unit,
    onResetUsernameAvailability: () -> Unit,
    onSaveProfile: (displayName: String, username: String, phoneNumber: String, bio: String, photoUrl: String?, clearPhoto: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.edit_profile_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("edit_profile_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                ProfileEditorForm(
                    profile = profile,
                    usernameAvailability = usernameAvailability,
                    isSaving = isSaving,
                    actionError = actionError,
                    avatarUploadProgress = avatarUploadProgress,
                    uploadedAvatarUrl = uploadedAvatarUrl,
                    submitLabel = stringResource(R.string.btn_save_changes),
                    onPickAvatar = onPickAvatar,
                    onClearUploadedAvatar = onClearUploadedAvatar,
                    onCheckUsername = onCheckUsername,
                    onResetUsernameAvailability = onResetUsernameAvailability,
                    onSubmit = onSaveProfile
                )
            }
        }
    }
}
