package com.bearminds.purchases

import com.revenuecat.purchases.kmp.LogLevel
import com.revenuecat.purchases.kmp.Purchases
import com.revenuecat.purchases.kmp.PurchasesConfiguration
import com.revenuecat.purchases.kmp.PurchasesDelegate
import com.revenuecat.purchases.kmp.models.CacheFetchPolicy
import com.revenuecat.purchases.kmp.ktx.awaitOfferings
import com.revenuecat.purchases.kmp.models.CustomerInfo
import com.revenuecat.purchases.kmp.models.IntroEligibilityStatus
import com.revenuecat.purchases.kmp.models.Offerings
import com.revenuecat.purchases.kmp.models.PurchasesError
import com.revenuecat.purchases.kmp.models.PurchasesException
import com.revenuecat.purchases.kmp.models.StoreProduct
import com.revenuecat.purchases.kmp.models.StoreTransaction
import com.revenuecat.purchases.kmp.models.Transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

private const val INTRO_ELIGIBILITY_TIMEOUT_MS = 5_000L

class IOSPurchaseHelper(
    private val scope: CoroutineScope,
) : PurchaseHelper {

    private var _isInitialized = false
    private var _cachedOfferings: PurchaseOfferings? = null

    override val isInitialized: Boolean
        get() = _isInitialized

    override val cachedOfferings: PurchaseOfferings?
        get() = _cachedOfferings

    override suspend fun initialize(apiKey: String) {
        if (isInitialized) {
            return
        }

        try {
            Purchases.logLevel = LogLevel.ERROR
            Purchases.configure(
                configuration = PurchasesConfiguration(
                    apiKey = apiKey
                )
            )
            _isInitialized = true

            // Prefetch offerings for faster paywall display
            prefetchOfferings()
        } catch (e: Exception) {
            throw e
        }
    }

    private fun prefetchOfferings() {
        scope.launch {
            try {
                _cachedOfferings = wrapOfferings(Purchases.sharedInstance.awaitOfferings())
            } catch (_: PurchasesException) {
                // Silently fail - will retry when needed
            }
        }
    }

    override suspend fun getOfferings(
        onSuccess: (PurchaseOfferings) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            onError(NotInitializedError())
            return
        }

        val offerings = try {
            Purchases.sharedInstance.awaitOfferings()
        } catch (e: PurchasesException) {
            onError(PurchaseErrorWrapper(e.error))
            return
        }
        onSuccess(wrapOfferings(offerings))
    }

    /**
     * The only place offerings get wrapped, so every package carries the user's intro eligibility.
     * Eligibility is cached with the offerings for the session: after a successful purchase
     * the user is pro and the paywall is no longer shown.
     */
    private suspend fun wrapOfferings(offerings: Offerings): PurchaseOfferingsWrapper {
        val products = offerings.all.values
            .flatMap { it.availablePackages }
            .map { it.storeProduct }
            .distinctBy { it.id }
        return PurchaseOfferingsWrapper(offerings, fetchIntroEligibleProductIds(products))
    }

    /** Fails closed: a timeout, an error or any status other than ELIGIBLE means not eligible. */
    private suspend fun fetchIntroEligibleProductIds(products: List<StoreProduct>): Set<String> {
        if (products.isEmpty()) return emptySet()
        val statuses = try {
            withTimeoutOrNull(INTRO_ELIGIBILITY_TIMEOUT_MS) { awaitIntroEligibility(products) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return emptySet()
        return statuses
            .filterValues { it == IntroEligibilityStatus.ELIGIBLE }
            .keys
            .mapTo(mutableSetOf()) { it.id }
    }

    // Not RevenueCat's awaitTrialOrIntroPriceEligibility: it uses suspendCoroutine,
    // which ignores cancellation and would make the timeout above never fire.
    private suspend fun awaitIntroEligibility(
        products: List<StoreProduct>,
    ): Map<StoreProduct, IntroEligibilityStatus> = suspendCancellableCoroutine { continuation ->
        Purchases.sharedInstance.checkTrialOrIntroPriceEligibility(products) { statuses ->
            continuation.resume(statuses)
        }
    }

    override suspend fun purchase(
        packageToPurchase: PurchasePackage,
        onSuccess: (PurchaseStoreTransaction, PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError, Boolean) -> Unit
    ) {
        if (!isInitialized) {
            onError(NotInitializedError(), false)
            return
        }

        Purchases.sharedInstance.purchase(
            packageToPurchase = (packageToPurchase as PurchasePackageWrapper).delegate,
            onError = { error, userCancelled ->
                onError(PurchaseErrorWrapper(error), userCancelled)
            },
            onSuccess = { storeTransaction, customerInfo ->
                val transaction = Transaction(
                    transactionIdentifier = storeTransaction.transactionId ?: "",
                    productIdentifier = storeTransaction.productIds.first(),
                    purchaseDateMillis = storeTransaction.purchaseTime,
                )
                onSuccess(
                    PurchaseStoreTransactionWrapper(transaction),
                    PurchaseCustomerInfoWrapper(customerInfo)
                )
            }
        )
    }

    override suspend fun restorePurchases(
        onSuccess: (PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            onError(NotInitializedError())
            return
        }

        Purchases.sharedInstance.restorePurchases(
            onError = { error ->
                onError(PurchaseErrorWrapper(error))
            },
            onSuccess = { customerInfo ->
                onSuccess(PurchaseCustomerInfoWrapper(customerInfo))
            }
        )
    }

    override suspend fun getCustomerInfo(
        forceRefresh: Boolean,
        onSuccess: (PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            onError(NotInitializedError())
            return
        }

        val fetchPolicy = if (forceRefresh) {
            CacheFetchPolicy.FETCH_CURRENT
        } else {
            CacheFetchPolicy.CACHED_OR_FETCHED
        }

        Purchases.sharedInstance.getCustomerInfo(
            fetchPolicy = fetchPolicy,
            onError = { error ->
                onError(PurchaseErrorWrapper(error))
            },
            onSuccess = { customerInfo ->
                onSuccess(PurchaseCustomerInfoWrapper(customerInfo))
            }
        )
    }

    override suspend fun hasActiveEntitlement(entitlementIdentifier: String): Boolean {
        if (!isInitialized) {
            return false
        }

        var hasEntitlement = false

        Purchases.sharedInstance.getCustomerInfo(
            onError = { /* Treated as not entitled */ },
            onSuccess = { customerInfo ->
                val wrapped = PurchaseCustomerInfoWrapper(customerInfo)
                hasEntitlement = wrapped.entitlements[entitlementIdentifier]?.isActive == true
            }
        )

        return hasEntitlement
    }

    override fun registerCustomerInfoListener(onUpdated: (PurchaseCustomerInfo) -> Unit) {
        if (!isInitialized) return
        Purchases.sharedInstance.delegate = object : PurchasesDelegate {
            override fun onCustomerInfoUpdated(customerInfo: CustomerInfo) {
                onUpdated(PurchaseCustomerInfoWrapper(customerInfo))
            }

            override fun onPurchasePromoProduct(
                product: StoreProduct,
                startPurchase: (
                    onError: (PurchasesError, Boolean) -> Unit,
                    onSuccess: (StoreTransaction, CustomerInfo) -> Unit
                ) -> Unit
            ) {
                // No-op — promotional purchases not used
            }
        }
    }

    override fun setPreferredLocale(locale: String) {
        // Note: The RevenueCat KMP SDK doesn't expose overridePreferredUILocale for iOS yet.
        // The native iOS SDK supports this feature, but it's not wrapped in the KMP SDK.
        // When the KMP SDK adds support, this can be updated.
        // For now, the paywall will use the device's system locale on iOS.
    }

    override fun setFirebaseAppInstanceId(firebaseAppInstanceId: String) {
        if (!isInitialized) {
            return
        }
        Purchases.sharedInstance.setAttributes(
            mapOf($$"$firebaseAppInstanceId" to firebaseAppInstanceId)
        )
    }

    override fun setSubscriberAttribute(key: String, value: String) {
        if (!isInitialized) {
            return
        }
        Purchases.sharedInstance.setAttributes(mapOf(key to value))
    }
}
