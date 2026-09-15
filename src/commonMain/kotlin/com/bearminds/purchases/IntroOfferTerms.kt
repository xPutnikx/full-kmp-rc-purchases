package com.bearminds.purchases

/** Store-agnostic mirror of the store's introductory offer payment mode. */
enum class IntroPaymentMode {
    FREE_TRIAL,
    PAY_AS_YOU_GO,
    PAY_UP_FRONT;

    companion object {
        /** Maps a store enum name; unknown names return null (treated as no offer). */
        fun fromName(name: String?): IntroPaymentMode? = entries.firstOrNull { it.name == name }
    }
}

/** Store-agnostic mirror of the store's billing period unit. */
enum class BillingPeriodUnit {
    DAY,
    WEEK,
    MONTH,
    YEAR,
    UNKNOWN;

    companion object {
        /** Maps a store enum name; unknown or null names return [UNKNOWN]. */
        fun fromName(name: String?): BillingPeriodUnit = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}

/**
 * Raw facts about a product's introductory offer, as reported by the store.
 *
 * @property paymentMode null when the product has no introductory offer.
 * @property isEligible whether this user can actually redeem the offer.
 * @property periodUnit unit of one intro period.
 * @property periodValue length of one intro period, in [periodUnit].
 * @property numberOfPeriods how many intro periods the offer lasts.
 */
data class IntroOfferInput(
    val paymentMode: IntroPaymentMode?,
    val isEligible: Boolean,
    val periodUnit: BillingPeriodUnit,
    val periodValue: Int,
    val numberOfPeriods: Long,
    val introPriceMicros: Long,
    val regularPriceMicros: Long,
    val regularPeriodUnit: BillingPeriodUnit?,
    val regularPeriodValue: Int?,
)

/** What the paywall may promise this user about a product's introductory offer. */
data class IntroOfferTerms(
    val hasFreeTrial: Boolean,
    val freeTrialDays: Int?,
    val freeTrialPeriod: String?,
    val hasIntroductoryOffer: Boolean,
    val introductoryPriceAmountMicros: Long?,
    val introductoryPeriod: String?,
    val discountPercentage: Int?,
) {
    companion object {
        val None = IntroOfferTerms(
            hasFreeTrial = false,
            freeTrialDays = null,
            freeTrialPeriod = null,
            hasIntroductoryOffer = false,
            introductoryPriceAmountMicros = null,
            introductoryPeriod = null,
            discountPercentage = null,
        )
    }
}

/**
 * Decides which trial or intro-price terms may be shown.
 * Ineligible users, missing offers and offers whose length can't be stated all resolve to [IntroOfferTerms.None].
 */
fun resolveIntroOfferTerms(input: IntroOfferInput): IntroOfferTerms {
    val paymentMode = input.paymentMode ?: return IntroOfferTerms.None
    if (!input.isEligible) return IntroOfferTerms.None

    val totalDays = periodToDays(input.periodUnit, input.periodValue)?.let { it * input.numberOfPeriods }
    if (totalDays == null || totalDays <= 0) return IntroOfferTerms.None

    val totalPeriod = "${input.periodValue * input.numberOfPeriods} ${input.periodUnit.name.lowercase()}"

    return when (paymentMode) {
        IntroPaymentMode.FREE_TRIAL -> IntroOfferTerms.None.copy(
            hasFreeTrial = true,
            freeTrialDays = totalDays.toInt(),
            freeTrialPeriod = totalPeriod,
        )

        IntroPaymentMode.PAY_AS_YOU_GO,
        IntroPaymentMode.PAY_UP_FRONT -> IntroOfferTerms.None.copy(
            hasIntroductoryOffer = true,
            introductoryPriceAmountMicros = input.introPriceMicros,
            introductoryPeriod = totalPeriod,
            discountPercentage = discountPercentage(input),
        )
    }
}

/** Approximate length of a billing period in days; null for [BillingPeriodUnit.UNKNOWN]. */
fun periodToDays(unit: BillingPeriodUnit, value: Int): Int? = when (unit) {
    BillingPeriodUnit.DAY -> value
    BillingPeriodUnit.WEEK -> value * 7
    BillingPeriodUnit.MONTH -> value * 30
    BillingPeriodUnit.YEAR -> value * 365
    BillingPeriodUnit.UNKNOWN -> null
}

/** Only comparable when intro and regular prices cover the same period. */
private fun discountPercentage(input: IntroOfferInput): Int? {
    val samePeriod = input.periodUnit == input.regularPeriodUnit && input.periodValue == input.regularPeriodValue
    if (!samePeriod || input.regularPriceMicros <= 0) return null
    return ((input.regularPriceMicros - input.introPriceMicros) * 100 / input.regularPriceMicros).toInt()
}
