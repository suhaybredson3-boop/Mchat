package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.UserProfile
import com.example.data.repository.UserRepository
import com.example.ui.components.UserAvatar
import com.example.ui.viewmodel.UsernameAvailability
import kotlin.math.roundToInt

@Composable
fun ProfileSetupScreen(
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
    onSkipSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.profile_setup_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.profile_setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(20.dp))

            ProfileEditorForm(
                profile = profile,
                usernameAvailability = usernameAvailability,
                isSaving = isSaving,
                actionError = actionError,
                avatarUploadProgress = avatarUploadProgress,
                uploadedAvatarUrl = uploadedAvatarUrl,
                submitLabel = stringResource(R.string.btn_save_continue),
                onPickAvatar = onPickAvatar,
                onClearUploadedAvatar = onClearUploadedAvatar,
                onCheckUsername = onCheckUsername,
                onResetUsernameAvailability = onResetUsernameAvailability,
                onSubmit = onSaveProfile,
                onSkip = onSkipSetup
            )
        }
    }
}

@Composable
fun ProfileEditorForm(
    profile: UserProfile,
    usernameAvailability: UsernameAvailability,
    isSaving: Boolean,
    actionError: String?,
    avatarUploadProgress: Float?,
    uploadedAvatarUrl: String?,
    submitLabel: String,
    onPickAvatar: (Uri) -> Unit,
    onClearUploadedAvatar: () -> Unit,
    onCheckUsername: (String) -> Unit,
    onResetUsernameAvailability: () -> Unit,
    onSubmit: (displayName: String, username: String, phoneNumber: String, bio: String, photoUrl: String?, clearPhoto: Boolean) -> Unit,
    onSkip: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.copied_id)

    var displayName by rememberSaveable(profile.userId) { mutableStateOf(profile.displayName) }
    var username by rememberSaveable(profile.userId) { mutableStateOf(profile.username) }
    var phoneNumber by rememberSaveable(profile.userId) { mutableStateOf(profile.phoneNumber) }
    var bio by rememberSaveable(profile.userId) {
        mutableStateOf(profile.bio.ifBlank { context.getString(R.string.hint_bio) })
    }
    var localPreviewUri by remember { mutableStateOf<Uri?>(null) }
    var photoCleared by rememberSaveable(profile.userId) { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            photoCleared = false
            localPreviewUri = uri
            onPickAvatar(uri)
        }
    }

    val effectivePhotoModel: String? = when {
        photoCleared -> null
        !uploadedAvatarUrl.isNullOrBlank() -> uploadedAvatarUrl
        localPreviewUri != null -> localPreviewUri.toString()
        else -> profile.photoUrl
    }

    val normalizedUsername = username.trim().lowercase()
    val isUsernameEmptyOrValid = normalizedUsername.isEmpty() ||
        UserRepository.USERNAME_REGEX.matches(normalizedUsername)
    val normalizedPhoneDigits = UserRepository.normalizePhoneDigits(phoneNumber)
    val isPhoneEmptyOrValid = phoneNumber.trim().isEmpty() ||
        UserRepository.PHONE_DIGITS_REGEX.matches(normalizedPhoneDigits)
    val isUploadingAvatar = avatarUploadProgress != null

    LaunchedEffect(profile.userId) {
        if (normalizedUsername.isNotEmpty() && UserRepository.USERNAME_REGEX.matches(normalizedUsername)) {
            onCheckUsername(normalizedUsername)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        UserAvatar(
            displayName = displayName.ifBlank { UserRepository.DEFAULT_DISPLAY_NAME },
            photoUrl = effectivePhotoModel,
            size = 92.dp,
            showOnlineBadge = true,
            isOnline = true
        )

        if (avatarUploadProgress != null) {
            Column(
                modifier = Modifier.fillMaxWidth(0.75f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LinearProgressIndicator(
                    progress = { avatarUploadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(
                        R.string.uploading_progress,
                        (avatarUploadProgress * 100f).roundToInt()
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isUploadingAvatar && !isSaving,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("upload_avatar_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AddAPhoto,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.btn_upload_photo))
            }

            if (!effectivePhotoModel.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        photoCleared = true
                        localPreviewUri = null
                        onClearUploadedAvatar()
                    },
                    enabled = !isUploadingAvatar && !isSaving,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("remove_avatar_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.btn_remove_photo),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // Unique MATAAN ID badge card
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.label_mataan_id),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = profile.mataanId,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(profile.mataanId))
                        Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("copy_mataan_id_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.label_mataan_id),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        OutlinedTextField(
            value = displayName,
            onValueChange = { if (it.length <= 60) displayName = it },
            label = { Text(stringResource(R.string.label_display_name)) },
            placeholder = { Text(UserRepository.DEFAULT_DISPLAY_NAME) },
            leadingIcon = {
                Icon(Icons.Filled.Person, contentDescription = null)
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_display_name_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = username,
                onValueChange = { raw ->
                    val filtered = raw.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(24)
                    username = filtered
                    onResetUsernameAvailability()
                },
                label = { Text(stringResource(R.string.label_username)) },
                placeholder = { Text(stringResource(R.string.hint_username)) },
                leadingIcon = {
                    Icon(Icons.Filled.AlternateEmail, contentDescription = null)
                },
                trailingIcon = {
                    when (usernameAvailability) {
                        UsernameAvailability.CHECKING -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        UsernameAvailability.AVAILABLE -> Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        UsernameAvailability.TAKEN, UsernameAvailability.INVALID -> Icon(
                            Icons.Filled.Error,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        else -> Unit
                    }
                },
                supportingText = {
                    val supportText = when (usernameAvailability) {
                        UsernameAvailability.AVAILABLE -> stringResource(R.string.username_available)
                        UsernameAvailability.TAKEN -> stringResource(R.string.username_taken)
                        UsernameAvailability.CHECKING -> stringResource(R.string.username_checking)
                        else -> stringResource(R.string.username_optional_hint)
                    }
                    Text(
                        text = supportText,
                        color = when (usernameAvailability) {
                            UsernameAvailability.AVAILABLE -> MaterialTheme.colorScheme.primary
                            UsernameAvailability.TAKEN, UsernameAvailability.INVALID -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                },
                isError = usernameAvailability == UsernameAvailability.TAKEN ||
                    usernameAvailability == UsernameAvailability.INVALID ||
                    (normalizedUsername.isNotEmpty() && !isUsernameEmptyOrValid),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("profile_username_input")
            )

            OutlinedButton(
                onClick = { onCheckUsername(username) },
                enabled = normalizedUsername.isNotEmpty() &&
                    UserRepository.USERNAME_REGEX.matches(normalizedUsername) &&
                    usernameAvailability != UsernameAvailability.CHECKING,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .height(48.dp)
                    .testTag("check_username_button")
            ) {
                Text(stringResource(R.string.btn_check_username))
            }
        }

        OutlinedTextField(
            value = phoneNumber,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() || it in "+- ()" }.take(22)
                phoneNumber = filtered
            },
            label = { Text(stringResource(R.string.label_phone_number)) },
            placeholder = { Text(stringResource(R.string.hint_phone_number)) },
            leadingIcon = {
                Icon(Icons.Filled.Phone, contentDescription = null)
            },
            supportingText = {
                Text(
                    text = if (!isPhoneEmptyOrValid) {
                        stringResource(R.string.phone_invalid)
                    } else {
                        stringResource(R.string.phone_rules)
                    },
                    color = if (!isPhoneEmptyOrValid) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            },
            isError = !isPhoneEmptyOrValid,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_phone_input")
        )

        OutlinedTextField(
            value = bio,
            onValueChange = { if (it.length <= 160) bio = it },
            label = { Text(stringResource(R.string.label_bio)) },
            placeholder = { Text(stringResource(R.string.hint_bio)) },
            minLines = 2,
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_bio_input")
        )

        if (!actionError.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = actionError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = {
                val chosenUrl = when {
                    photoCleared -> null
                    !uploadedAvatarUrl.isNullOrBlank() -> uploadedAvatarUrl
                    else -> profile.photoUrl
                }
                onSubmit(displayName, username, phoneNumber, bio, chosenUrl, photoCleared)
            },
            enabled = !isSaving && !isUploadingAvatar && isUsernameEmptyOrValid &&
                isPhoneEmptyOrValid && usernameAvailability != UsernameAvailability.TAKEN,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_profile_button")
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = submitLabel,
                style = MaterialTheme.typography.labelLarge
            )
        }

        if (onSkip != null) {
            TextButton(
                onClick = onSkip,
                enabled = !isSaving && !isUploadingAvatar,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("skip_profile_setup_button")
            ) {
                Text(stringResource(R.string.btn_skip_step))
            }
        }
    }
}
