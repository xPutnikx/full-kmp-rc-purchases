@file:OptIn(ExperimentalTime::class)

package com.bearminds.purchases

import com.revenuecat.purchases.kmp.models.CustomerInfo
import com.revenuecat.purchases.kmp.models.EntitlementInfo
import com.revenuecat.purchases.kmp.models.Offerings
import com.revenuecat.purchases.kmp.models.Offering
import com.revenuecat.purchases.kmp.models.Package
import com.revenuecat.purchases.kmp.models.PurchasesError
import com.revenuecat.purchases.kmp.models.StoreProduct
import com.revenuecat.purchases.kmp.models.Transaction
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.currentLocale
import kotlin.time.ExperimentalTime

/**
 * Wrapper classes that implement expect interfaces and delegate to RevenueCat types
 * This allows us to hide RevenueCat imports from common code
 */

internal class PurchaseCustomerInfoWrapper(delegate: CustomerInfo) :
    PurchaseCustomerInfo {
    override val entitlements: Map<String, PurchaseEntitlementInfo> =
        delegate.entitlements.all.mapValues { PurchaseEntitlementInfoWrapper(it.value) }
    override val activeSubscriptions: Set<String> = delegate.activeSubscriptions
    override val allPurchasedProductIdentifiers: Set<String> =
        delegate.allPurchasedProductIdentifiers
    override val nonSubscriptionTransactions: List<PurchaseStoreTransaction> =
        delegate.nonSubscriptionTransactions.map { PurchaseStoreTransactionWrapper(it) }
    override val latestExpirationDate: Long? = delegate.latestExpirationDate?.toEpochMilliseconds()
    override val requestDate: Long = delegate.requestDate.toEpochMilliseconds()
    override val firstSeen: Long = delegate.firstSeen.toEpochMilliseconds()
    override val originalAppUserId: String = delegate.originalAppUserId
    override val managementURL: String? = delegate.managementUrlString
    override val originalApplicationVersion: String? = delegate.originalApplicationVersion
    override val originalPurchaseDate: Long? = delegate.originalPurchaseDate?.toEpochMilliseconds()
}

internal class PurchaseEntitlementInfoWrapper(delegate: EntitlementInfo) :
    PurchaseEntitlementInfo {
    override val identifier: String = delegate.identifier
    override val isActive: Boolean = delegate.isActive
}

/**
 * @param introEligibleProductIds store product ids whose introductory offer this user can redeem.
 */
internal class PurchaseOfferingsWrapper(
    delegate: Offerings,
    introEligibleProductIds: Set<String>,
) : PurchaseOfferings {
    override val current: PurchaseOffering? =
        delegate.current?.let { PurchaseOfferingWrapper(it, introEligibleProductIds) }
    override val all: Map<String, PurchaseOffering> =
        delegate.all.mapValues { PurchaseOfferingWrapper(it.value, introEligibleProductIds) }
}

internal class PurchaseOfferingWrapper(
    delegate: Offering,
    introEligibleProductIds: Set<String>,
) : PurchaseOffering {
    override val identifier: String = delegate.identifier
    override val availablePackages: List<PurchasePackage> =
        delegate.availablePackages.map { it.wrap(introEligibleProductIds) }
    override val monthly: PurchasePackage? = delegate.monthly?.wrap(introEligibleProductIds)
    override val annual: PurchasePackage? = delegate.annual?.wrap(introEligibleProductIds)
}

private fun Package.wrap(introEligibleProductIds: Set<String>): PurchasePackageWrapper =
    PurchasePackageWrapper(this, isIntroEligible = storeProduct.id in introEligibleProductIds)

internal class PurchasePackageWrapper(
    val delegate: Package,
    isIntroEligible: Boolean,
) : PurchasePackage {
    private val product = delegate.storeProduct

    override val identifier: String = delegate.identifier
    override val packageType: String = delegate.packageType.name

    // Price information from storeProduct
    override val currencyCode: String = product.price.currencyCode
    override val priceAmountMicros: Long = product.price.amountMicros

    // Locale-aware formatting - device locale, not the storefront's raw string
    override val localizedPriceString: String =
        formatCurrency(priceAmountMicros / 1_000_000.0, currencyCode)

    // Calculate price per month manually for annual packages
    // Returns just the formatted price without suffix - UI layer adds localized suffix
    override val localizedPricePerMonth: String? = run {
        val period = product.period
        if (period != null && period.unit.name == "YEAR") {
            val monthlyMicros = priceAmountMicros / 12
            val monthlyAmount = monthlyMicros / 1_000_000.0
            // Format with currency symbol using NSNumberFormatter
            formatCurrency(monthlyAmount, currencyCode)
        } else {
            null
        }
    }

    // On iOS the App Store intro offer lives in introductoryDiscount;
    // RevenueCat's Play Store subscription option fields are always null on iOS.
    private val introTerms = resolveIntroOfferTerms(product.toIntroOfferInput(isIntroEligible))

    override val hasFreeTrial: Boolean = introTerms.hasFreeTrial
    override val freeTrialPeriod: String? = introTerms.freeTrialPeriod
    override val freeTrialDays: Int? = introTerms.freeTrialDays

    override val hasIntroductoryOffer: Boolean = introTerms.hasIntroductoryOffer
    override val introductoryPriceAmountMicros: Long? = introTerms.introductoryPriceAmountMicros
    override val introductoryPrice: String? =
        introductoryPriceAmountMicros?.let { formatCurrency(it / 1_000_000.0, currencyCode) }
    override val regularPrice: String? = localizedPriceString.takeIf { hasIntroductoryOffer }
    override val regularPriceAmountMicros: Long? = priceAmountMicros.takeIf { hasIntroductoryOffer }
    override val introductoryPeriod: String? = introTerms.introductoryPeriod
    override val discountPercentage: Int? = introTerms.discountPercentage
}

private fun StoreProduct.toIntroOfferInput(isEligible: Boolean): IntroOfferInput {
    val discount = introductoryDiscount
    return IntroOfferInput(
        paymentMode = IntroPaymentMode.fromName(discount?.paymentMode?.name),
        isEligible = isEligible,
        periodUnit = BillingPeriodUnit.fromName(discount?.subscriptionPeriod?.unit?.name),
        periodValue = discount?.subscriptionPeriod?.value ?: 0,
        numberOfPeriods = discount?.numberOfPeriods ?: 0,
        introPriceMicros = discount?.price?.amountMicros ?: 0,
        regularPriceMicros = price.amountMicros,
        regularPeriodUnit = period?.unit?.let { BillingPeriodUnit.fromName(it.name) },
        regularPeriodValue = period?.value,
    )
}

internal class PurchaseErrorWrapper(delegate: PurchasesError) : PurchaseError {
    override val message: String = delegate.message
    override val code: Int = delegate.code.code
    override val underlyingMessage: String? = delegate.underlyingErrorMessage
}

internal class PurchaseStoreTransactionWrapper(delegate: Transaction) :
    PurchaseStoreTransaction {
    override val transactionIdentifier: String = delegate.transactionIdentifier
    override val productIdentifier: String = delegate.productIdentifier
    override val purchaseDate: Long = delegate.purchaseDate.toEpochMilliseconds()
}

/**
 * Format a currency amount using NSNumberFormatter
 */
private fun formatCurrency(amount: Double, currencyCode: String): String {
    val formatter = NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterCurrencyStyle
        this.currencyCode = currencyCode
        locale = NSLocale.currentLocale
    }
    return formatter.stringFromNumber(NSNumber(amount)) ?: "$amount"
}
