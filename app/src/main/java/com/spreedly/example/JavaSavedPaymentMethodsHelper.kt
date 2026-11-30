package com.spreedly.example

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.spreedly.example.models.SavedPaymentMethod
import com.spreedly.example.repository.PaymentMethodRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.function.Consumer

/**
 * Loads saved cards for Java recache sample activities: publishes the scoped local list first,
 * then runs [PaymentMethodRepository.fetchAndSyncPaymentMethods] on custom backends.
 * After **Delete**, the same refresh path runs; custom backends keep deleted tokens suppressed locally.
 * [PaymentMethodRepository.initializeMockDataIfEmpty] runs only on the hosted sample when the list is empty.
 * Sync failure callbacks receive [safeFailureMessage], not raw backend exception text.
 * [kotlinx.coroutines.CancellationException] is rethrown so lifecycle teardown does not invoke sync
 * failure callbacks.
 */
object JavaSavedPaymentMethodsHelper {
    @JvmStatic
    fun refreshOnRecacheEntry(
        lifecycleOwner: LifecycleOwner,
        repository: PaymentMethodRepository,
        onLoaded: Consumer<List<SavedPaymentMethod>>,
        onSyncFailed: Consumer<String>?,
    ) {
        lifecycleOwner.lifecycleScope.launch {
            try {
                onLoaded.accept(repository.getSavedPaymentMethods())
                repository.fetchAndSyncPaymentMethods().fold(
                    onSuccess = { synced ->
                        val methods =
                            if (synced.isEmpty()) {
                                repository.initializeMockDataIfEmpty()
                                repository.getSavedPaymentMethods()
                            } else {
                                synced
                            }
                        onLoaded.accept(methods)
                    },
                    onFailure = { error ->
                        onLoaded.accept(repository.getSavedPaymentMethods())
                        onSyncFailed?.accept(error.safeFailureMessage("Could not refresh saved cards"))
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onLoaded.accept(repository.getSavedPaymentMethods())
                onSyncFailed?.accept(e.safeFailureMessage("Could not refresh saved cards"))
            }
        }
    }
}