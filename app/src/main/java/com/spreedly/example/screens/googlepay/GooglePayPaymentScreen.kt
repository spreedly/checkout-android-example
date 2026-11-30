package com.spreedly.example.screens.googlepay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spreedly.example.samplebackend.rememberSampleAppOwnerSecret
import com.spreedly.example.screens.common.PaymentErrorCard
import com.spreedly.example.screens.common.PaymentSuccessCard
import com.spreedly.example.screens.common.WalletButtonHost
import com.spreedly.example.ui.theme.Spacing
import com.spreedly.example.viewmodel.googlePayPaymentViewModel
import com.spreedly.googlepay.ui.GooglePayButtonListener
import com.spreedly.googlepay.ui.GooglePayUnavailableReason
import com.spreedly.googlepay.GooglePayCheckoutListener
import com.spreedly.googlepay.ui.GooglePayWalletButton
import com.spreedly.paymentsheet.SpreedlyBottomSheet
import com.spreedly.sdk.models.GooglePayAddress
import com.spreedly.sdk.ui.wallet.SpreedlyWalletButton
import com.spreedly.security.SecureScreen
import com.spreedly.threeds.ui.ThreeDSChallengeSheet

/**
 * Google Pay config playground: every control maps to one field of the SDK's config, required fields
 * start empty with the SDK's own validation messages, and the button appears only once the config is
 * valid and Google says the shopper can pay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GooglePayPaymentScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The form takes a test card number and the result holds tokens and shopper data, so the whole screen is secured.
    SecureScreen()
    val viewModel = googlePayPaymentViewModel()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val sdkReady by viewModel.sdkReady.collectAsStateWithLifecycle()
    val sdkError by viewModel.sdkError.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val purchase by viewModel.purchase.collectAsStateWithLifecycle()
    val retain by viewModel.retain.collectAsStateWithLifecycle()
    val retainMessage by viewModel.retainMessage.collectAsStateWithLifecycle()
    val checkoutNote by viewModel.checkoutNote.collectAsStateWithLifecycle()
    val purchaseForm by viewModel.purchaseForm.collectAsStateWithLifecycle()
    val sheetOpen by viewModel.sheetVisible
    val frozenSheetForm by viewModel.sheetForm.collectAsStateWithLifecycle()
    val sampleOwner = rememberSampleAppOwnerSecret()
    val ownerMetadata = remember(sampleOwner) { sampleOwner.ownerMetadata() }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Google Pay") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(Spacing.screenPadding)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (sdkError != null && !sdkReady) {
                OutlinedButton(onClick = viewModel::retryInitialization) { Text("Retry SDK initialization") }
            }
            GooglePaySections(
                form = form,
                products = viewModel.products,
                onChange = viewModel::update,
                newTransactionId = viewModel::newTransactionId,
            )
            GooglePayFormActions(onFillSampleValues = viewModel::fillSampleValues, onReset = viewModel::reset)
            GooglePayStarter(
                form = form,
                sdkReady = sdkReady,
                checkoutListener = viewModel.checkoutListener,
                checkoutNote = checkoutNote,
                onButtonForm = viewModel::bindLaunchedForm,
                onCheckoutTapped = viewModel::onCheckoutTapped,
                onCheckoutNotStarted = viewModel::onCheckoutNotStarted,
                sheetOpen = sheetOpen,
                onOpenSheet = viewModel::openSheet,
            )
            SwitchRow(
                label = "Retain the payment method for later charges",
                checked = retain,
                description = "After a successful purchase the sample asks the backend to keep the payment method, " +
                    "so a later charge (a subscription) can use it. Without it the payment method stays cached " +
                    "and is not meant for later charges. It starts off for a one-time payment, because the shopper " +
                    "has not agreed to keep it, and on for the merchant-initiated types. The SDK itself never retains.",
                onCheckedChange = viewModel::setRetain,
            )
            result?.let { GooglePayResultCard(it, purchase, retainMessage, purchaseForm ?: form) }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
    // Runs the 3DS step-up for a pending purchase; it draws nothing while no challenge is open.
    ThreeDSChallengeSheet(sdk = viewModel.spreedlySdk)
    // The payment sheet draws nothing until the SDK shows it. Its wallet row carries the same Google Pay button as the
    // screen, built from the same config and style.
    // The button is built from the form the tap froze, the same one the purchase uses, not from a later recomposition.
    val sheetForm = frozenSheetForm ?: form
    val sheetWallets = remember(sheetForm, ownerMetadata, viewModel.checkoutListener) {
        listOf<SpreedlyWalletButton>(
            GooglePayWalletButton(
                sheetForm.toConfig(ownerMetadata),
                sheetForm.buttonStyle(),
                checkoutListener = viewModel.checkoutListener,
            ),
        )
    }
    LaunchedEffect(sheetOpen) { if (!sheetOpen) viewModel.onSheetClosed() }
    // The sample's retain switch is the only retention decision, so the sheet's own save checkbox is hidden.
    SpreedlyBottomSheet(
        sdk = viewModel.spreedlySdk,
        walletButtons = sheetWallets,
        showSavePaymentCheckbox = false,
        tokenizationMetadata = sampleOwner.ownerMetadataAsAny(),
    )
}

@Composable
private fun GooglePayResultCard(
    result: GooglePayResult,
    purchase: GooglePayPurchaseState?,
    retainMessage: String?,
    form: GooglePayForm,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle("Result")
        when (result) {
            is GooglePayResult.Completed -> {
                PaymentSuccessCard(message = resultText(result))
                when (purchaseCardFor(purchase)) {
                    PurchaseCard.SUCCESS -> PaymentSuccessCard(message = purchaseText(purchase))
                    PurchaseCard.ERROR -> PaymentErrorCard(message = purchaseText(purchase))
                    PurchaseCard.NEUTRAL -> Text(text = purchaseText(purchase), style = MaterialTheme.typography.bodyMedium)
                }
                retainMessage?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
                if (form.paymentType != GooglePayPaymentType.ONE_TIME) {
                    Text(text = LATER_CHARGES_NOTE, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = "The purchase sends totalPrice ${form.totalPrice} and currencyCode ${form.currencyCode} " +
                        "as they were when Google Pay was started; Google requires them to match what you authorize.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            is GooglePayResult.Failed -> PaymentErrorCard(message = resultText(result))
            GooglePayResult.Canceled -> Text(text = resultText(result), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * Why the button can be missing even with a valid form, with the SDK's reason when it gave one: Google answered that
 * the shopper cannot pay (`NOT_READY`), Play services failed (`PLAY_ERROR`) or took too long (`TIMEOUT`).
 */
