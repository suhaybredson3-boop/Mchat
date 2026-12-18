package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatConversation
import com.example.data.model.ChatMessage
import com.example.data.model.MessageType
import com.example.data.model.PublicProfile
import com.example.data.model.UserProfile
import com.example.ui.components.ChatMessageBubble
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatPresenceText
import com.example.ui.viewmodel.UiState
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BUILT_IN_EMOJIS = listOf(
    "😀", "😂", "😍", "🥰", "😊", "🙏", "👍", "👏",
    "❤️", "🔥", "🎉", "✨", "🤝", "💯", "🤔", "😢",
    "😮", "😎", "🥳", "🌟", "💬", "📷", "🎥", "🕌"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    currentUser: UserProfile,
    chat: ChatConversation?,
    peerProfile: PublicProfile?,
    messagesState: UiState<List<ChatMessage>>,
    uploadProgress: Float?,
    chatError: String?,
    onClearError: () -> Unit,
    onInputChanged: (Boolean) -> Unit,
    onSendText: (ChatConversation, String, ChatMessage?) -> Unit,
    onSendMedia: (ChatConversation, Uri, MessageType, String, ChatMessage?) -> Unit,
    onSendVoice: (ChatConversation, File, Long, ChatMessage?) -> Unit,
    onMarkRead: (ChatConversation, List<ChatMessage>) -> Unit,
    onToggleReaction: (ChatMessage, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var inputText by rememberSaveable(chat?.id) { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    var showEmojiTray by remember { mutableStateOf(false) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var fullscreenImageUrl by remember { mutableStateOf<String?>(null) }

    // Voice recording state
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingStartMs by remember { mutableLongStateOf(0L) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeRecordingFile by remember { mutableStateOf<File?>(null) }

    fun releaseRecorder(deleteFile: Boolean) {
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        if (deleteFile) {
            activeRecordingFile?.delete()
            activeRecordingFile = null
        }
        isRecordingVoice = false
        recordingElapsedMs = 0L
    }

    fun startVoiceRecording() {
        val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        val started = runCatching {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioEncodingBitRate(64_000)
            recorder.setAudioSamplingRate(22_050)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.prepare()
            recorder.start()
        }
        if (started.isSuccess) {
            activeRecorder = recorder
            activeRecordingFile = outFile
            recordingStartMs = System.currentTimeMillis()
            recordingElapsedMs = 0L
            isRecordingVoice = true
        } else {
            runCatching { recorder.release() }
            outFile.delete()
            Toast.makeText(
                context,
                started.exceptionOrNull()?.localizedMessage ?: "Recording failed",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(isRecordingVoice) {
        while (isRecordingVoice) {
            recordingElapsedMs = System.currentTimeMillis() - recordingStartMs
            delay(250L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onInputChanged(false)
            releaseRecorder(deleteFile = true)
        }
    }

    val micPermissionDeniedMsg = stringResource(R.string.mic_permission_denied)
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecording()
        } else {
            Toast.makeText(context, micPermissionDeniedMsg, Toast.LENGTH_LONG).show()
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val currentChat = chat ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val reply = replyingTo
            val caption = inputText.trim()
            inputText = ""
            replyingTo = null
            onSendMedia(currentChat, uri, MessageType.IMAGE, caption, reply)
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val currentChat = chat ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val reply = replyingTo
            val caption = inputText.trim()
            inputText = ""
            replyingTo = null
            onSendMedia(currentChat, uri, MessageType.VIDEO, caption, reply)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val currentChat = chat ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val reply = replyingTo
            val caption = inputText.trim()
            inputText = ""
            replyingTo = null
            onSendMedia(currentChat, uri, MessageType.DOCUMENT, caption, reply)
        }
    }

    val peerName = peerProfile?.displayName?.ifBlank { null }
        ?: chat?.peerDisplayName(currentUser.userId)
        ?: stringResource(R.string.app_name)
    val peerPhoto = peerProfile?.photoUrl?.ifBlank { null }
        ?: chat?.peerPhotoUrl(currentUser.userId)
    val isPeerTyping = chat?.isPeerTyping(currentUser.userId) == true

    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(chat, messages) {
        if (chat != null && messages.isNotEmpty()) {
            onMarkRead(chat, messages)
        }
    }

    val showScrollDownButton by remember {
        derivedStateOf {
            messages.isNotEmpty() &&
                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) < messages.lastIndex - 1
        }
    }

    val copiedMessageToast = stringResource(R.string.copied_message)

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("chat_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatar(
                            displayName = peerName,
                            photoUrl = peerPhoto,
                            size = 40.dp,
                            showOnlineBadge = peerProfile?.showOnlineStatus == true,
                            isOnline = peerProfile?.online == true
                        )
                        Column {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isPeerTyping) {
                                    stringResource(R.string.typing_indicator)
                                } else {
                                    formatPresenceText(
                                        online = peerProfile?.online == true,
                                        lastSeen = peerProfile?.lastSeen,
                                        showOnlineStatus = peerProfile?.showOnlineStatus == true
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPeerTyping || peerProfile?.online == true) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .navigationBarsPadding()
        ) {
            if (!chatError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = chatError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClearError) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.btn_cancel),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            if (uploadProgress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { uploadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            R.string.uploading_progress,
                            (uploadProgress * 100f).roundToInt()
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (messagesState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    is UiState.Error -> {
                        Text(
                            text = messagesState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                        )
                    }

                    is UiState.Success -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("chat_messages_list"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(messages, key = { it.id }) { msg ->
                                ChatMessageBubble(
                                    message = msg,
                                    myUid = currentUser.userId,
                                    peerDisplayName = peerName,
                                    onReply = { replyingTo = it },
                                    onCopy = { text ->
                                        clipboard.setText(AnnotatedString(text))
                                        Toast.makeText(context, copiedMessageToast, Toast.LENGTH_SHORT).show()
                                    },
                                    onToggleReaction = onToggleReaction,
                                    onDelete = onDeleteMessage,
                                    onOpenImage = { url -> fullscreenImageUrl = url },
                                    onOpenExternalUrl = { url, mime ->
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(url), mime ?: "*/*")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        try {
                                            context.startActivity(intent)
                                        } catch (_: ActivityNotFoundException) {
                                            val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            runCatching { context.startActivity(fallbackIntent) }
                                        }
                                    }
                                )
                            }
                        }

                        if (showScrollDownButton) {
                            SmallFloatingActionButton(
                                onClick = {
                                    scope.launch {
                                        if (messages.isNotEmpty()) {
                                            listState.animateScrollToItem(messages.lastIndex)
                                        }
                                    }
                                },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                                    .testTag("scroll_to_bottom_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "Scroll to latest"
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = replyingTo != null) {
                replyingTo?.let { reply ->
                    val author = if (reply.senderId == currentUser.userId) {
                        stringResource(R.string.you_label)
                    } else {
                        peerName
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(34.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.reply_to_label, author),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = reply.text.ifBlank { reply.attachmentName ?: reply.messageType },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { replyingTo = null }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.btn_cancel))
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showEmojiTray) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                        BUILT_IN_EMOJIS.chunked(8).forEach { rowEmojis ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                rowEmojis.forEach { emoji ->
                                    IconButton(
                                        onClick = {
                                            inputText += emoji
                                            onInputChanged(inputText.isNotBlank())
                                        }
                                    ) {
                                        Text(text = emoji, style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Message Composer / Voice Recording Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRecordingVoice) {
                    val elapsedSec = (recordingElapsedMs / 1000L).coerceAtLeast(0L)
                    val timeStr = String.format(Locale.US, "%d:%02d", elapsedSec / 60L, elapsedSec % 60L)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { releaseRecorder(deleteFile = true) },
                            modifier = Modifier.testTag("cancel_voice_recording_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.btn_cancel),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FiberManualRecord,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.voice_recording, timeStr),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = {
                                    val duration = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(500L)
                                    val recorded = activeRecordingFile
                                    releaseRecorder(deleteFile = false)
                                    val currentChat = chat
                                    if (currentChat != null && recorded != null && recorded.exists() && recorded.length() > 0L) {
                                        val reply = replyingTo
                                        replyingTo = null
                                        onSendVoice(currentChat, recorded, duration, reply)
                                    } else {
                                        recorded?.delete()
                                    }
                                },
                                modifier = Modifier.testTag("send_voice_recording_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send voice",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showEmojiTray = !showEmojiTray },
                            modifier = Modifier.testTag("emoji_toggle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEmotions,
                                contentDescription = "Emoji",
                                tint = if (showEmojiTray) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        OutlinedTextField(
                            value = inputText,
                            onValueChange = { next ->
                                if (next.length <= 4000) {
                                    inputText = next
                                    onInputChanged(next.isNotBlank())
                                }
                            },
                            placeholder = { Text(stringResource(R.string.message_input_hint)) },
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input")
                        )

                        Box {
                            IconButton(
                                onClick = { showAttachmentMenu = true },
                                enabled = chat != null && uploadProgress == null,
                                modifier = Modifier.testTag("attachment_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AttachFile,
                                    contentDescription = "Attach"
                                )
                            }
                            DropdownMenu(
                                expanded = showAttachmentMenu,
                                onDismissRequest = { showAttachmentMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.attach_image)) },
                                    leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                                    onClick = {
                                        showAttachmentMenu = false
                                        imagePickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.testTag("attach_image_option")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.attach_video)) },
                                    leadingIcon = { Icon(Icons.Filled.Videocam, contentDescription = null) },
                                    onClick = {
                                        showAttachmentMenu = false
                                        videoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    modifier = Modifier.testTag("attach_video_option")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.attach_document)) },
                                    leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) },
                                    onClick = {
                                        showAttachmentMenu = false
                                        documentPickerLauncher.launch(arrayOf("*/*"))
                                    },
                                    modifier = Modifier.testTag("attach_document_option")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(2.dp))

                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape
                        ) {
                            if (inputText.isNotBlank()) {
                                IconButton(
                                    onClick = {
                                        val currentChat = chat ?: return@IconButton
                                        val body = inputText
                                        val reply = replyingTo
                                        inputText = ""
                                        replyingTo = null
                                        showEmojiTray = false
                                        onSendText(currentChat, body, reply)
                                    },
                                    modifier = Modifier.testTag("send_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send",
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        if (chat == null || uploadProgress != null) return@IconButton
                                        val hasMic = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasMic) {
                                            startVoiceRecording()
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.testTag("record_voice_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Mic,
                                        contentDescription = "Voice message",
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (!fullscreenImageUrl.isNullOrBlank()) {
        Dialog(
            onDismissRequest = { fullscreenImageUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f))
                    .clickable { fullscreenImageUrl = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = fullscreenImageUrl,
                    contentDescription = stringResource(R.string.attach_image),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                )
                IconButton(
                    onClick = { fullscreenImageUrl = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.btn_cancel),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}
