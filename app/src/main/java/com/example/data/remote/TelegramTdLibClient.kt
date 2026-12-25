package com.example.data.remote

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class TelegramAuthPhase {
    DISCONNECTED,
    INITIALIZING,
    WAIT_PHONE,
    WAIT_CODE,
    WAIT_PASSWORD,
    READY,
    ERROR,
}

data class TelegramAuthUiState(
    val phase: TelegramAuthPhase = TelegramAuthPhase.DISCONNECTED,
    val isBusy: Boolean = false,
    val hasSavedCredentials: Boolean = false,
    val displayName: String = "",
    val username: String = "",
    val passwordHint: String = "",
    val errorMessage: String? = null,
    val infoMessage: String? = null,
)

/**
 * On-device TDLib client for authenticating a user's own Telegram account via
 * their api_id / api_hash + OTP (and optional 2FA password) so they can download
 * videos from private channels/groups they have access to (`t.me/c/...`) and
 * large public Telegram videos (>20MB).
 *
 * Safeguards:
 * - Zero hardcoded api_id / api_hash credentials.
 * - API hash and TDLib DB encryption key are encrypted with Android Keystore AES-256-GCM.
 * - TDLib log verbosity is suppressed to 0 so sensitive auth fields are never logged.
 * - Channel content protection (`hasProtectedContent` / `!canBeSaved`) is respected.
 * - Downloaded local file path is confined to app-private `filesDir/tdlib_session`.
 */
object TelegramTdLibClient {
    private const val SESSION_DIR_NAME = "tdlib_session"
    private const val REQUEST_TIMEOUT_MS = 35_000L

    private val _authState = MutableStateFlow(TelegramAuthUiState())
    val authState: StateFlow<TelegramAuthUiState> = _authState.asStateFlow()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var currentCredentials: TelegramCredentials? = null

    @Volatile
    private var appFilesRoot: File? = null

    private val sessionInitialized = AtomicBoolean(false)
    private val fileProgressListeners = ConcurrentHashMap<Int, (TdApi.File) -> Unit>()

    fun isReady(): Boolean = _authState.value.phase == TelegramAuthPhase.READY && client != null

    fun clearMessages() {
        _authState.value = _authState.value.copy(errorMessage = null, infoMessage = null)
    }

    /**
     * Silently restores an existing saved Telegram session when the Downloader screen opens.
     */
    fun tryRestoreSession(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val appCtx = context.applicationContext
        val saved = TelegramSecureStore.loadCredentials(appCtx)
        _authState.value = _authState.value.copy(hasSavedCredentials = saved != null)
        if (saved == null) return
        if (client != null && sessionInitialized.get()) return
        startClient(appCtx, saved)
    }

    fun connectWithCredentials(context: Context, rawApiId: String, rawApiHash: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            _authState.value = _authState.value.copy(
                phase = TelegramAuthPhase.ERROR,
                errorMessage = "Telegram Private Login သည် Android 8.0 (API 26) နှင့် အထက်တွင်သာ အလုပ်လုပ်ပါသည်။",
            )
            return
        }
        val appCtx = context.applicationContext
        val apiId = rawApiId.trim().toIntOrNull()
        val apiHash = rawApiHash.trim()
        if (apiId == null || apiId <= 0) {
            _authState.value = _authState.value.copy(
                errorMessage = "API ID ကို ဂဏန်းသီးသန့် မှန်ကန်စွာ ထည့်ပေးပါ (my.telegram.org မှ ရယူနိုင်ပါသည်)။",
            )
            return
        }
        if (!isValidApiHash(apiHash)) {
            _authState.value = _authState.value.copy(
                errorMessage = "API Hash မမှန်ပါ။ my.telegram.org မှ 32-character hex API Hash ကို ကူးထည့်ပေးပါ။",
            )
            return
        }

        val creds = runCatching {
            TelegramSecureStore.saveCredentials(appCtx, apiId, apiHash)
        }.getOrElse {
            _authState.value = _authState.value.copy(
                errorMessage = "Secure credential storage error: ${it.localizedMessage ?: "unknown"}",
            )
            return
        }

