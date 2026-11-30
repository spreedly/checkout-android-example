package com.spreedly.example.screens.googlepay

import android.content.Context
import androidx.compose.runtime.State
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spreedly.app.BuildConfig
import com.spreedly.example.AuthService
import com.spreedly.example.DemoBackend
import com.spreedly.example.api.PurchaseAPIClient
import com.spreedly.example.api.PurchaseException
import com.spreedly.example.repository.PaymentMethodRepository
import com.spreedly.example.safeFailureMessage
import com.spreedly.example.screens.common.Product
import com.spreedly.example.utils.DemoPaymentAuthCoordinator
import com.spreedly.example.utils.PaymentResultHandler
import com.spreedly.example.utils.SdkSessionManager
import com.spreedly.example.utils.shouldCloseSheetAfterAuthRefresh
import com.spreedly.googlepay.GooglePayAttemptFailure
import com.spreedly.googlepay.GooglePayCheckoutListener
import com.spreedly.googlepay.GooglePayErrorCode
import com.spreedly.googlepay.GooglePayPaymentSummary
import com.spreedly.googlepay.googlePayErrorCode
import com.spreedly.sdk.Spreedly
import com.spreedly.sdk.models.GooglePayAddress
import com.spreedly.sdk.models.GooglePayAssuranceDetails
import com.spreedly.sdk.ui.ThreeDSChallengeResult
import com.spreedly.threeds.SpreedlyThreeDSProvider
import io.ktor.client.plugins.ResponseException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the last Google Pay checkout ended with, as the screen shows it. */
sealed interface GooglePayResult {
    data class Completed(
        val token: String,
        val googlePayType: String?,
        val cardType: String?,
        val lastFour: String?,
        val assurance: GooglePayAssuranceDetails? = null,
        val billingAddress: GooglePayAddress? = null,
        val email: String? = null,
        val shippingAddress: GooglePayAddress? = null,
    ) : GooglePayResult {
        // Holds the shopper's email and addresses, so the generated toString is replaced.
        override fun toString(): String = "GooglePayResult.Completed(<redacted>)"
    }

    data class Failed(val code: String, val message: String) : GooglePayResult

    data object Canceled : GooglePayResult
}

