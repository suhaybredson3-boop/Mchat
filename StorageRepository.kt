package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.storage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

sealed interface StorageUploadState {
    data class Progress(val fraction: Float) : StorageUploadState
    data class Success(
        val downloadUrl: String,
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long
    ) : StorageUploadState

    data class Error(
        val message: String,
        val storageNotEnabled: Boolean = false
    ) : StorageUploadState
}

class StorageRepository(
    private val storage: FirebaseStorage = Firebase.storage,
    private val auth: FirebaseAuth = Firebase.auth
) {
    fun uploadProfileAvatar(context: Context, imageUri: Uri): Flow<StorageUploadState> =
        uploadUri(
            context = context,
            uri = imageUri,
            maxBytes = MAX_AVATAR_BYTES,
            defaultMimeType = "image/jpeg",
            buildPath = { uid, safeName ->
                "avatars/$uid/profile_${System.currentTimeMillis()}_$safeName"
            }
        )

    fun uploadChatAttachment(
        context: Context,
        chatId: String,
        uri: Uri,
        isVideo: Boolean = false,
        defaultMimeType: String = "application/octet-stream"
    ): Flow<StorageUploadState> =
        uploadUri(
            context = context,
            uri = uri,
            maxBytes = if (isVideo) MAX_VIDEO_BYTES else MAX_ATTACHMENT_BYTES,
            defaultMimeType = defaultMimeType,
            buildPath = { uid, safeName ->
                "chats/$chatId/$uid/${System.currentTimeMillis()}_$safeName"
            }
        )

    fun uploadVoiceFile(
        chatId: String,
        file: File
    ): Flow<StorageUploadState> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            trySend(StorageUploadState.Error("You must be signed in before uploading voice notes."))
            close()
            return@callbackFlow
        }
        if (!file.exists() || file.length() <= 0L) {
            trySend(StorageUploadState.Error("Voice recording file is empty."))
            close()
            return@callbackFlow
        }
        if (file.length() > MAX_ATTACHMENT_BYTES) {
            trySend(StorageUploadState.Error("Voice message exceeds 15 MB limit."))
            close()
            return@callbackFlow
        }

        val safeName = "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.m4a"
        val ref = storage.reference.child("chats/$chatId/$uid/$safeName")
        val metadata = StorageMetadata.Builder()
            .setContentType("audio/mp4")
            .build()

        val uploadTask = ref.putFile(Uri.fromFile(file), metadata)
        uploadTask.addOnProgressListener { snap ->
            val total = snap.totalByteCount.coerceAtLeast(1L)
            trySend(StorageUploadState.Progress((snap.bytesTransferred.toFloat() / total).coerceIn(0f, 1f)))
        }.addOnSuccessListener {
            ref.downloadUrl.addOnSuccessListener { downloadUri ->
                trySend(
                    StorageUploadState.Success(
                        downloadUrl = downloadUri.toString(),
                        fileName = safeName,
                        mimeType = "audio/mp4",
                        sizeBytes = file.length()
                    )
                )
                close()
            }.addOnFailureListener { urlError ->
                trySend(mapStorageError(urlError))
                close()
            }
        }.addOnFailureListener { error ->
            trySend(mapStorageError(error))
            close()
        }

        awaitClose {
            if (uploadTask.isInProgress) {
                uploadTask.cancel()
            }
        }
    }

    private fun uploadUri(
        context: Context,
        uri: Uri,
        maxBytes: Long,
        defaultMimeType: String,
        buildPath: (uid: String, safeName: String) -> String
    ): Flow<StorageUploadState> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            trySend(StorageUploadState.Error("You must be signed in before uploading files."))
            close()
            return@callbackFlow
        }

        val resolver = context.applicationContext.contentResolver
        val info = queryFileInfo(context, uri, defaultMimeType)
        if (info.sizeBytes > maxBytes) {
            val maxMb = maxBytes / (1024 * 1024)
            trySend(StorageUploadState.Error("File exceeds maximum allowed size (${maxMb} MB)."))
            close()
            return@callbackFlow
        }

        val sanitizedName = info.fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(80)
            .ifBlank { "file_${System.currentTimeMillis()}" }
        val storagePath = buildPath(uid, sanitizedName)
        val ref = storage.reference.child(storagePath)
        val metadata = StorageMetadata.Builder()
            .setContentType(info.mimeType)
            .build()

        val uploadTask = ref.putFile(uri, metadata)
        uploadTask.addOnProgressListener { snap ->
            val total = snap.totalByteCount.coerceAtLeast(1L)
            trySend(StorageUploadState.Progress((snap.bytesTransferred.toFloat() / total).coerceIn(0f, 1f)))
        }.addOnSuccessListener {
            ref.downloadUrl.addOnSuccessListener { downloadUri ->
                trySend(
                    StorageUploadState.Success(
                        downloadUrl = downloadUri.toString(),
                        fileName = info.fileName,
                        mimeType = info.mimeType,
                        sizeBytes = info.sizeBytes
                    )
                )
                close()
            }.addOnFailureListener { urlError ->
                trySend(mapStorageError(urlError))
                close()
            }
        }.addOnFailureListener { error ->
            trySend(mapStorageError(error))
            close()
        }

        awaitClose {
            if (uploadTask.isInProgress) {
                uploadTask.cancel()
            }
        }
    }

    private data class UriFileInfo(
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long
    )

    private fun queryFileInfo(context: Context, uri: Uri, defaultMimeType: String): UriFileInfo {
        val resolver = context.applicationContext.contentResolver
        var fileName = "attachment"
        var sizeBytes = 0L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) {
                            fileName = cursor.getString(nameIdx) ?: fileName
                        }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
        } catch (_: Exception) {
        }
        val detectedMime = resolver.getType(uri)
            ?: MimeTypeMap.getFileExtensionFromUrl(uri.toString())
                ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.lowercase()) }
            ?: defaultMimeType
        return UriFileInfo(fileName = fileName, mimeType = detectedMime, sizeBytes = sizeBytes)
    }

    private fun mapStorageError(error: Throwable): StorageUploadState.Error {
        if (error is CancellationException) throw error
        val storageEx = error as? StorageException
        val notEnabled = storageEx != null && (
            storageEx.errorCode == StorageException.ERROR_BUCKET_NOT_FOUND ||
                storageEx.errorCode == StorageException.ERROR_PROJECT_NOT_FOUND ||
                storageEx.httpResultCode == 404 ||
                storageEx.httpResultCode == 403
            )
        val message = if (notEnabled) {
            "Firebase Storage is not enabled or rules are blocking uploads. Enable Storage in Firebase Console and deploy storage.rules."
        } else {
            error.localizedMessage ?: "Upload failed."
        }
        return StorageUploadState.Error(message = message, storageNotEnabled = notEnabled)
    }

    companion object {
        const val MAX_AVATAR_BYTES = 5L * 1024L * 1024L
        const val MAX_ATTACHMENT_BYTES = 15L * 1024L * 1024L
        const val MAX_VIDEO_BYTES = 30L * 1024L * 1024L
    }
}
