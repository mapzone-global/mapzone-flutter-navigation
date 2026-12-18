package vn.vietmap.factory.managers

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.mapbox.api.directions.v5.models.BannerText
import com.mapbox.api.directions.v5.models.LegStep
import vn.vietmap.models.Constant
import vn.vietmap.models.Tag
import vn.vietmap.models.VietMapEvents
import vn.vietmap.services.android.navigation.ui.v5.voice.NavigationSpeechPlayer
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechAnnouncement
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechPlayer
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechPlayerProvider
import vn.vietmap.navigation.core.SpokenInstruction
import vn.vietmap.navigation.voice.AndroidVoicePlayer
import vn.vietmap.navigation.voice.NavVoiceQueue
import vn.vietmap.navigation.voice.SpeechEngine
import vn.vietmap.navigation.voice.VoiceItem
import vn.vietmap.navigation.voice.VoiceSource
import vn.vietmap.services.android.navigation.v5.routeprogress.RouteProgress
import vn.vietmap.utilities.PluginUtilities
import java.util.Locale

/**
 * Manages all voice/TTS related functionality for navigation.
 *
 * Responsibilities:
 * - TextToSpeech initialization and lifecycle
 * - SpeechPlayer management
 * - Voice announcement building
 * - The single voice queue: guidance sentences and WAV clips the app pushes in
 *   (e.g. `mapzone_nav_speed_alert` alerts) play one at a time, never over each other
 * - Mute state management
 * - Google TTS installation dialogs
 */
