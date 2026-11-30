package com.blueskk.narro.app.feature

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.net.toUri
import com.blueskk.narro.app.BuildConfig
import com.blueskk.narro.app.R
import com.blueskk.narro.app.domain.model.ReadingPosition
import com.blueskk.narro.app.playback.model.PlaybackStatus
import com.blueskk.narro.app.playback.service.TtsPlaybackService
import java.net.URI
import kotlinx.coroutines.launch

private enum class Destination {
    DOCUMENTS,
    READER,
    BOOKMARKS,
    SETTINGS,
    SUPPORT,
    PRIVACY_POLICY,
    OPEN_SOURCE_LICENSES,
}

internal enum class LockToggleAction {
    REGISTER_NEW_PIN,
    CLEAR_PIN,
}

internal fun lockToggleAction(enabled: Boolean): LockToggleAction =
    if (enabled) LockToggleAction.REGISTER_NEW_PIN else LockToggleAction.CLEAR_PIN

internal fun shouldReturnToDocuments(
    playbackStatus: PlaybackStatus,
    playbackDocumentId: String?,
    readerDocumentId: String?,
): Boolean = playbackStatus == PlaybackStatus.COMPLETED &&
    playbackDocumentId != null &&
    playbackDocumentId == readerDocumentId

internal fun canSelectReadingPosition(status: PlaybackStatus): Boolean = status !in setOf(
    PlaybackStatus.INITIALIZING,
    PlaybackStatus.PLAYING,
    PlaybackStatus.PAUSED_BY_FOCUS,
)

internal fun playbackStartPosition(
    selectedPosition: ReadingPosition?,
    currentPosition: ReadingPosition,
): ReadingPosition = selectedPosition ?: currentPosition

internal fun isTrustedKoFiUrl(rawUrl: String): Boolean {
    if (rawUrl.isBlank()) return false
    val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
    val host = uri.host?.lowercase() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        (host == "ko-fi.com" || host.endsWith(".ko-fi.com"))
}