        _authState.value = _authState.value.copy(
            isBusy = true,
            hasSavedCredentials = true,
            errorMessage = null,
            infoMessage = null,
        )
        startClient(appCtx, creds)
    }

    private fun startClient(context: Context, creds: TelegramCredentials) {
        currentCredentials = creds
        val sessionDir = File(context.filesDir, SESSION_DIR_NAME).apply { mkdirs() }
        appFilesRoot = sessionDir

        if (client != null) {
            // If already waiting on parameters or closed, re-push parameters safely.
            sendTdlibParameters()
            return
        }

        _authState.value = _authState.value.copy(
            phase = TelegramAuthPhase.INITIALIZING,
            isBusy = true,
            errorMessage = null,
        )

        runCatching {
            Client.setLogMessageHandler(0, Client.LogMessageHandler { _, _ -> })
            Client.execute(TdApi.SetLogVerbosityLevel(0))
        }

        val newClient = runCatching {
            Client.create(
                { update -> handleUpdate(update) },
                { _ -> /* suppress raw internal exception details */ },
                { _ -> /* suppress raw internal exception details */ },
            )
        }.getOrElse { e ->
            sessionInitialized.set(false)
            _authState.value = _authState.value.copy(
                phase = TelegramAuthPhase.ERROR,
                isBusy = false,
                errorMessage = "TDLib engine စတင်၍မရပါ (${e.localizedMessage ?: "native load failed"})။",
            )
            return
        }
        client = newClient
        sessionInitialized.set(true)
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(obj.authorizationState)
            is TdApi.UpdateFile -> {
                fileProgressListeners[obj.file.id]?.invoke(obj.file)
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                sendTdlibParameters()
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.WAIT_PHONE,
                    isBusy = false,
                    displayName = "",
                    username = "",
                    passwordHint = "",
                    errorMessage = null,
                )
            }
            is TdApi.AuthorizationStateWaitCode -> {
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.WAIT_CODE,
                    isBusy = false,
                    errorMessage = null,
                    infoMessage = "Telegram app ထဲသို့ OTP code ပို့ပေးလိုက်ပါပြီ။",
                )
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.WAIT_PASSWORD,
                    isBusy = false,
                    passwordHint = state.passwordHint.orEmpty(),
                    errorMessage = null,
                )
            }
            is TdApi.AuthorizationStateReady -> {
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.READY,
                    isBusy = false,
                    errorMessage = null,
                    infoMessage = "Telegram အကောင့် ချိတ်ဆက်ပြီးပါပြီ။ Private link (t.me/c/...) များ ဒေါင်းနိုင်ပါပြီ။",
                )
                fetchCurrentUserProfile()
            }
            is TdApi.AuthorizationStateClosing, is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.INITIALIZING,
                    isBusy = true,
                )
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                sessionInitialized.set(false)
                fileProgressListeners.clear()
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.DISCONNECTED,
                    isBusy = false,
                    displayName = "",
                    username = "",
                    passwordHint = "",
                )
            }
            else -> Unit
        }
    }

    private fun sendTdlibParameters() {
        val c = client ?: return
        val creds = currentCredentials ?: return
        val sessionDir = appFilesRoot ?: return
        val dbDir = File(sessionDir, "db").apply { mkdirs() }
        val filesDir = File(sessionDir, "files").apply { mkdirs() }

        val params = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dbDir.absolutePath
            filesDirectory = filesDir.absolutePath
            databaseEncryptionKey = creds.dbEncryptionKey
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = creds.apiId
            apiHash = creds.apiHash
            systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
            deviceModel = Build.MODEL.ifBlank { "Android" }
            systemVersion = Build.VERSION.RELEASE.ifBlank { "14" }
            applicationVersion = "2.2"
        }

        c.send(params) { res ->
            if (res is TdApi.Error) {
                val msg = res.message.orEmpty()
                if (msg.contains("decrypt", ignoreCase = true) || msg.contains("Wrong key", ignoreCase = true)) {
                    // Keystore key rotated or corrupted; reset local DB cleanly once.
                    runCatching { sessionDir.deleteRecursively() }
                }
                _authState.value = _authState.value.copy(
                    phase = TelegramAuthPhase.ERROR,
                    isBusy = false,
                    errorMessage = "Telegram setup failed: ${res.message}",
                )
            }
        }
    }

    private fun fetchCurrentUserProfile() {
        val c = client ?: return
        c.send(TdApi.GetMe()) { res ->
            if (res is TdApi.User) {
                val fullName = listOf(res.firstName, res.lastName)
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" ")
                    .ifBlank { "Telegram User" }
                val handle = res.usernames?.activeUsernames?.firstOrNull().orEmpty()
                _authState.value = _authState.value.copy(
                    displayName = fullName,
                    username = if (handle.isNotBlank()) "@$handle" else "",
                )
            }
        }
    }

    fun submitPhoneNumber(rawPhone: String) {
        val c = client ?: run {
            _authState.value = _authState.value.copy(errorMessage = "Telegram session မစတင်သေးပါ။")
            return
        }
        val cleanPhone = rawPhone.replace(Regex("[\\s\\-()]"), "")
        if (!isValidPhoneE164(cleanPhone)) {
            _authState.value = _authState.value.copy(
                errorMessage = "နိုင်ငံကုဒ်ပါတဲ့ ဖုန်းနံပါတ် ထည့်ပေးပါ (ဥပမာ +959123456789)။",
            )
            return
        }
        _authState.value = _authState.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        c.send(TdApi.SetAuthenticationPhoneNumber(cleanPhone, null)) { res ->
            if (res is TdApi.Error) {
                _authState.value = _authState.value.copy(
                    isBusy = false,
                    errorMessage = friendlyAuthError(res.message),
                )
            }
        }
    }

    fun submitAuthCode(rawCode: String) {
        val c = client ?: return
        val cleanCode = rawCode.filter { it.isDigit() }
        if (cleanCode.length < 4) {
            _authState.value = _authState.value.copy(
                errorMessage = "Telegram မှ ပို့လိုက်တဲ့ ဂဏန်း OTP code ကို ထည့်ပေးပါ။",
            )
            return
        }
        _authState.value = _authState.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        c.send(TdApi.CheckAuthenticationCode(cleanCode)) { res ->
            if (res is TdApi.Error) {
                _authState.value = _authState.value.copy(
                    isBusy = false,
                    errorMessage = friendlyAuthError(res.message),
                )
            }
        }
    }

    fun submitTwoFactorPassword(password: String) {
        val c = client ?: return
        if (password.isBlank()) {
            _authState.value = _authState.value.copy(errorMessage = "2FA Password ထည့်ပေးပါ။")
            return
        }
        _authState.value = _authState.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        c.send(TdApi.CheckAuthenticationPassword(password)) { res ->
            if (res is TdApi.Error) {
                _authState.value = _authState.value.copy(
                    isBusy = false,
                    errorMessage = friendlyAuthError(res.message),
                )
            }
        }
    }

    fun logoutAndReset(context: Context) {
        val appCtx = context.applicationContext
        val c = client
        val sessionDir = File(appCtx.filesDir, SESSION_DIR_NAME)
        _authState.value = _authState.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        TelegramSecureStore.clearCredentials(appCtx)
        currentCredentials = null
        fileProgressListeners.clear()
        if (c != null) {
            runCatching {
                c.send(TdApi.LogOut()) { _ ->
                    runCatching { sessionDir.deleteRecursively() }
                }
            }
            _authState.value = TelegramAuthUiState(
                phase = TelegramAuthPhase.DISCONNECTED,
                hasSavedCredentials = false,
                infoMessage = "Telegram အကောင့် ချိတ်ဆက်မှု ဖြုတ်ပြီးပါပြီ။",
            )
        } else {
            runCatching { sessionDir.deleteRecursively() }
            sessionInitialized.set(false)
            _authState.value = TelegramAuthUiState(
                phase = TelegramAuthPhase.DISCONNECTED,
                hasSavedCredentials = false,
                infoMessage = "Telegram အကောင့် ချိတ်ဆက်မှု ဖြုတ်ပြီးပါပြီ။",
            )
        }
    }

    private fun friendlyAuthError(raw: String?): String {
        val msg = raw.orEmpty()
        return when {
            msg.contains("PHONE_NUMBER_INVALID", ignoreCase = true) ->
                "ဖုန်းနံပါတ် ပုံစံ မမှန်ပါ (ဥပမာ +959xxxxxxxxx)။"
            msg.contains("PHONE_CODE_INVALID", ignoreCase = true) ->
                "OTP code မမှန်ပါ။ ပြန်စစ်ပြီး ထည့်ပေးပါ။"
            msg.contains("PHONE_CODE_EXPIRED", ignoreCase = true) ->
                "OTP code သက်တမ်းကုန်သွားပါပြီ။ ပြန်စတင်ပေးပါ။"
            msg.contains("PASSWORD_HASH_INVALID", ignoreCase = true) ->
                "2FA Password မမှန်ပါ။"
            msg.contains("API_ID_INVALID", ignoreCase = true) || msg.contains("API_ID_PUBLISHED_FLOOD", ignoreCase = true) ->
                "API ID / API Hash မမှန်ပါ (my.telegram.org မှ ကိုယ်ပိုင် Key ကို သုံးပေးပါ)။"
            msg.contains("FLOOD_WAIT", ignoreCase = true) ->
                "ကြိုးစားမှု များနေပါသည်။ ခဏစောင့်ပြီး ပြန်စမ်းပေးပါ။"
            msg.isNotBlank() -> msg
            else -> "Telegram login error ဖြစ်နေပါသည်။"
        }
    }

    private suspend fun <T : TdApi.Object> sendSuspend(
        fn: TdApi.Function<T>,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
    ): T {
        val c = client ?: error("Telegram အကောင့် မချိတ်ရသေးပါ။")
        return withTimeout(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                c.send(fn) { result ->
                    if (!cont.isActive) return@send
                    when {
                        result is TdApi.Error -> {
                            cont.resumeWithException(IllegalStateException(result.message ?: "TDLib error ${result.code}"))
                        }
                        else -> {
                            @Suppress("UNCHECKED_CAST")
                            cont.resume(result as T)
                        }
                    }
                }
            }
        }
    }

    suspend fun fetchPostInfo(rawUrl: String): BilibiliVideoInfo = withContext(Dispatchers.IO) {
        if (!isReady()) {
            error("Private Telegram link (t.me/c/...) ဒေါင်းရန် အောက်က 'Telegram Account Login' တွင် အကောင့်ချိတ်ဆက်ပေးပါ။")
        }

        val normalizedUrl = UniversalVideoDownloader.extractUrl(rawUrl)
            ?: error("Telegram link ပုံစံ မမှန်ပါ။")

        var chatId = 0L
        var message: TdApi.Message? = null

        val linkInfo = runCatching {
            sendSuspend(TdApi.GetMessageLinkInfo(normalizedUrl))
        }.getOrNull()

        if (linkInfo != null && linkInfo.chatId != 0L && linkInfo.message != null) {
            chatId = linkInfo.chatId
            message = linkInfo.message
        } else {
            // Fallback for t.me/c/<numericId>/<postId> when GetMessageLinkInfo needs chat lookup
            val pair = extractPrivateChannelAndPost(normalizedUrl)
            if (pair != null) {
                val targetChatId = -100_000_000_0000L - pair.first
                val tdMsgId = tdlibMessageIdFromServerId(pair.second)
                runCatching { sendSuspend(TdApi.LoadChats(null, 100), timeoutMs = 10_000L) }
                val chat = runCatching { sendSuspend(TdApi.GetChat(targetChatId)) }.getOrNull()
                if (chat != null) {
                    chatId = chat.id
                    message = runCatching { sendSuspend(TdApi.GetMessage(chatId, tdMsgId)) }.getOrNull()
                }
            }
        }

        val msg = message
            ?: error("ဒီ Telegram post ကို မတွေ့ပါ။ သင့် Telegram အကောင့်သည် ထို private channel/group ထဲသို့ ဝင်ထားပြီးသား ဖြစ်ကြောင်း စစ်ဆေးပါ။")

        val chat = runCatching { sendSuspend(TdApi.GetChat(chatId)) }.getOrNull()
        val props = runCatching { sendSuspend(TdApi.GetMessageProperties(chatId, msg.id)) }.getOrNull()
        if (chat?.hasProtectedContent == true || (props != null && !props.canBeSaved)) {
            error("ဒီ Telegram channel က Save/Download ပိတ်ထားတဲ့ Protected content ဖြစ်သဖြင့် ဒေါင်းလို့မရပါ။")
        }

        val media = extractMediaInfo(msg.content)
            ?: error("ဒီ Telegram post ထဲမှာ ဗီဒီယိုဖိုင် မပါပါ (စာသား/ပုံ သီးသန့်ဖြစ်နိုင်ပါသည်)။")

        val channelTitle = chat?.title?.takeIf { it.isNotBlank() } ?: "Telegram"
        val captionLine = media.caption.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
        val title = when {
            captionLine.isNotBlank() -> "$channelTitle - ${captionLine.take(60)}"
            media.fileName.isNotBlank() -> "$channelTitle - ${media.fileName.substringBeforeLast('.')}"
            else -> "$channelTitle Video"
        }.take(96)

        val sizeMb = if (media.expectedSize > 0L) {
            String.format(Locale.US, " • %.1f MB", media.expectedSize / (1024.0 * 1024.0))
        } else ""

        BilibiliVideoInfo(
            bvid = "tdlib_${chatId}_${msg.id}",
            title = title,
            coverUrl = "",
            durationSec = media.durationSec,
            pages = listOf(
                BilibiliPage(
                    cid = msg.id,
                    pageNumber = 1,
                    title = "${media.label}$sizeMb",
                    durationSec = media.durationSec,
                    selected = true,
                    directUrl = "tdlib://$chatId/${msg.id}/${media.fileId}/${media.expectedSize}",
                )
            ),
            sourceUrl = normalizedUrl,
            platformLabel = "Telegram (Private)",
        )
    }

    private data class ExtractedTdMedia(
        val fileId: Int,
        val expectedSize: Long,
        val durationSec: Int,
        val fileName: String,
        val caption: String,
        val label: String,
    )

    private fun extractMediaInfo(content: TdApi.MessageContent?): ExtractedTdMedia? {
        return when (content) {
            is TdApi.MessageVideo -> {
                val f = content.video.video
                val size = if (f.size > 0L) f.size else f.expectedSize
                ExtractedTdMedia(
                    fileId = f.id,
                    expectedSize = size,
                    durationSec = content.video.duration.coerceAtLeast(0),
                    fileName = content.video.fileName.orEmpty(),
                    caption = content.caption?.text.orEmpty(),
                    label = "Telegram Video MP4",
                )
            }
            is TdApi.MessageAnimation -> {
                val f = content.animation.animation
                val size = if (f.size > 0L) f.size else f.expectedSize
                ExtractedTdMedia(
                    fileId = f.id,
                    expectedSize = size,
                    durationSec = content.animation.duration.coerceAtLeast(0),
                    fileName = content.animation.fileName.orEmpty(),
                    caption = content.caption?.text.orEmpty(),
                    label = "Telegram Animation MP4",
                )
            }
            is TdApi.MessageDocument -> {
                val doc = content.document
                val mime = doc.mimeType.orEmpty().lowercase()
                val name = doc.fileName.orEmpty().lowercase()
                val isVideo = mime.startsWith("video/") ||
                    name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".mov") || name.endsWith(".webm")
                if (!isVideo) return null
                val f = doc.document
                val size = if (f.size > 0L) f.size else f.expectedSize
                ExtractedTdMedia(
                    fileId = f.id,
                    expectedSize = size,
                    durationSec = 0,
                    fileName = doc.fileName.orEmpty(),
                    caption = content.caption?.text.orEmpty(),
                    label = "Telegram Video File",
                )
            }
            else -> null
        }
    }

    suspend fun downloadToGallery(
        context: Context,
        tdlibUri: String,
        displayTitle: String,
        onProgress: (Int) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        if (!isReady()) {
            error("Telegram အကောင့် ချိတ်ဆက်ထားခြင်း မရှိပါ။")
        }
        val ref = parseTdLibUri(tdlibUri)
            ?: error("Invalid Telegram file reference.")

        // Re-resolve message once so fileId/file reference stays fresh across restarts.
        val resolvedFileId = runCatching {
            val msg = sendSuspend(TdApi.GetMessage(ref.chatId, ref.msgId))
            extractMediaInfo(msg.content)?.fileId
        }.getOrNull() ?: ref.fileId

        val completedFile = awaitFileDownload(resolvedFileId, ref.expectedSize, onProgress)
        val localPath = completedFile.local?.path.orEmpty()
        if (localPath.isBlank()) {
            error("Telegram ဖိုင်ကို စက်ထဲသို့ သိမ်းဆည်း၍မရပါ။")
        }

        val sessionRoot = File(context.filesDir, SESSION_DIR_NAME).canonicalFile
        val sourceFile = File(localPath).canonicalFile
        if (!sourceFile.path.startsWith(sessionRoot.path + File.separator) || !sourceFile.exists()) {
            error("Telegram downloaded file path is invalid or missing.")
        }

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${displayTitle}_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RecapStudio")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not save video to Gallery.")

        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 512 * 1024)
                }
            } ?: error("Failed writing Telegram video to MediaStore.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    itemUri,
                    ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            onProgress(100)
            // Free duplicate TDLib cache copy after exporting cleanly to Gallery.
            runCatching { client?.send(TdApi.DeleteFile(completedFile.id)) { _ -> } }
            itemUri
        } catch (e: Exception) {
            resolver.delete(itemUri, null, null)
            throw e
        }
    }

    private suspend fun awaitFileDownload(
        fileId: Int,
        expectedSizeHint: Long,
        onProgress: (Int) -> Unit,
    ): TdApi.File = suspendCancellableCoroutine { cont ->
        val c = client ?: run {
            cont.resumeWithException(IllegalStateException("Telegram client is not connected."))
            return@suspendCancellableCoroutine
        }
        val finished = AtomicBoolean(false)
        var lastPct = -1

        val listener: (TdApi.File) -> Unit = { f ->
            val total = when {
                f.expectedSize > 0L -> f.expectedSize
                f.size > 0L -> f.size
                else -> expectedSizeHint
            }
            val downloaded = f.local?.downloadedSize ?: 0L
            if (total > 0L) {
                val pct = ((downloaded * 99L) / total).toInt().coerceIn(0, 99)
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
            if (f.local?.isDownloadingCompleted == true && !f.local.path.isNullOrBlank()) {
                if (finished.compareAndSet(false, true)) {
                    fileProgressListeners.remove(fileId)
                    if (cont.isActive) cont.resume(f)
                }
            }
        }

        fileProgressListeners[fileId] = listener
        cont.invokeOnCancellation {
            fileProgressListeners.remove(fileId)
            if (!finished.get()) {
                runCatching { c.send(TdApi.CancelDownloadFile(fileId, false)) { _ -> } }
            }
        }

        c.send(TdApi.DownloadFile(fileId, 32, 0L, 0L, false)) { res ->
            when (res) {
                is TdApi.Error -> {
                    if (finished.compareAndSet(false, true)) {
                        fileProgressListeners.remove(fileId)
                        if (cont.isActive) {
                            cont.resumeWithException(
                                CancellationException(res.message ?: "Telegram download failed").takeIf {
                                    res.message?.contains("cancelled", ignoreCase = true) == true
                                } ?: IllegalStateException(res.message ?: "Telegram download failed"),
                            )
                        }
                    }
                }
                is TdApi.File -> listener(res)
            }
        }
    }

    data class TdLibFileRef(
        val chatId: Long,
        val msgId: Long,
        val fileId: Int,
        val expectedSize: Long,
    )

    fun isValidApiHash(raw: String): Boolean {
        val cleaned = raw.trim()
        return Regex("^[0-9a-fA-F]{16,64}$").matches(cleaned)
    }

    fun isValidPhoneE164(raw: String): Boolean {
        val cleaned = raw.trim().replace(Regex("[\\s\\-()]"), "")
        return Regex("^\\+\\d{7,15}$").matches(cleaned)
    }

    fun tdlibMessageIdFromServerId(serverMessageId: Long): Long = serverMessageId shl 20

    fun extractPrivateChannelAndPost(rawUrl: String): Pair<Long, Long>? {
        val m = Regex(
            """(?:t\.me|telegram\.me|telegram\.dog)/c/(\d+)/(\d+)""",
            RegexOption.IGNORE_CASE,
        ).find(rawUrl) ?: return null
        val channelNum = m.groupValues[1].toLongOrNull() ?: return null
        val postNum = m.groupValues[2].toLongOrNull() ?: return null
        if (channelNum <= 0L || postNum <= 0L) return null
        return channelNum to postNum
    }

    fun parseTdLibUri(uri: String): TdLibFileRef? {
        if (!uri.startsWith("tdlib://")) return null
        val parts = uri.removePrefix("tdlib://").split('/')
        if (parts.size < 4) return null
        val chatId = parts[0].toLongOrNull() ?: return null
        val msgId = parts[1].toLongOrNull() ?: return null
        val fileId = parts[2].toIntOrNull() ?: return null
        val expectedSize = parts[3].toLongOrNull() ?: 0L
        return TdLibFileRef(chatId = chatId, msgId = msgId, fileId = fileId, expectedSize = expectedSize)
    }
}