class GooglePayPaymentViewModel(
    private val context: Context,
    val spreedlySdk: Spreedly = Spreedly(),
    private val purchaseClient: PurchaseAPIClient =
        PurchaseAPIClient(PurchaseAPIClient.ServerConfig(baseURL = DemoBackend.baseUrl())),
    private val sdkSessionManager: SdkSessionManager = SdkSessionManager(AuthService()),
    // The retain call goes through the repository, not the purchase client: that client logs every request URL, and
    // the retain URL carries the payment method token.
    private val paymentMethodRepository: PaymentMethodRepository = PaymentMethodRepository(context),
) : ViewModel() {
    private val paymentResultHandler = PaymentResultHandler(paymentMethodRepository)

    // A signed set of auth parameters creates one payment method; the next checkout needs a fresh set.
    private val authCoordinator = DemoPaymentAuthCoordinator(sdkSessionManager)

    private val _form = MutableStateFlow(GooglePayForm())
    val form: StateFlow<GooglePayForm> = _form.asStateFlow()

    private val _sdkReady = MutableStateFlow(false)
    val sdkReady: StateFlow<Boolean> = _sdkReady.asStateFlow()

    private val _result = MutableStateFlow<GooglePayResult?>(null)
    val result: StateFlow<GooglePayResult?> = _result.asStateFlow()

    private val _purchase = MutableStateFlow<GooglePayPurchaseState?>(null)
    val purchase: StateFlow<GooglePayPurchaseState?> = _purchase.asStateFlow()

    // The form the open sheet was started from. The sheet's wallet button reads it so the wallet request and the
    // purchase come from one snapshot, taken at the tap.
    private val _sheetForm = MutableStateFlow<GooglePayForm?>(null)
    val sheetForm: StateFlow<GooglePayForm?> = _sheetForm.asStateFlow()

    // Off for a one-time payment: Google Pay data is for the current transaction unless the shopper agrees. The
    // merchant-initiated types start on, because their later charges need the retained payment method.
    private val _retain = MutableStateFlow(false)
    val retain: StateFlow<Boolean> = _retain.asStateFlow()

    private val _retainMessage = MutableStateFlow<String?>(null)
    val retainMessage: StateFlow<String?> = _retainMessage.asStateFlow()

    // The transaction whose 3DS challenge is on screen, and the payment method to retain once it is done.
    private var pendingTransactionToken: String? = null
    private var paymentMethodToRetain: String? = null

    // The retain choice at the moment the result arrived: the switch can change while the purchase still runs.
    private var retainChosenForPurchase = false

    // Set when a failed attempt already fetched a new signed set, so the failure that ends the checkout does not
    // fetch a second one.
    private var refreshedForFailedAttempt = false

    // One purchase and one retain call belong to one checkout. Starting a new checkout or resetting cancels them,
    // so a late answer cannot change the screen or retain another checkout's payment method. The purchase client
    // reports a cancelled request as a network error, so both jobs call ensureActive() before they write state:
    // without it the cancelled job shows that error over the current checkout. Cancelling the client job does
    // not undo a charge the server already made.
    private var purchaseJob: Job? = null
    private var retainJob: Job? = null

    private val _checkoutNote = MutableStateFlow<String?>(null)

    /** The latest note from the checkout listener (an approved card or a failed attempt) until the result arrives. */
    val checkoutNote: StateFlow<String?> = _checkoutNote.asStateFlow()

    // The form the open sheet was started with. Edits keep updating it until the button is tapped, then it stays
    // until that launch fails, the checkout ends or the sheet closes, so the purchase matches the sheet and not a
    // later edit.
    private var launchedForm: GooglePayForm? = null

    // The frozen form, kept when the screen closes the sheet itself because it could not fetch a new signed set:
    // the close releases the freeze, and Google's sheet can still complete, so that result must buy with this form.
    // Cleared by any result, by a new checkout and by a reset.
    private var formForLateResult: GooglePayForm? = null

    private val _purchaseForm = MutableStateFlow<GooglePayForm?>(null)

    /** The form the last purchase was made from, or `null` when none ran. */
    val purchaseForm: StateFlow<GooglePayForm?> = _purchaseForm.asStateFlow()

    @Volatile
    private var launchedFormLocked = false

    // Set only by the tap that took the lock, and cleared once that tap's launch result is known.
    // A later tap while a sheet is already open must not release the form that sheet was started with.
    @Volatile
    private var awaitingLaunch = false

    // True while the freeze was taken by openSheet, so a sheet that closes without a result can release it.
    @Volatile
    private var frozenBySheet = false

    /** Records the form the visible button was built from. Ignored while a checkout is open. */
    fun bindLaunchedForm(form: GooglePayForm) {
        if (!launchedFormLocked) launchedForm = form
    }

    /**
     * The shopper tapped the button built from [form]. Freeze that form so a later edit cannot change the purchase.
     * A tap while a checkout is already frozen does not replace it: that tap does not open another sheet.
     */
    fun onCheckoutTapped(form: GooglePayForm) {
        if (launchedFormLocked) {
            awaitingLaunch = false
            return
        }
        launchedForm = form
        launchedFormLocked = true
        awaitingLaunch = true
        // A new checkout is its own: a fetch for an earlier checkout whose result never came does not cover it.
        refreshedForFailedAttempt = false
        formForLateResult = null
    }

    /**
     * Whether the payment sheet is open. The SDK owns this state: the sheet hides itself after a completed payment
     * and on Close, so a copy here could drift.
     */
    val sheetVisible: State<Boolean> get() = spreedlySdk.showBottomSheet

    /**
     * Opens the payment sheet, with the Google Pay button in its wallet row, from [form]. The form is frozen the way
     * a tap on the Google Pay button freezes it, so a purchase after a card or a Google Pay payment in the sheet
     * matches what the sheet was opened with. Returns `false` and opens nothing while the SDK is not ready, a sheet is
     * already open, or a Google Pay checkout still holds the form.
     */
    fun openSheet(form: GooglePayForm): Boolean {
        if (!_sdkReady.value || sheetVisible.value || launchedFormLocked) return false
        onCheckoutTapped(form)
        // The sheet opens right away, so there is no launch result to wait for: a refused tap inside the sheet must
        // not release the form it was opened with.
        awaitingLaunch = false
        frozenBySheet = true
        _sheetForm.value = form
        spreedlySdk.expressCheckout()
        return true
    }

    /** The tap did not open a sheet. Release the freeze only when this tap was the one that took it. */
    fun onCheckoutNotStarted() {
        if (!awaitingLaunch) return
        releaseLaunchedForm()
    }

    /**
     * The payment sheet is closed. Releases the freeze only when openSheet took it and no result has released it
     * yet, so a close that sends no result cannot leave the Express button disabled, and a close after a result
     * cannot drop a freeze a later Google Pay tap took.
     */
    fun onSheetClosed() {
        _sheetForm.value = null
        if (frozenBySheet) releaseLaunchedForm()
    }

    private fun releaseLaunchedForm() {
        frozenBySheet = false
        awaitingLaunch = false
        launchedFormLocked = false
        launchedForm = _form.value
    }

    /** Shows what the SDK reports while the sheet is open; the final result still comes from the result flow. */
    val checkoutListener = object : GooglePayCheckoutListener() {
        override fun onPaymentAuthorized(summary: GooglePayPaymentSummary) {
            _checkoutNote.value = authorizedNote(summary)
        }

        override fun onAttemptFailed(failure: GooglePayAttemptFailure) {
            _checkoutNote.value = attemptFailedNote(failure)
            // The attempt is over and may have spent the signed set the card form in the sheet shares. Fetching a
            // fresh one now means the next attempt, and the card form once Google's sheet closes, do not get a 401.
            refreshAuthForNextCheckout()
            refreshedForFailedAttempt = true
        }
    }

    private val _sdkError = MutableStateFlow<String?>(null)
    val sdkError: StateFlow<String?> = _sdkError.asStateFlow()

    val products = listOf(
        Product("Sunglasses", "Premium UV protection", 4400, "\uD83D\uDD76\uFE0F"),
        Product("Watch", "Swiss precision", 19900, "\u231A"),
        Product("Headphones", "Noise cancelling", 29900, "\uD83C\uDFA7"),
        Product("Camera", "Professional grade", 89900, "\uD83D\uDCF7"),
        Product("Laptop", "Ultra portable", 129900, "\uD83D\uDCBB"),
        Product("Phone", "Latest model", 99900, "\uD83D\uDCF1"),
    )

    init {
        initializeSdk()
    }

    /** Initializes the SDK; on failure the screen shows the reason and offers [retryInitialization]. */
    private fun initializeSdk() {
        _sdkError.value = null
        viewModelScope.launch {
            val outcome = sdkSessionManager.initializeSdk(
                sdk = spreedlySdk,
                context = context.applicationContext,
                environmentKey = BuildConfig.ENVIRONMENT_KEY,
            )
            _sdkReady.value = outcome.isSuccess
            if (outcome.isSuccess) {
                observeResults()
            } else {
                _sdkError.value = outcome.exceptionOrNull()?.safeFailureMessage("Initialization failed")
                    ?: "Initialization failed"
            }
        }
    }

    fun retryInitialization() {
        if (!_sdkReady.value) initializeSdk()
    }

    fun update(change: (GooglePayForm) -> GooglePayForm) {
        val before = _form.value.paymentType
        _form.update(change)
        val after = _form.value.paymentType
        if (after != before) _retain.value = after != GooglePayPaymentType.ONE_TIME
    }

    fun fillSampleValues() {
        _form.value = GooglePayForm.sampleFor(_form.value.paymentType, Instant.now())
    }

    fun setRetain(enabled: Boolean) {
        _retain.value = enabled
    }

    fun newTransactionId(): String = UUID.randomUUID().toString()

    fun reset() {
        // A reset while the sheet is open would drop the form the tap froze, and the purchase would
        // then use whatever is on screen when the result arrives.
        if (launchedFormLocked) return
        _form.value = GooglePayForm()
        _sheetForm.value = null
        releaseLaunchedForm()
        _purchaseForm.value = null
        _result.value = null
        _checkoutNote.value = null
        clearPurchase()
        paymentMethodToRetain = null
        retainChosenForPurchase = false
        refreshedForFailedAttempt = false
        formForLateResult = null
        _retain.value = _form.value.paymentType != GooglePayPaymentType.ONE_TIME
    }

    /** Forgets the purchase, its retain message and any 3DS step-up still pending. */
    private fun clearPurchase() {
        purchaseJob?.cancel()
        retainJob?.cancel()
        purchaseJob = null
        retainJob = null
        _purchase.value = null
        _retainMessage.value = null
        pendingTransactionToken = null
    }

    // A retry after a failed refresh initializes the SDK again; a second collector would run every purchase twice.
    private var resultsObserved = false

    internal fun observeResults() {
        if (resultsObserved) return
        resultsObserved = true
        observeChallengeResults()
        paymentResultHandler.observeResults(
            sdk = spreedlySdk,
            scope = viewModelScope,
            onCompleted = {
                _checkoutNote.value = null
                refreshedForFailedAttempt = false
                refreshAuthForNextCheckout()
                clearPurchase()
                paymentMethodToRetain = it.token
                retainChosenForPurchase = _retain.value
                val purchaseForm = formForLateResult ?: launchedForm ?: _form.value
                formForLateResult = null
                _purchaseForm.value = purchaseForm
                releaseLaunchedForm()
                startPurchase(it.token, purchaseForm)
                val details = it.paymentMethodResponse?.transaction?.paymentMethod
                _result.value = GooglePayResult.Completed(
                    token = it.token,
                    googlePayType = it.googlePayType,
                    cardType = details?.cardType,
                    lastFour = details?.lastFourDigits,
                    assurance = it.googlePayAssuranceDetails,
                    billingAddress = it.googlePayBillingAddress,
                    email = it.googlePayEmail,
                    shippingAddress = it.googlePayShippingAddress,
                )
            },
            onFailed = {
                _checkoutNote.value = null
                // While the payment sheet is open, any Google Pay failure locks its card form until the app initializes again
                val needsNewSet = it.googlePayErrorCode in TOKENIZE_ERROR_CODES || sheetVisible.value
                if (needsNewSet && !refreshedForFailedAttempt) refreshAuthForNextCheckout()
                refreshedForFailedAttempt = false
                formForLateResult = null
                releaseLaunchedForm()
                clearPurchase()
                _result.value = GooglePayResult.Failed(
                    code = it.googlePayErrorCode?.name ?: "UNKNOWN",
                    message = it.getDescription(),
                )
            },
            onCanceled = {
                _checkoutNote.value = null
                refreshedForFailedAttempt = false
                formForLateResult = null
                releaseLaunchedForm()
                clearPurchase()
                _result.value = GooglePayResult.Canceled
            },
        )
    }

    /** Fetches a fresh set of signed auth parameters in the background, so the next checkout can tokenize. */
    private fun refreshAuthForNextCheckout() {
        authCoordinator.markAuthConsumed()
        viewModelScope.launch {
            authCoordinator
                .refreshAuthIfNeeded(spreedlySdk, context.applicationContext, BuildConfig.ENVIRONMENT_KEY)
                .onSuccess {
                    // A new set is in place, so a Retry left by an earlier failed refresh has nothing left to do.
                    if (resultsObserved) {
                        _sdkReady.value = true
                        _sdkError.value = null
                    }
                }
                .onFailure {
                    // The set is spent and there is no new one: do not offer another checkout until a retry works.
                    _sdkReady.value = false
                    _sdkError.value = it.safeFailureMessage("Could not fetch new auth parameters")
                    // The open sheet's wallet row would still offer Google Pay, and Retry sits behind the sheet.
                    if (shouldCloseSheetAfterAuthRefresh(refreshed = false, sheetOpen = sheetVisible.value)) {
                        if (launchedFormLocked) formForLateResult = launchedForm
                        spreedlySdk.hideBottomSheet()
                    }
                }
        }
    }

    /** Creates the transaction for the payment method; the token from the sheet moves no money by itself. */
    private fun startPurchase(paymentMethodToken: String, form: GooglePayForm) {
        val amount = form.amountInCents()
        if (amount == null) {
            _purchase.value = GooglePayPurchaseState.Failed("The total price is not a valid amount")
            return
        }
        if (amount == 0) {
            _purchase.value = GooglePayPurchaseState.NothingDue
            retainIfWanted(paymentMethodToken)
            return
        }
        _purchase.value = GooglePayPurchaseState.InProgress
        purchaseJob = viewModelScope.launch {
            val state = try {
                GooglePayPurchase.interpret(
                    purchaseClient.purchase(
                        paymentMethodToken = paymentMethodToken,
                        amount = amount,
                        currencyCode = form.currencyCode,
                        redirectUrl = SpreedlyThreeDSProvider.redirectUrl(context, REDIRECT_PATH),
                    ),
                )
            } catch (e: PurchaseException.ServerError) {
                GooglePayPurchaseState.Failed("Purchase failed with status ${e.statusCode}: ${e.message}")
            } catch (e: PurchaseException) {
                GooglePayPurchaseState.Failed(e.message ?: "Purchase failed")
            }
            // The purchase client turns a cancelled request into a network error, so this point is reached
            // after a reset or a newer checkout cancelled the job. Stop before the stale answer is shown.
            ensureActive()
            _purchase.value = state
            when (state) {
                is GooglePayPurchaseState.Pending -> runChallenge(state.transactionToken)
                is GooglePayPurchaseState.Succeeded -> retainIfWanted(paymentMethodToken)
                else -> Unit
            }
        }
    }

    /** The gateway wants a 3DS step-up: the challenge sheet on the screen runs it and reports on the flow below. */
    private suspend fun runChallenge(transactionToken: String) {
        pendingTransactionToken = transactionToken
        spreedlySdk.showThreeDSChallenge(transactionToken)
    }

    private fun observeChallengeResults() {
        viewModelScope.launch {
            spreedlySdk.threeDSChallengeResultFlow.collect { challenge ->
                val transactionToken = pendingTransactionToken ?: return@collect
                when (challenge) {
                    is ThreeDSChallengeResult.Success -> {
                        spreedlySdk.hideThreeDSChallenge()
                        pendingTransactionToken = null
                        _purchase.value = GooglePayPurchaseState.Succeeded(transactionToken, "authenticated with 3DS")
                        paymentMethodToRetain?.let { retainIfWanted(it) }
                    }
                    is ThreeDSChallengeResult.Failed -> {
                        spreedlySdk.hideThreeDSChallenge()
                        pendingTransactionToken = null
                        _purchase.value = GooglePayPurchaseState.Failed(challenge.getDescription(), transactionToken)
                    }
                    ThreeDSChallengeResult.Canceled -> {
                        pendingTransactionToken = null
                        _purchase.value = GooglePayPurchaseState.Failed(
                            "The 3DS challenge was canceled",
                            transactionToken,
                        )
                    }
                    ThreeDSChallengeResult.Initial -> Unit
                }
            }
        }
    }

    /** Retains the payment method so the merchant's server can make later charges with it. */
    private fun retainIfWanted(token: String) {
        if (!retainChosenForPurchase) return
        retainJob = viewModelScope.launch {
            val message = paymentMethodRepository.retainPaymentMethod(token).fold(
                onSuccess = { "Payment method retained" },
                onFailure = { error ->
                    // runCatching in the service also catches a cancellation: keep it a cancellation.
                    if (error is CancellationException) throw error
                    // The error's own text can carry the request URL, so only the status is shown.
                    (error as? ResponseException)?.response?.status?.value
                        ?.let { "Retain failed with status $it" } ?: "Retain failed"
                },
            )
            ensureActive()
            _retainMessage.value = message
        }
    }

    private companion object {
        const val REDIRECT_PATH = "threeds/complete"

        // A checkout that failed after trying to tokenize has used its auth parameters, too.
        val TOKENIZE_ERROR_CODES = setOf(GooglePayErrorCode.TOKENIZE_FAILED, GooglePayErrorCode.TOKENIZE_TIMEOUT)
    }
}

/** The line shown once the shopper approved a card: the network and last digits Google reported. */
internal fun authorizedNote(summary: GooglePayPaymentSummary): String =
    "Approved in the sheet: ${summary.cardNetwork ?: "card"}" + (summary.last4?.let { " ending $it" } ?: "") +
        ". Creating the payment method..."

/**
 * The line shown when one attempt failed and Google's sheet is still open. Whether another card can work depends on
 * whether the attempt reached Spreedly, which the sheet's own text already says, so the note only reports what
 * the SDK gave: the code, Spreedly's HTTP status and its error key (an identifier, never a message).
 */
internal fun attemptFailedNote(failure: GooglePayAttemptFailure): String {
    val status = failure.httpStatus?.let { ", HTTP $it" } ?: ""
    val key = failure.spreedlyErrorKey?.let { ", $it" } ?: ""
    return "Attempt failed (${failure.code.name}$status$key). Follow the message in Google's sheet."
}