internal fun buttonUnavailableNote(reason: GooglePayUnavailableReason?): String =
    "Google Pay is not available" + (reason?.let { " (${it.name})" } ?: "") + ": Google reports this device or " +
        "account cannot pay with these settings, or Play services did not answer. Change a setting to check again."

/** What the merchant's server sends for the later charges; the app never makes them. */
private const val LATER_CHARGES_NOTE =
    "This sample's first purchase sends no stored-credential fields. In your own integration the first server " +
        "charge sends stored_credential_initiator \"cardholder\" and a stored_credential_reason_type, and later " +
        "charges (your server, with the retained token) send \"merchant\" and the same reason type."

/** One line of an address for the on-screen result: place, region, postal code and country. */
internal fun addressSummary(address: GooglePayAddress): String =
    listOfNotNull(address.locality, address.administrativeArea, address.postalCode, address.countryCode)
        .joinToString(" ")

private fun resultText(result: GooglePayResult): String =
    when (result) {
        is GooglePayResult.Completed ->
            "Payment method tokenized (no charge yet).\nSpreedly payment method token:\n${result.token}\n" +
                "googlePayType: ${result.googlePayType}\ncardType: ${result.cardType}, last four: ${result.lastFour}" +
                (
                    result.assurance?.let {
                        "\nassurance: accountVerified=${it.accountVerified}, " +
                            "cardHolderAuthenticated=${it.cardHolderAuthenticated}"
                    } ?: ""
                    ) +
                (result.email?.let { "\nemail: $it" } ?: "") +
                (result.billingAddress?.let { "\nbilling: ${addressSummary(it)}" } ?: "") +
                (result.shippingAddress?.let { "\nship to: ${addressSummary(it)}" } ?: "")
        is GooglePayResult.Failed -> "Failed\ncode: ${result.code}\nmessage: ${result.message}"
        GooglePayResult.Canceled -> "Canceled"
    }

/** How the purchase line is drawn: a token alone, a pending or skipped purchase is not a success. */
internal enum class PurchaseCard { SUCCESS, ERROR, NEUTRAL }

