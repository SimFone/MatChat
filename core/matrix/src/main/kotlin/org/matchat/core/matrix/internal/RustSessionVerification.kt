package org.matchat.core.matrix.internal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.matchat.core.matrix.SessionVerification
import org.matchat.core.model.DeviceTrust
import org.matchat.core.model.SasEmoji
import org.matchat.core.model.SasState
import org.matchat.core.model.SyncState
import org.matrix.rustcomponents.sdk.SessionVerificationController
import org.matrix.rustcomponents.sdk.SessionVerificationControllerDelegate
import org.matrix.rustcomponents.sdk.SessionVerificationData
import org.matrix.rustcomponents.sdk.SessionVerificationRequestDetails
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SDK-backed emoji (SAS) verification (S6). Wraps SessionVerificationController and
 * its delegate, mapping callbacks to [SasState]. Delegate callbacks arrive on SDK
 * threads; state is a MutableStateFlow so updates are safe, and suspend controller
 * calls are launched on [scope].
 *
 * The controller is attached for as long as sync runs, so a request from another
 * of this account's devices (S6a) reaches this phone without the screen open.
 */
@Singleton
internal class RustSessionVerification @Inject constructor(
    private val holder: RustMatrixClientHolder,
) : SessionVerification {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<SasState>(SasState.Idle)
    override val state: StateFlow<SasState> = _state.asStateFlow()

    private val attachMutex = Mutex()

    @Volatile private var controller: SessionVerificationController? = null

    /** True when THIS phone sent the request — only the requester starts SAS. */
    @Volatile private var outgoing = false

    init {
        scope.launch {
            holder.syncState.collect { if (it == SyncState.IDLE) detach() else runCatching { attach() } }
        }
    }

    private val delegate = object : SessionVerificationControllerDelegate {
        override fun didReceiveVerificationRequest(details: SessionVerificationRequestDetails) {
            scope.launch { onIncoming(details) }
        }

        override fun didAcceptVerificationRequest() {
            // The other device accepted our request; move on to the SAS emoji exchange.
            if (outgoing) scope.launch { runCatching { controller?.startSasVerification() } }
        }

        override fun didStartSasVerification() = Unit

        override fun didReceiveVerificationData(data: SessionVerificationData) {
            val emojis = (data as? SessionVerificationData.Emojis)?.emojis.orEmpty()
                .map { SasEmoji(symbol = it.symbol(), name = it.description()) }
            if (emojis.isNotEmpty()) _state.value = SasState.Comparing(emojis)
        }

        override fun didFinish() {
            android.util.Log.i(TAG, "verification finished (success)")
            _state.value = SasState.Success
        }
        override fun didFail() {
            android.util.Log.w(TAG, "verification didFail (SAS/MAC rejected by the SDK)")
            endActive()
        }
        override fun didCancel() {
            android.util.Log.w(TAG, "verification didCancel (cancelled by a side or timed out)")
            endActive()
        }
    }

    /**
     * Only a verified phone may vouch for another device, only for this account's
     * own devices, and only one flow at a time — anything else is ignored.
     */
    private suspend fun onIncoming(details: SessionVerificationRequestDetails) {
        val ownId = holder.ownUserId()
        val acceptable = ownId != null &&
            details.senderProfile.userId == ownId &&
            holder.deviceTrust.value == DeviceTrust.VERIFIED &&
            !_state.value.isActive()
        if (!acceptable) return
        runCatching {
            controller?.acknowledgeVerificationRequest(details.senderProfile.userId, details.flowId)
            outgoing = false
            _state.value = SasState.Incoming(details.deviceDisplayName ?: details.deviceId, details.deviceId)
        }.onFailure { android.util.Log.w(TAG, "acknowledge failed: ${it.message}", it) }
    }

    private suspend fun attach(): SessionVerificationController = attachMutex.withLock {
        controller ?: holder.requireClient().getSessionVerificationController().also {
            it.setDelegate(delegate)
            controller = it
        }
    }

    private fun detach() {
        controller?.setDelegate(null)
        controller = null
        reset()
    }

    override suspend fun start() {
        runCatching {
            val c = attach()
            outgoing = true
            _state.value = SasState.Requested
            c.requestDeviceVerification()
        }.onFailure {
            // Surface the failure instead of hanging on "waiting for device" forever
            // (the ViewModel swallows start() so the cause would otherwise be silent).
            android.util.Log.w(TAG, "verification request failed: ${it.message}", it)
            _state.value = SasState.Cancelled
        }
    }

    override suspend fun accept() {
        if (_state.value !is SasState.Incoming) return
        _state.value = SasState.Requested
        runCatching { controller?.acceptVerificationRequest() }.onFailure {
            android.util.Log.w(TAG, "acceptVerificationRequest failed: ${it.message}", it)
            _state.value = SasState.Cancelled
        }
    }

    override suspend fun approve() {
        // Don't swallow the approve error: if approveVerification() throws (wrong
        // state, keys), we want it in the log, not a silent later "cancel".
        runCatching { controller?.approveVerification() }
            .onFailure { android.util.Log.w(TAG, "approveVerification failed: ${it.message}", it) }
    }

    override suspend fun decline() {
        runCatching { controller?.declineVerification() }
        _state.value = SasState.Cancelled
    }

    override suspend fun cancel() = reset()

    /** Back to Idle, cancelling any flow still open (the screen was left mid-way).
     *  The controller stays attached so incoming requests still arrive. */
    override fun reset() {
        val wasActive = _state.value.isActive()
        outgoing = false
        _state.value = SasState.Idle
        if (wasActive) scope.launch { runCatching { controller?.cancelVerification() } }
    }

    /** A cancel we caused ourselves arrives after [reset]; don't report it as a failure. */
    private fun endActive() {
        if (_state.value.isActive()) _state.value = SasState.Cancelled
    }

    private fun SasState.isActive() =
        this is SasState.Incoming || this == SasState.Requested || this is SasState.Comparing

    private companion object {
        const val TAG = "SessionVerify"
    }
}