@Composable
fun NarroApp(
    viewModel: AppViewModel,
    authenticateBiometric: ((Boolean) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    val reader by viewModel.reader.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val duplicate by viewModel.duplicate.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    var destination by rememberSaveable { mutableStateOf(Destination.DOCUMENTS) }
    var lockState by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showPinRegistration by rememberSaveable { mutableStateOf(false) }
    var selectedStartPosition by remember { mutableStateOf<ReadingPosition?>(null) }

    LaunchedEffect(Unit) {
        lockState = viewModel.initialLockRequired()
        viewModel.messages.collect { message ->
            val text = message.argument?.let { resources.getString(message.resourceId, it) }
                ?: resources.getString(message.resourceId)
            snackbar.showSnackbar(text)
        }
    }

    LaunchedEffect(playback.status, playback.documentId, reader.document?.id) {
        if (shouldReturnToDocuments(playback.status, playback.documentId, reader.document?.id)) {
            selectedStartPosition = null
            destination = Destination.DOCUMENTS
            viewModel.acknowledgePlaybackCompletion()
        }
    }

    if (lockState == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (lockState == true) {
        LockScreen(
            biometricEnabled = settings.biometricEnabled,
            verifyPin = viewModel::verifyPin,
            authenticateBiometric = authenticateBiometric,
            onUnlocked = { lockState = false },
        )
        return
    }

    BackHandler(destination != Destination.DOCUMENTS) {
        when (destination) {
            Destination.READER -> {
                TtsPlaybackService.command(context, TtsPlaybackService.ACTION_STOP_SAVE)
                destination = Destination.DOCUMENTS
            }
            Destination.SUPPORT,
            Destination.PRIVACY_POLICY,
            Destination.OPEN_SOURCE_LICENSES,
            -> destination = Destination.SETTINGS
            else -> destination = Destination.DOCUMENTS
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier.navigationBarsPadding().imePadding(),
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { outerPadding ->
        Box(Modifier.fillMaxSize().padding(outerPadding)) {
            when (destination) {
                Destination.DOCUMENTS -> DocumentsScreen(
                    documents = documents,
                    importProgress = importProgress,
                    onImport = viewModel::import,
                    onCancelImport = viewModel::cancelImport,
                    onOpen = {
                        selectedStartPosition = null
                        viewModel.openDocument(it.id)
                        destination = Destination.READER
                    },
                    onDelete = viewModel::deleteDocument,
                    onBookmarks = { destination = Destination.BOOKMARKS },
                    onSettings = { destination = Destination.SETTINGS },
                )
                Destination.READER -> ReaderScreen(
                    state = reader,
                    playbackStatus = playback.status,
                    playbackPosition = selectedStartPosition ?: if (playback.documentId == reader.document?.id) {
                        playback.position
                    } else {
                        reader.position
                    },
                    onBack = {
                        selectedStartPosition = null
                        TtsPlaybackService.command(context, TtsPlaybackService.ACTION_STOP_SAVE)
                        destination = Destination.DOCUMENTS
                    },
                    onPlayPause = {
                        val document = reader.document ?: return@ReaderScreen
                        val selectedPosition = selectedStartPosition
                        if (selectedPosition != null) {
                            selectedStartPosition = null
                            TtsPlaybackService.play(
                                context,
                                document.id,
                                playbackStartPosition(selectedPosition, reader.position),
                                settings.speechRate,
                            )
                        } else if (playback.documentId == document.id &&
                            playback.status in setOf(
                                PlaybackStatus.PAUSED_BY_USER,
                                PlaybackStatus.PAUSED_BY_FOCUS,
                            )
                        ) {
                            TtsPlaybackService.command(context, TtsPlaybackService.ACTION_RESUME)
                        } else if (playback.documentId == document.id &&
                            playback.status == PlaybackStatus.PLAYING
                        ) {
                            TtsPlaybackService.command(context, TtsPlaybackService.ACTION_PAUSE)
                        } else {
                            TtsPlaybackService.play(context, document.id, reader.position, settings.speechRate)
                        }
                    },
                    canSelectPosition = canSelectReadingPosition(playback.status),
                    onSelectPosition = { position ->
                        selectedStartPosition = position
                        viewModel.selectReadingPosition(position)
                    },
                    onBookmark = viewModel::addBookmark,
                    onPreviousSegment = { viewModel.loadSegment(reader.centerSegmentIndex - 1) },
                    onNextSegment = { viewModel.loadSegment(reader.centerSegmentIndex + 1) },
                )
                Destination.BOOKMARKS -> BookmarksScreen(
                    bookmarks = bookmarks,
                    onBack = { destination = Destination.DOCUMENTS },
                    onOpen = {
                        selectedStartPosition = null
                        viewModel.openDocument(
                            it.documentId,
                            ReadingPosition(it.sentenceIndex, it.characterOffset),
                        )
                        destination = Destination.READER
                    },
                    onDelete = viewModel::deleteBookmark,
                )
                Destination.SETTINGS -> SettingsScreen(
                    voices = voices,
                    voiceName = settings.voiceName,
                    voiceLocaleTag = settings.voiceLocaleTag,
                    onVoice = viewModel::setVoice,
                    onRefreshVoices = viewModel::refreshVoices,
                    speechRate = settings.speechRate,
                    lockEnabled = settings.lockEnabled,
                    biometricEnabled = settings.biometricEnabled,
                    onBack = { destination = Destination.DOCUMENTS },
                    onSupport = { destination = Destination.SUPPORT },
                    onPrivacyPolicy = { destination = Destination.PRIVACY_POLICY },
                    onOpenSourceLicenses = { destination = Destination.OPEN_SOURCE_LICENSES },
                    onSpeechRate = viewModel::setSpeechRate,
                    onLockToggle = { enabled ->
                        when (lockToggleAction(enabled)) {
                            LockToggleAction.REGISTER_NEW_PIN -> showPinRegistration = true
                            LockToggleAction.CLEAR_PIN -> viewModel.clearPin()
                        }
                    },
                    onBiometricToggle = { enabled ->
                        if (!enabled) viewModel.setBiometricEnabled(false)
                        else authenticateBiometric { success ->
                            if (success) viewModel.setBiometricEnabled(true)
                        }
                    },
                )
                Destination.SUPPORT -> SupportScreen(
                    onBack = { destination = Destination.SETTINGS },
                    onOpenKoFi = { _ ->
                        val koFiUrl = BuildConfig.KO_FI_URL
                        if (koFiUrl.isBlank()) {
                            appScope.launch {
                                snackbar.showSnackbar(resources.getString(R.string.msg_056))
                            }
                        } else if (!isTrustedKoFiUrl(koFiUrl)) {
                            appScope.launch {
                                snackbar.showSnackbar(resources.getString(R.string.err_061))
                            }
                        } else {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, koFiUrl.toUri()))
                            } catch (_: ActivityNotFoundException) {
                                appScope.launch {
                                    snackbar.showSnackbar(resources.getString(R.string.err_061))
                                }
                            }
                        }
                    },
                )
                Destination.PRIVACY_POLICY -> LegalDocumentScreen(
                    title = stringResource(R.string.privacy_policy),
                    rawResourceId = R.raw.privacy_policy,
                    onBack = { destination = Destination.SETTINGS },
                )
                Destination.OPEN_SOURCE_LICENSES -> LegalDocumentScreen(
                    title = stringResource(R.string.open_source_licenses),
                    rawResourceId = R.raw.open_source_licenses,
                    onBack = { destination = Destination.SETTINGS },
                )
            }
        }
    }

    if (showPinRegistration) {
        PinRegistrationDialog(
            onDismiss = { showPinRegistration = false },
            onRegister = { pin ->
                val success = viewModel.registerPin(pin)
                if (success) viewModel.setLockEnabled(true)
                success
            },
        )
    }

    duplicate?.let {
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicate,
            title = { Text(stringResource(R.string.alt_007)) },
            text = { Text(it.existingName) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDuplicate) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDuplicate) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