internal fun purchaseCardFor(purchase: GooglePayPurchaseState?): PurchaseCard =
    when (purchase) {
        is GooglePayPurchaseState.Succeeded -> PurchaseCard.SUCCESS
        is GooglePayPurchaseState.Failed -> PurchaseCard.ERROR
        else -> PurchaseCard.NEUTRAL
    }

private fun purchaseText(purchase: GooglePayPurchaseState?): String =
    when (purchase) {
        null -> "Purchase API token: purchase not run"
        GooglePayPurchaseState.InProgress -> "Purchase API token: purchase in progress..."
        GooglePayPurchaseState.NothingDue -> "Purchase API token: nothing is due now, so no purchase was made"
        is GooglePayPurchaseState.Succeeded ->
            "Purchase API token (transaction):\n${purchase.transactionToken}\nstate: ${purchase.state}"
        is GooglePayPurchaseState.Pending ->
            "Purchase API token (transaction):\n${purchase.transactionToken}\n" +
                "state: ${purchase.state}; the gateway needs a 3DS step-up, shown on this screen"
        is GooglePayPurchaseState.Failed ->
            "Purchase failed: ${purchase.message}" +
                (purchase.transactionToken?.let { "\nTransaction token: $it" } ?: "")
    }

/**
 * The Google Pay button and the Express sheet launcher for a valid [form]. A form with any issue, or an SDK that is not
 * ready, replaces both with a note, so no checkout can start from it. Internal so a test can pin that.
 */
@Composable
internal fun GooglePayStarter(
    form: GooglePayForm,
    sdkReady: Boolean,
    checkoutListener: GooglePayCheckoutListener,
    checkoutNote: String?,
    onButtonForm: (GooglePayForm) -> Unit,
    onCheckoutTapped: (GooglePayForm) -> Unit,
    onCheckoutNotStarted: () -> Unit,
    sheetOpen: Boolean,
    onOpenSheet: (GooglePayForm) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ownerMetadata = rememberSampleAppOwnerSecret().ownerMetadata()
    val issues = form.issues()
    val formInvalid = issues.isNotEmpty() || form.buttonRadiusError() != null
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (formInvalid || !sdkReady) {
            PoliteNote(
                text = if (formInvalid) {
                    "Fix the fields above to show the button."
                } else {
                    "Waiting for the SDK."
                },
            )
            return@Column
        }
        val config = form.toConfig(ownerMetadata)
        val style = form.buttonStyle()
        // The form the button is showing, until the tap freezes it. After that this call is ignored.
        LaunchedEffect(form) { onButtonForm(form) }
        var unavailableReason by remember { mutableStateOf<GooglePayUnavailableReason?>(null) }
        val wallet: SpreedlyWalletButton = remember(config, style, checkoutListener, ownerMetadata) {
            GooglePayWalletButton(
                config,
                style,
                listener = object : GooglePayButtonListener() {
                    override fun onReady() {
                        unavailableReason = null
                    }

                    override fun onUnavailable(reason: GooglePayUnavailableReason) {
                        unavailableReason = reason
                    }

                    override fun onTapped() {
                        onCheckoutTapped(form)
                    }

                    override fun onCheckoutNotStarted() {
                        onCheckoutNotStarted()
                    }
                },
                checkoutListener = checkoutListener,
            )
        }
        WalletButtonHost(button = wallet, modifier = Modifier.fillMaxWidth()) {
            PoliteNote(text = buttonUnavailableNote(unavailableReason))
        }
        ExpressSheetButton(sheetOpen = sheetOpen, onClick = { onOpenSheet(form) })
        checkoutNote?.let { PoliteNote(text = it) }
    }
}

internal const val EXPRESS_SHEET_BUTTON_LABEL = "Express checkout (bottom sheet)"

/**
 * Opens the payment sheet from the same form as the Google Pay button above it. The sheet is modal, so the Google Pay
 * button on this screen cannot be tapped while it is open; this one is disabled as well, to say so.
 */
@Composable
internal fun ExpressSheetButton(sheetOpen: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onClick, enabled = !sheetOpen, modifier = modifier.fillMaxWidth()) {
        Text(EXPRESS_SHEET_BUTTON_LABEL)
    }
}

/**
 * The two form actions. They share a row while they fit and wrap onto a second line when they do not, so a large
 * font never squeezes a label.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GooglePayFormActions(onFillSampleValues: () -> Unit, onReset: () -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        OutlinedButton(onClick = onFillSampleValues) { Text("Fill sample values") }
        OutlinedButton(onClick = onReset) { Text("Reset") }
    }
}
