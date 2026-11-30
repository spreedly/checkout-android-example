package com.spreedly.example.screens.bottomsheet

import android.annotation.SuppressLint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Payment
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.spreedly.example.MerchantMaskToggleBar
import com.spreedly.example.samplebackend.rememberSampleAppOwnerSecret
import com.spreedly.example.optionalfields.DemoOptionalFieldConfigCard
import com.spreedly.example.qa.ExpressDisplayConfigBar
import com.spreedly.sdk.ui.CardNumberFormat
import com.spreedly.sdk.ui.PaymentSheetDisplayConfig
import com.spreedly.example.ui.components.ThemeConfigurationCard
import com.spreedly.example.ui.components.ThemeConfigurationStyle
import com.spreedly.example.viewmodel.bottomSheetPaymentViewModel
import com.spreedly.example.screens.googlepay.GooglePayForm
import com.spreedly.googlepay.ui.GooglePayWalletButton
import com.spreedly.paymentsheet.SpreedlyBottomSheet
import com.spreedly.sdk.ui.wallet.SpreedlyWalletButton
import com.spreedly.sdk.ui.NameFieldDisplayMode
import com.spreedly.sdk.ui.YearFormat
import com.spreedly.validation.ValidationParameter

@SuppressLint("ComposeModifierMissing")
@Composable
fun BottomSheetPaymentScreen(
    viewModel: BottomSheetPaymentViewModel = bottomSheetPaymentViewModel(),
) {
    val sdk by viewModel.sdkState.collectAsStateWithLifecycle()
    // Saved state outlives rotation but not leaving the screen, so this runs once per visit.
    var entered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!entered) {
            entered = true
            viewModel.onScreenEntered()
        }
    }
    val hostedCardDisplayState by sdk.hostedCardDisplayState
    val snackbarHostState = viewModel.snackbarHostState

    val isInitializing by viewModel.isInitializing.collectAsStateWithLifecycle()
    val token by viewModel.token.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val useCustomTheme by viewModel.useCustomTheme.collectAsStateWithLifecycle()
    val selectedThemePreset by viewModel.selectedThemePreset.collectAsStateWithLifecycle()
    val fieldSelection by viewModel.fieldSelection.collectAsStateWithLifecycle()
    val googlePayEnabled by viewModel.googlePayEnabled.collectAsStateWithLifecycle()
    val isDarkMode = isSystemInDarkTheme()
    val paymentSheetConfig =
        remember(useCustomTheme, selectedThemePreset, isDarkMode) {
            viewModel.resolvePaymentSheetConfig(isDarkMode)
        }

    LaunchedEffect(useCustomTheme, selectedThemePreset, isDarkMode) {
        viewModel.applyThemeToSdk(isDarkMode)
    }

    var allowBlankName by rememberSaveable { mutableStateOf(false) }
    var allowBlankDate by rememberSaveable { mutableStateOf(false) }
    var allowExpiredDate by rememberSaveable { mutableStateOf(false) }
    var sheetEnableAutofill by rememberSaveable { mutableStateOf(true) }
    var sheetUseMaskedFormat by rememberSaveable { mutableStateOf(false) }
    val sheetDisplayConfig =
        PaymentSheetDisplayConfig(
            enableAutofill = sheetEnableAutofill,
            cardNumberFormat =
                if (sheetUseMaskedFormat) {
                    CardNumberFormat.MASKED
                } else {
                    CardNumberFormat.PRETTY
                },
        )

    LaunchedEffect(allowBlankName) {
        if (!isInitializing) {
            try {
                sdk.setParam(ValidationParameter.ALLOW_BLANK_NAME, allowBlankName)
            } catch (e: IllegalStateException) {
                // SDK not ready yet
            }
        }
    }

    LaunchedEffect(allowBlankDate) {
        if (!isInitializing) {
            try {
                sdk.setParam(ValidationParameter.ALLOW_BLANK_DATE, allowBlankDate)
            } catch (e: IllegalStateException) {
                // SDK not ready yet
            }
        }
    }

    LaunchedEffect(allowExpiredDate) {
        if (!isInitializing) {
            try {
                sdk.setParam(ValidationParameter.ALLOW_EXPIRED_DATE, allowExpiredDate)
            } catch (e: IllegalStateException) {
                // SDK not ready yet
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        Column(
            modifier =
                Modifier
                    .padding(paddingValues)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header Section
            Card(
                modifier =
                    Modifier
                        .size(80.dp)
                        .padding(bottom = 24.dp),
                shape = CircleShape,
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Payment,
                        contentDescription = "Payment SDK",
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }

            Text(
                text = "Payment SDK Demo",
                style =
                    MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                modifier = Modifier.padding(bottom = 8.dp),
            )

            Text(
                text = "Test your payment integration",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 48.dp),
            )

            ThemeConfigurationCard(
                useCustomTheme = useCustomTheme,
                selectedPreset = selectedThemePreset,
                onUseCustomThemeChange = viewModel::setUseCustomTheme,
                onPresetSelected = viewModel::setThemePreset,
                onResetTheme = viewModel::resetThemeConfiguration,
                style = ThemeConfigurationStyle.BUTTON,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
            )

            DemoOptionalFieldConfigCard(
                selection = fieldSelection,
                onSelectionChange = viewModel::updateFieldSelection,
                availableCoreNameFields = viewModel.availableCoreNameFields,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
            )

            WalletButtonsConfigSection(
                googlePayEnabled = googlePayEnabled,
                onGooglePayEnabledChange = viewModel::setGooglePayEnabled,
                modifier = Modifier.padding(bottom = 16.dp),
            )

            // Main Card
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Checkout Button
                    val isButtonDisabled = isInitializing || isProcessing
                    Button(
                        onClick = {
                            if (!isButtonDisabled) {
                                viewModel.expressCheckout()
                            }
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                disabledContainerColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            ),
                        enabled = !isButtonDisabled,
                    ) {
                        if (isButtonDisabled) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text =
                                        when {
                                            isInitializing -> "Initializing..."
                                            isProcessing -> "Processing..."
                                            else -> "Express Checkout"
                                        },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ShoppingCart,
                                    contentDescription = "Checkout",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Express Checkout",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    // Token Display
                    if (token.isNotEmpty() && token != "Spreedly") {
                        Spacer(modifier = Modifier.height(24.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Success",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.tertiary,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Payment Token Generated",
                                        style =
                                            MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            ),
                                    )
                                }

                                SelectionContainer {
                                    Text(
                                        text = token,
                                        style =
                                            MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            ),
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .background(
                                                    MaterialTheme.colorScheme.surface,
                                                    RoundedCornerShape(4.dp),
                                                ).padding(12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Validation Toggles Section
            Text(
                text = "Validation Options",
                style =
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                    ),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            // Allow Blank Name Toggle
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .clickable { allowBlankName = !allowBlankName },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Blank Name",
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                        )
                        Text(
                            text = "Skip name field validation when empty",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = allowBlankName,
                        onCheckedChange = { allowBlankName = it },
                    )
                }
            }

            // Allow Blank Date Toggle
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .clickable { allowBlankDate = !allowBlankDate },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Blank Date",
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                        )
                        Text(
                            text = "Skip date field validation when empty",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = allowBlankDate,
                        onCheckedChange = { allowBlankDate = it },
                    )
                }
            }

            // Allow Expired Date Toggle
            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .clickable { allowExpiredDate = !allowExpiredDate },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Expired Date",
                            style =
                                MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                        )
                        Text(
                            text = "Allow expired card dates",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = allowExpiredDate,
                        onCheckedChange = { allowExpiredDate = it },
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            MerchantMaskToggleBar(
                sdk = sdk,
                hostedCardDisplayState = hostedCardDisplayState,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            ExpressDisplayConfigBar(
                enableAutofill = sheetEnableAutofill,
                onEnableAutofillChange = { sheetEnableAutofill = it },
                useMaskedFormat = sheetUseMaskedFormat,
                onUseMaskedFormatChange = { sheetUseMaskedFormat = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Info Section
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Secure",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    "Secure tokenized payments",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val customFields = fieldSelection.toConfigurableFormFields()
        val sampleOwner = rememberSampleAppOwnerSecret()
        val ownerMetadata = sampleOwner.ownerMetadata()
        // Google Pay above the card form, unless the "Wallet buttons" switch is off; wallet metadata is separate from
        // the sheet card-form tokenizationMetadata (see SpreedlyBottomSheet KDoc).
        val googlePayButton = remember(viewModel, ownerMetadata) {
            GooglePayWalletButton(
                demoGooglePayWalletConfig(ownerMetadata),
                checkoutListener = viewModel.googlePayCheckoutListener,
            )
        }
        val walletButtons = remember(googlePayEnabled, googlePayButton) {
            if (googlePayEnabled) listOf<SpreedlyWalletButton>(googlePayButton) else emptyList()
        }

        key(fieldSelection.enabledFields, fieldSelection.requiredFields) {
            SpreedlyBottomSheet(
                sdk = sdk,
                walletButtons = walletButtons,
                config = paymentSheetConfig,
                tokenizationMetadata = sampleOwner.ownerMetadataAsAny(),
                displayConfig = sheetDisplayConfig,
                nameFieldDisplayMode = NameFieldDisplayMode.SEPARATE_FIELDS,
                allowBlankName = allowBlankName,
                allowBlankDate = allowBlankDate,
                allowExpiredDate = allowExpiredDate,
                yearFormat = YearFormat.MM_YY,
                additionalFields = customFields,
            )
        }
    }
}

/** Demo Google Pay wallet config on the generic bottom-sheet screen (wallet metadata, not card-form metadata). */
internal fun demoGooglePayWalletConfig(ownerMetadata: Map<String, String>) =
    GooglePayForm.SAMPLE.toConfig(ownerMetadata)

/**
 * The sample's wallet button settings, above the Express Checkout button. Each wallet the sheet can show gets one
 * switch here; Google Pay is the only one today, and a new wallet adds its own row under it.
 */
@Composable
internal fun WalletButtonsConfigSection(
    googlePayEnabled: Boolean,
    onGooglePayEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Wallet buttons",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier =
                Modifier
                    .padding(horizontal = 16.dp)
                    .semantics { heading() },
        )
        Text(
            text = "Choose which wallet buttons the payment sheet shows above the card form",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
        )
        GooglePayToggleCard(checked = googlePayEnabled, onCheckedChange = onGooglePayEnabledChange)
    }
}

/** The switch that decides whether the sample passes the Google Pay button to the sheet's wallet row. */
@Composable
internal fun GooglePayToggleCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
    ) {
        // The whole row is the switch, so a screen reader reads the label and description with the state.
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                    .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Google Pay button",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "Show Google Pay above the card form in the payment sheet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}
