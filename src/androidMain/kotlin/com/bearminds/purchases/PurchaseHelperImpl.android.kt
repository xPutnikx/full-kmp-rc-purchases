package com.bearminds.purchases

import com.revenuecat.purchases.kmp.LogLevel
import com.revenuecat.purchases.kmp.Purchases
import com.revenuecat.purchases.kmp.PurchasesConfiguration
import com.revenuecat.purchases.kmp.PurchasesDelegate
import com.revenuecat.purchases.kmp.models.CacheFetchPolicy
import com.revenuecat.purchases.kmp.models.CustomerInfo
import com.revenuecat.purchases.kmp.models.PurchasesError
import com.revenuecat.purchases.kmp.models.StoreProduct
import com.revenuecat.purchases.kmp.models.StoreTransaction
import com.revenuecat.purchases.kmp.models.Transaction
import com.revenuecat.purchases.Purchases as NativePurchases

class AndroidPurchaseHelper : PurchaseHelper {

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
                configuration = PurchasesConfiguration(apiKey = apiKey)
            )
            _isInitialized = true

            // Prefetch offerings for faster paywall display
            prefetchOfferings()
        } catch (e: Exception) {
            throw e
        }
    }

    private fun prefetchOfferings() {
        Purchases.sharedInstance.getOfferings(
            onError = { /* Silently fail - will retry when needed */ },
            onSuccess = { offerings ->
                _cachedOfferings = AndroidPurchaseOfferings(offerings)
            }
        )
    }

    override suspend fun getOfferings(
        onSuccess: (PurchaseOfferings) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot fetch offerings")
            onError(NotInitializedError())
            return
        }

        Purchases.sharedInstance.getOfferings(
            onError = { error ->
                println("PurchaseHelper: Failed to fetch offerings: ${error.message}")
                onError(AndroidPurchaseError(error))
            },
            onSuccess = { offerings ->
                println("PurchaseHelper: Fetched offerings successfully")
                onSuccess(AndroidPurchaseOfferings(offerings))
            }
        )
    }

    override suspend fun purchase(
        packageToPurchase: PurchasePackage,
        onSuccess: (PurchaseStoreTransaction, PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError, Boolean) -> Unit
    ) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot make purchase")
            onError(NotInitializedError(), false)
            return
        }

        Purchases.sharedInstance.purchase(
            packageToPurchase = (packageToPurchase as AndroidPurchasePackage).delegate,
            onError = { error, userCancelled ->
                if (userCancelled) {
                    println("PurchaseHelper: Purchase cancelled by user")
                } else {
                    println("PurchaseHelper: Purchase failed: ${error.message}")
                }
                onError(AndroidPurchaseError(error), userCancelled)
            },
            onSuccess = { storeTransaction, customerInfo ->
                println("PurchaseHelper: Purchase successful; trying to convert to generic transaction")
                onSuccess(
                    AndroidPurchaseStoreTransaction(
                        delegate = Transaction(
                            transactionIdentifier = storeTransaction.transactionId ?: "",
                            productIdentifier = storeTransaction.productIds.first(),
                            purchaseDateMillis = storeTransaction.purchaseTime
                        )
                    ),
                    AndroidPurchaseCustomerInfo(customerInfo)
                )
            }
        )
    }

    override suspend fun restorePurchases(
        onSuccess: (PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot restore purchases")
            onError(NotInitializedError())
            return
        }

        Purchases.sharedInstance.restorePurchases(
            onError = { error ->
                println("PurchaseHelper: Failed to restore purchases: ${error.message}")
                onError(AndroidPurchaseError(error))
            },
            onSuccess = { customerInfo ->
                onSuccess(AndroidPurchaseCustomerInfo(customerInfo))
            }
        )
    }

    override suspend fun getCustomerInfo(
        forceRefresh: Boolean,
        onSuccess: (PurchaseCustomerInfo) -> Unit,
        onError: (PurchaseError) -> Unit
    ) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot get customer info")
            onError(NotInitializedError())
            return
        }

        val fetchPolicy = if (forceRefresh) {
            CacheFetchPolicy.FETCH_CURRENT
        } else {
            CacheFetchPolicy.NOT_STALE_CACHED_OR_CURRENT
        }

        Purchases.sharedInstance.getCustomerInfo(
            fetchPolicy = fetchPolicy,
            onError = { error ->
                println("PurchaseHelper: Failed to get customer info: ${error.message}")
                onError(AndroidPurchaseError(error))
            },
            onSuccess = { customerInfo ->
                println("PurchaseHelper: Got customer info successfully (forceRefresh=$forceRefresh)")
                onSuccess(AndroidPurchaseCustomerInfo(customerInfo))
            }
        )
    }

    override suspend fun hasActiveEntitlement(entitlementIdentifier: String): Boolean {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot check entitlement")
            return false
        }

        var hasEntitlement = false

        Purchases.sharedInstance.getCustomerInfo(
            onError = { error ->
                println("PurchaseHelper: Failed to check entitlement: ${error.message}")
            },
            onSuccess = { customerInfo ->
                val wrapped = AndroidPurchaseCustomerInfo(customerInfo)
                hasEntitlement = wrapped.entitlements[entitlementIdentifier]?.isActive == true
                println("PurchaseHelper: Entitlement '$entitlementIdentifier' active: $hasEntitlement")
            }
        )

        return hasEntitlement
    }

    override fun registerCustomerInfoListener(onUpdated: (PurchaseCustomerInfo) -> Unit) {
        if (!isInitialized) return
        Purchases.sharedInstance.delegate = object : PurchasesDelegate {
            override fun onCustomerInfoUpdated(customerInfo: CustomerInfo) {
                onUpdated(AndroidPurchaseCustomerInfo(customerInfo))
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
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot set preferred locale")
            return
        }
        NativePurchases.sharedInstance.overridePreferredUILocale(locale)
        println("PurchaseHelper: Set preferred locale to $locale")
    }

    override fun setFirebaseAppInstanceId(firebaseAppInstanceId: String) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot set Firebase App Instance ID")
            return
        }
        Purchases.sharedInstance.setAttributes(
            mapOf($$"$firebaseAppInstanceId" to firebaseAppInstanceId)
        )
        println("PurchaseHelper: Set Firebase App Instance ID")
    }

    override fun setSubscriberAttribute(key: String, value: String) {
        if (!isInitialized) {
            println("PurchaseHelper: Not initialized, cannot set subscriber attribute")
            return
        }
        Purchases.sharedInstance.setAttributes(mapOf(key to value))
    }
}

