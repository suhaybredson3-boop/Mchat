package com.example.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ChatMessage
import com.example.data.model.DeliveryState
import com.example.data.model.MessageType
import com.example.ui.theme.IncomingBubbleDark
import com.example.ui.theme.IncomingBubbleLight
import com.example.ui.theme.MataanPrimary
import com.example.ui.theme.OutgoingBubbleDark
import com.example.ui.theme.OutgoingBubbleLight
import java.text.SimpleDateFormat
import java.util.Locale

val QUICK_REACTION_EMOJIS = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatMessageBubble(
    message: ChatMessage,
    myUid: String,
    peerDisplayName: String,
    onReply: (ChatMessage) -> Unit,
    onCopy: (String) -> Unit,
    onToggleReaction: (ChatMessage, String) -> Unit,
    onDelete: (String) -> Unit,
    onOpenImage: (String) -> Unit,
    onOpenExternalUrl: (url: String, mimeType: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val isOutgoing = message.senderId == myUid
    val isDark = isSystemInDarkTheme() && MaterialTheme.colorScheme.background.red < 0.2f
    val bubbleColor = when {
        isOutgoing && isDark -> OutgoingBubbleDark
        isOutgoing -> OutgoingBubbleLight
        isDark -> IncomingBubbleDark
        else -> IncomingBubbleLight
    }
    val bubbleShape = if (isOutgoing) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    }

    var menuExpanded by remember { mutableStateOf(false) }

    val timeLabel = remember(message.createdAt) {
        val date = message.createdAt?.toDate() ?: return@remember "…"
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    }

    val messageType = MessageType.fromRaw(message.messageType)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start
    ) {
        Box {
            Surface(
                color = bubbleColor,
                shape = bubbleShape,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .widthIn(min = 96.dp, max = 300.dp)
                    .clip(bubbleShape)
                    .combinedClickable(
                        onClick = {
                            when {
                                message.deleted -> Unit
                                messageType == MessageType.IMAGE && !message.attachmentUrl.isNullOrBlank() ->
                                    onOpenImage(message.attachmentUrl)
                                (messageType == MessageType.VIDEO || messageType == MessageType.DOCUMENT) &&
                                    !message.attachmentUrl.isNullOrBlank() ->
                                    onOpenExternalUrl(message.attachmentUrl, message.attachmentMimeType)
                                else -> menuExpanded = true
                            }
                        },
                        onLongClick = {
                            if (!message.deleted) {
                                menuExpanded = true
                            }
                        }
                    )
                    .testTag("message_bubble_${message.id}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!message.deleted && !message.replyToMessageId.isNullOrBlank()) {
                        val replyAuthor = if (message.replyToSenderId == myUid) {
                            stringResource(R.string.you_label)
                        } else {
                            peerDisplayName
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(28.dp)
                                        .background(MataanPrimary, RoundedCornerShape(2.dp))
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = replyAuthor,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MataanPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = message.replyToText.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (message.deleted) {
                        Text(
                            text = stringResource(R.string.msg_deleted_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        when (messageType) {
                            MessageType.IMAGE -> {
                                if (!message.attachmentUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = message.attachmentUrl,
                                        contentDescription = message.attachmentName ?: stringResource(R.string.attach_image),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                            }

                            MessageType.VIDEO -> {
                                AttachmentCardContent(
                                    icon = Icons.Filled.Videocam,
                                    title = message.attachmentName ?: stringResource(R.string.play_video),
                                    subtitle = formatSizeOrAction(
                                        sizeBytes = message.attachmentSizeBytes,
                                        fallback = stringResource(R.string.play_video)
                                    )
                                )
                            }

                            MessageType.DOCUMENT -> {
                                AttachmentCardContent(
                                    icon = Icons.Filled.Description,
                                    title = message.attachmentName ?: stringResource(R.string.attach_document),
                                    subtitle = formatSizeOrAction(
                                        sizeBytes = message.attachmentSizeBytes,
                                        fallback = stringResource(R.string.open_attachment)
                                    )
                                )
                            }

                            MessageType.VOICE -> {
                                if (!message.attachmentUrl.isNullOrBlank()) {
                                    VoicePlayerRow(
                                        audioUrl = message.attachmentUrl,
                                        durationMs = message.durationMs
                                    )
                                }
                            }

                            MessageType.TEXT, MessageType.NONE -> Unit
                        }

                        if (message.text.isNotBlank()) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isOutgoing && !message.deleted) {
                            val state = DeliveryState.fromRaw(message.deliveryState)
                            val checkIcon = if (state == DeliveryState.SENT) {
                                Icons.Filled.Done
                            } else {
                                Icons.Filled.DoneAll
                            }
                            val checkTint = if (state == DeliveryState.READ) {
                                MataanPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Icon(
                                imageVector = checkIcon,
                                contentDescription = state.raw,
                                tint = checkTint,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    QUICK_REACTION_EMOJIS.forEach { emoji ->
                        IconButton(
                            onClick = {
                                menuExpanded = false
                                onToggleReaction(message, emoji)
                            },
                            modifier = Modifier.testTag("react_${emoji}_${message.id}")
                        ) {
                            Text(text = emoji, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_reply)) },
                    leadingIcon = { Icon(Icons.Filled.Reply, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onReply(message)
                    },
                    modifier = Modifier.testTag("reply_menu_${message.id}")
                )
                if (message.text.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_copy)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onCopy(message.text)
                        },
                        modifier = Modifier.testTag("copy_menu_${message.id}")
                    )
                }
                if (isOutgoing && !message.deleted) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.action_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete(message.id)
                        },
                        modifier = Modifier.testTag("delete_menu_${message.id}")
                    )
                }
            }
        }

        if (!message.deleted && message.reactions.isNotEmpty()) {
            val groupedReactions = remember(message.reactions) {
                message.reactions.values.groupingBy { it }.eachCount()
            }
            Spacer(modifier = Modifier.height(2.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                groupedReactions.forEach { (emoji, count) ->
                    val reactedByMe = message.reactions[myUid] == emoji
                    Surface(
                        onClick = { onToggleReaction(message, emoji) },
                        color = if (reactedByMe) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(12.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(text = emoji, style = MaterialTheme.typography.labelMedium)
                            if (count > 1) {
                                Text(
                                    text = count.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentCardContent(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun VoicePlayerRow(
    audioUrl: String,
    durationMs: Long?
) {
    var isPlaying by remember(audioUrl) { mutableStateOf(false) }
    var isPreparing by remember(audioUrl) { mutableStateOf(false) }
    var player by remember(audioUrl) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(audioUrl) {
        onDispose {
            runCatching {
                player?.stop()
                player?.release()
            }
            player = null
            isPlaying = false
            isPreparing = false
        }
    }

    val durationLabel = remember(durationMs) {
        val totalSec = ((durationMs ?: 0L) / 1000L).coerceAtLeast(0L)
        String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    val active = player
                    if (active != null) {
                        if (isPlaying) {
                            runCatching { active.pause() }
                            isPlaying = false
                        } else {
                            runCatching { active.start() }
                            isPlaying = true
                        }
                    } else if (!isPreparing) {
                        isPreparing = true
                        val mp = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .build()
                            )
                            setOnPreparedListener { ready ->
                                isPreparing = false
                                isPlaying = true
                                ready.start()
                            }
                            setOnCompletionListener {
                                isPlaying = false
                            }
                            setOnErrorListener { _, _, _ ->
                                isPreparing = false
                                isPlaying = false
                                true
                            }
                        }
                        player = mp
                        runCatching {
                            mp.setDataSource(audioUrl)
                            mp.prepareAsync()
                        }.onFailure {
                            isPreparing = false
                            isPlaying = false
                        }
                    }
                }
            ) {
                when {
                    isPreparing -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                    isPlaying -> Icon(
                        imageVector = Icons.Filled.Pause,
                        contentDescription = stringResource(R.string.play_video),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    else -> Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.play_video),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Icon(
                imageVector = Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )

            Text(
                text = durationLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
    }
}

@Composable
private fun formatSizeOrAction(sizeBytes: Long?, fallback: String): String {
    val context = LocalContext.current
    return if (sizeBytes != null && sizeBytes > 0L) {
        Formatter.formatShortFileSize(context, sizeBytes)
    } else {
        fallback
    }
}