class VoiceManager(
    private val context: Context,
    private val activityProvider: () -> Activity?
) {
    // ====== State ======
    private var speechPlayer: SpeechPlayer? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false
    private var isDisposed = false

    var isMuted: Boolean = false
    var voiceInstructionsEnabled: Boolean = true
    var navigationLanguage: Locale = Locale("vi")

    private val main = Handler(Looper.getMainLooper())

    /** The utterance the queue is waiting on; callbacks for any other id are stale. */
    private var activeUtteranceId: String? = null
    private var activeUtteranceDone: (() -> Unit)? = null
    private var nextUtteranceId = 0L

    /** Last guidance sentence queued — the same sentence twice in a row is dropped. */
    private var lastSpoken: String? = null

    /** TTS callbacks arrive on a binder thread; hop to main before touching the queue. */
    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = completeUtterance(utteranceId)

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = completeUtterance(utteranceId)

        override fun onError(utteranceId: String?, errorCode: Int) = completeUtterance(utteranceId)

        override fun onStop(utteranceId: String?, interrupted: Boolean) =
            completeUtterance(utteranceId)
    }

    private val speechEngine = object : SpeechEngine {
        override var rate: Float = 1f

        override fun speak(text: String, onDone: () -> Unit): Boolean {
            val tts = textToSpeech ?: return false
            if (!isTtsReady) return false
            val id = "vietmap_nav_${nextUtteranceId++}"
            activeUtteranceId = id
            activeUtteranceDone = onDone
            val result = try {
                tts.setSpeechRate(rate)
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            } catch (e: Exception) {
                if (e is android.os.DeadObjectException || e.cause is android.os.DeadObjectException) {
                    isTtsReady = false
                    reinitializeTts()
                }
                Log.e(Tag.VIET_MAP_VOICE, "Error speaking announcement: ${e.message}")
                TextToSpeech.ERROR
            }
            if (result != TextToSpeech.SUCCESS) {
                clearActiveUtterance()
                return false
            }
            return true
        }

        override fun stop() {
            clearActiveUtterance()
            try {
                textToSpeech?.stop()
            } catch (e: Exception) {
                Log.w(Tag.VIET_MAP_VOICE, "Error stopping TTS: ${e.message}")
            }
        }
    }

    private val voiceQueue = NavVoiceQueue(AndroidVoicePlayer(context, speechEngine))

    // ====== Public API ======

    /**
     * Initialize TTS engine and SpeechPlayer.
     * Should be called once during view initialization.
     */
    fun configure() {
        if (isGoogleTTSInstalled(context)) {
            initTts(useGoogleEngine = true)
        } else {
            showInstallGoogleTtsDialog(
                onConfirm = { openPlayStoreForGoogleTTS() },
                onDismiss = { initTts(useGoogleEngine = false) }
            )
        }
    }

    /**
     * Build and queue the guidance sentence for the current maneuver.
     */
    fun playAnnouncement(routeProgress: RouteProgress) {
        if (isDisposed || isMuted || !voiceInstructionsEnabled) return
        val announcementText = buildVoiceAnnouncement(routeProgress) ?: return
        if (!isReady()) {
            Log.w(Tag.VIET_MAP_VOICE, "TextToSpeech not ready")
            return
        }
        if (announcementText == lastSpoken) return
        lastSpoken = announcementText
        voiceQueue.enqueue(VoiceItem.Speech(announcementText))
    }

    /**
     * Check if TTS is ready for announcements.
     */
    fun isReady(): Boolean = isTtsReady && textToSpeech != null

    /**
     * Set mute state. Muting stops and drops guidance sentences only — WAV clips the
     * app queued are muted by whoever produced them (e.g. the speed-alert SDK).
     */
    fun setMute(mute: Boolean) {
        isMuted = mute
        if (isMuted) clearGuidance()
        speechPlayer?.let { it.isMuted = mute }
    }

    /**
     * Update voice enabled state from navigation options.
     */
    fun setVoiceEnabled(enabled: Boolean) {
        voiceInstructionsEnabled = enabled
        if (!enabled) clearGuidance()
        speechPlayer?.let { it.isMuted = !enabled }
    }

    /**
     * Notify the speech player about off-route event.
     */
    fun onOffRoute() {
        try {
            speechPlayer?.onOffRoute()
        } catch (e: Exception) {
            Log.e(Tag.VIET_MAP_VOICE, "Error playing off-route announcement: ${e.message}")
        }
    }

    fun voiceWrongWay() {
        if (isDisposed || isMuted || !voiceInstructionsEnabled) return
        if (!isReady()) return
        // Not deduplicated: the wrong-way detector already spaces these out.
        voiceQueue.enqueue(VoiceItem.Speech(WRONG_WAY_SENTENCE))
    }

    /**
     * Queues a WAV clip from the app. Clips play before pending guidance and never cut
     * a sentence that is playing; under a backlog the lowest [priority] is dropped first
     * (`0` current-speed, `1` normal, `2` never dropped).
     *
     * @return false when the view is already disposed — the app should play it itself.
     */
    fun enqueueExternalVoice(wav: ByteArray, priority: Int): Boolean {
        if (isDisposed || wav.isEmpty()) return false
        voiceQueue.enqueue(VoiceItem.Wav(wav, priority.coerceIn(0, 2)))
        return true
    }

    /** Drops queued WAV clips; one that is already playing finishes. */
    fun clearExternalVoices() {
        voiceQueue.clear(VoiceSource.ALERT, stopCurrent = false)
    }

    /**
     * Playback speed for guidance and WAV clips alike (`1.0` = natural, clamped to
     * `0.5..2.0`, NaN → `1.0`), applied from the next item.
     */
    fun setVoiceSpeed(speed: Double) {
        voiceQueue.speed = speed.toFloat()
    }

    /**
     * Allow the last sentence to be read again — on a new route. Pending guidance
     * belongs to the old route and is dropped; a sentence already playing finishes.
     */
    fun resetLastSpoken() {
        voiceQueue.clear(VoiceSource.GUIDANCE, stopCurrent = false)
        lastSpoken = null
    }

    private fun clearGuidance() {
        voiceQueue.clear(VoiceSource.GUIDANCE, stopCurrent = true)
        lastSpoken = null
    }

    private fun completeUtterance(utteranceId: String?) {
        main.post {
            if (utteranceId == null || utteranceId != activeUtteranceId) return@post
            val done = activeUtteranceDone
            clearActiveUtterance()
            done?.invoke()
        }
    }

    private fun clearActiveUtterance() {
        activeUtteranceId = null
        activeUtteranceDone = null
    }

    /**
     * Filter speech announcements based on voice/mute state.
     * Returns the announcement if voice is enabled and not muted, null otherwise.
     */
    fun willVoice(announcement: SpeechAnnouncement?): SpeechAnnouncement? {
        return if (voiceInstructionsEnabled && !isMuted) {
            PluginUtilities.sendEvent(
                VietMapEvents.SPEECH_ANNOUNCEMENT,
                "${announcement?.announcement()}"
            )
            announcement
        } else {
            null
        }
    }

    /**
     * Release all voice resources. Must be called when the view is disposed.
     */
    fun dispose() {
        isDisposed = true
        voiceQueue.clear(null, stopCurrent = true)
        try {
            speechPlayer?.onDestroy()
            speechPlayer = null
        } catch (e: Exception) {
            Log.e(Tag.VIET_MAP_VOICE, "Error destroying speech player: ${e.message}", e)
        }
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
            textToSpeech = null
            isTtsReady = false
        } catch (e: Exception) {
            Log.e(Tag.VIET_MAP_VOICE, "Error destroying TTS: ${e.message}", e)
        }
    }

    // ====== Voice Announcement Building ======

    /**
     * The sentence for the maneuver ahead, in VietMap mode: the street is the banner's
     * primary text, the roundabout exit comes from the step the maneuver leads into.
     * The server's own `announcement` is not appended — the sentence is built from
     * (type, modifier) + street so it matches the banner and is not read twice.
     * Returns null if no valid announcement can be built.
     */
    private fun buildVoiceAnnouncement(routeProgress: RouteProgress): String? {
        val guidance = currentGuidance(routeProgress) ?: return null
        val distanceStepRemaining: Double? =
            routeProgress.currentLegProgress()?.currentStepProgress()?.distanceRemaining()
        val distance = if (distanceStepRemaining != null && distanceStepRemaining > Constant.END_STEP_THRESHOLD)
            routeProgress.stepDistanceRemaining()
        else
            null

        return SpokenInstruction.build(
            type = guidance.primary.type(),
            modifier = guidance.primary.modifier(),
            street = guidance.primary.text(),
            exit = guidance.target?.maneuver()?.exit(),
            distanceMeters = distance,
        ).takeIf { it.isNotBlank() }
    }

    /**
     * A banner plus the step its maneuver leads into. The banner of step i is about the
     * maneuver at the end of step i — i.e. step i+1's maneuver — so the roundabout exit
     * number lives on [target].
     */
    private class Guidance(val primary: BannerText, val target: LegStep?)

    /**
     * Guidance for the current step. A short route can jump straight onto the final
     * `arrive` step, which carries no banner; fall back to the previous step's banner so
     * the arrival is still announced.
     */
    private fun currentGuidance(progress: RouteProgress): Guidance? {
        val leg = progress.currentLegProgress() ?: return null
        leg.currentStep()?.bannerInstructions()?.firstOrNull()?.primary()?.let {
            return Guidance(it, leg.upComingStep() ?: leg.currentStep())
        }
        return leg.previousStep()?.bannerInstructions()?.firstOrNull()?.primary()
            ?.let { Guidance(it, leg.currentStep()) }
    }

    // ====== TTS Configuration (Private) ======

    /**
     * Sealed result for [resolveAvailableTtsLocale].
     */
    private sealed class TtsLocaleResult {
        data class Success(val locale: Locale) : TtsLocaleResult()
        data class MissingData(val preferredLocale: Locale) : TtsLocaleResult()
        data class FallbackSuccess(val locale: Locale) : TtsLocaleResult()
        object NoLocaleAvailable : TtsLocaleResult()
    }

    /**
     * Resolve the best available TTS locale for the given [tts] instance.
     */
    private fun resolveAvailableTtsLocale(tts: TextToSpeech, preferred: Locale): TtsLocaleResult {
        fun isSupported(result: Int?): Boolean =
            result != null &&
                    result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED

        val preferredResult = tts.setLanguage(preferred)
        if (isSupported(preferredResult)) {
            return TtsLocaleResult.Success(preferred)
        }

        val isMissingData = preferredResult == TextToSpeech.LANG_MISSING_DATA
                || preferredResult == TextToSpeech.LANG_NOT_SUPPORTED

        val first = tts.availableLanguages?.firstOrNull { isSupported(tts.setLanguage(it)) }
        if (first != null) {
            return if (isMissingData) TtsLocaleResult.MissingData(preferred)
            else TtsLocaleResult.FallbackSuccess(first)
        }

        if (isSupported(tts.setLanguage(Locale.ENGLISH))) {
            return if (isMissingData) TtsLocaleResult.MissingData(preferred)
            else TtsLocaleResult.FallbackSuccess(Locale.ENGLISH)
        }

        return TtsLocaleResult.NoLocaleAvailable
    }

    /**
     * Core TTS + SpeechPlayer setup.
     */
    private fun initTts(useGoogleEngine: Boolean) {
        try {
            textToSpeech?.let {
                try {
                    it.stop(); it.shutdown()
                } catch (e: Exception) {
                    Log.w(Tag.VIET_MAP_VOICE, "Error shutting down old TTS: ${e.message}")
                }
            }
            isTtsReady = false

            val enginePackage = if (useGoogleEngine) Constant.GOOGLE_TTS_PACKAGE_NAME else null

            val initListener = TextToSpeech.OnInitListener { status ->
                if (isDisposed) {
                    try {
                        textToSpeech?.stop(); textToSpeech?.shutdown()
                    } catch (e: Exception) {
                        Log.w(
                            Tag.VIET_MAP_VOICE,
                            "Error shutting down TTS in disposed state: ${e.message}"
                        )
                    }
                    textToSpeech = null
                    return@OnInitListener
                }

                if (status != TextToSpeech.SUCCESS) {
                    isTtsReady = false
                    return@OnInitListener
                }

                when (val result = resolveAvailableTtsLocale(textToSpeech!!, navigationLanguage)) {
                    is TtsLocaleResult.Success -> {
                        isTtsReady = true
                    }

                    is TtsLocaleResult.MissingData -> {
                        textToSpeech?.setLanguage(Locale.ENGLISH)
                        isTtsReady = true
                        showMissingVoiceDataDialog(
                            preferredLocale = result.preferredLocale,
                            onConfirm = { openTTSVoiceDataSettings() },
                            onDismiss = { /* already set to English above */ }
                        )
                    }

                    is TtsLocaleResult.FallbackSuccess -> {
                        isTtsReady = true
                    }

                    TtsLocaleResult.NoLocaleAvailable -> {
                        isTtsReady = false
                    }
                }
            }

            textToSpeech = if (enginePackage != null) {
                TextToSpeech(context, initListener, enginePackage)
            } else {
                TextToSpeech(context, initListener)
            }
            textToSpeech?.setOnUtteranceProgressListener(utteranceListener)

            try {
                speechPlayer?.onDestroy()
                val speechPlayerProvider = SpeechPlayerProvider(context, "vi", true)
                this.speechPlayer = NavigationSpeechPlayer(speechPlayerProvider)
            } catch (e: Exception) {
                speechPlayer = null
            }

        } catch (e: Exception) {
            isTtsReady = false
        }
    }

    /**
     * Reinitialize TTS after the service binder has died.
     */
    private fun reinitializeTts() {
        if (isDisposed) return
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isDisposed) {
                configure()
            }
        }, 500)
    }

    // ====== Dialog Helpers (Private) ======

    private fun showInstallGoogleTtsDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
        val ctx = activityProvider() ?: context
        Handler(Looper.getMainLooper()).post {
            AlertDialog.Builder(ctx)
                .setTitle("Cài đặt Google TTS")
                .setMessage(
                    "Thiết bị cần cài đặt phần mềm hỗ trợ đọc tiếng Việt.\n\n" +
                            "Bạn có muốn cài đặt ngay không?"
                )
                .setCancelable(false)
                .setPositiveButton("Cài đặt") { dialog, _ ->
                    dialog.dismiss()
                    onConfirm()
                    onDismiss()
                }
                .setNegativeButton("Bỏ qua") { dialog, _ ->
                    dialog.dismiss()
                    onDismiss()
                }
                .show()
        }
    }

    private fun showMissingVoiceDataDialog(
        preferredLocale: Locale,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit
    ) {
        val langDisplay = preferredLocale.displayLanguage
        val ctx = activityProvider() ?: context
        Handler(Looper.getMainLooper()).post {
            AlertDialog.Builder(ctx)
                .setTitle("Thiếu dữ liệu giọng đọc")
                .setMessage(
                    "Không có dữ liệu giọng đọc cho ngôn ngữ \"$langDisplay\".\n\n" +
                            "Bạn có muốn tải dữ liệu giọng đọc ngay không?\n"
                )
                .setCancelable(false)
                .setPositiveButton("Tải ngay") { dialog, _ ->
                    dialog.dismiss()
                    onConfirm()
                    onDismiss()
                }
                .setNegativeButton("Bỏ qua") { dialog, _ ->
                    dialog.dismiss()
                    onDismiss()
                }
                .show()
        }
    }

    // ====== Utility (Private) ======

    private fun isGoogleTTSInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(
                Constant.GOOGLE_TTS_PACKAGE_NAME,
                PackageManager.GET_ACTIVITIES
            ) != null
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun openPlayStoreForGoogleTTS() {
        try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=${Constant.GOOGLE_TTS_PACKAGE_NAME}")
            )
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=${Constant.GOOGLE_TTS_PACKAGE_NAME}")
            )
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        }
    }

    private fun openTTSVoiceDataSettings() {
        val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            setPackage(Constant.GOOGLE_TTS_PACKAGE_NAME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.e(Tag.VIET_MAP_VOICE, "Cannot open TTS voice-data settings: ${e.message}")
        }
    }

    private companion object {
        const val WRONG_WAY_SENTENCE = "Bạn đã đi chệch hướng, vui lòng quay lại lộ trình."
    }
}
