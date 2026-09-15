package com.bearminds.purchases

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntroOfferTermsTest {

    private fun input(
        paymentMode: IntroPaymentMode? = IntroPaymentMode.FREE_TRIAL,
        isEligible: Boolean = true,
        periodUnit: BillingPeriodUnit = BillingPeriodUnit.WEEK,
        periodValue: Int = 1,
        numberOfPeriods: Long = 1,
        introPriceMicros: Long = 0,
        regularPriceMicros: Long = 29_990_000,
        regularPeriodUnit: BillingPeriodUnit? = BillingPeriodUnit.YEAR,
        regularPeriodValue: Int? = 1,
    ) = IntroOfferInput(
        paymentMode = paymentMode,
        isEligible = isEligible,
        periodUnit = periodUnit,
        periodValue = periodValue,
        numberOfPeriods = numberOfPeriods,
        introPriceMicros = introPriceMicros,
        regularPriceMicros = regularPriceMicros,
        regularPeriodUnit = regularPeriodUnit,
        regularPeriodValue = regularPeriodValue,
    )

    @Test
    fun `eligible one week free trial resolves to 7 days`() {
        val terms = resolveIntroOfferTerms(input())

        assertTrue(terms.hasFreeTrial)
        assertEquals(7, terms.freeTrialDays)
        assertEquals("1 week", terms.freeTrialPeriod)
    }

    @Test
    fun `eligible three day free trial resolves to 3 days`() {
        val terms = resolveIntroOfferTerms(input(periodUnit = BillingPeriodUnit.DAY, periodValue = 3))

        assertEquals(3, terms.freeTrialDays)
        assertEquals("3 day", terms.freeTrialPeriod)
    }

    @Test
    fun `free trial spanning several periods multiplies the length`() {
        val terms = resolveIntroOfferTerms(input(numberOfPeriods = 2))

        assertEquals(14, terms.freeTrialDays)
        assertEquals("2 week", terms.freeTrialPeriod)
    }

    @Test
    fun `ineligible free trial resolves to none`() {
        assertEquals(IntroOfferTerms.None, resolveIntroOfferTerms(input(isEligible = false)))
    }

    @Test
    fun `missing payment mode resolves to none`() {
        assertEquals(IntroOfferTerms.None, resolveIntroOfferTerms(input(paymentMode = null)))
    }

    @Test
    fun `unknown period unit resolves to none`() {
        assertEquals(IntroOfferTerms.None, resolveIntroOfferTerms(input(periodUnit = BillingPeriodUnit.UNKNOWN)))
    }

    @Test
    fun `zero periods resolves to none`() {
        assertEquals(IntroOfferTerms.None, resolveIntroOfferTerms(input(numberOfPeriods = 0)))
    }

    @Test
    fun `pay up front with same period as regular computes discount`() {
        val terms = resolveIntroOfferTerms(
            input(
                paymentMode = IntroPaymentMode.PAY_UP_FRONT,
                periodUnit = BillingPeriodUnit.YEAR,
                introPriceMicros = 14_995_000,
                regularPriceMicros = 29_990_000,
            )
        )

        assertTrue(terms.hasIntroductoryOffer)
        assertEquals(14_995_000, terms.introductoryPriceAmountMicros)
        assertEquals("1 year", terms.introductoryPeriod)
        assertEquals(50, terms.discountPercentage)
    }

    @Test
    fun `pay as you go with different period than regular has no discount`() {
        val terms = resolveIntroOfferTerms(
            input(
                paymentMode = IntroPaymentMode.PAY_AS_YOU_GO,
                periodUnit = BillingPeriodUnit.MONTH,
                numberOfPeriods = 3,
                introPriceMicros = 990_000,
            )
        )

        assertTrue(terms.hasIntroductoryOffer)
        assertEquals("3 month", terms.introductoryPeriod)
        assertNull(terms.discountPercentage)
    }

    @Test
    fun `intro offer with zero regular price has no discount`() {
        val terms = resolveIntroOfferTerms(
            input(
                paymentMode = IntroPaymentMode.PAY_UP_FRONT,
                periodUnit = BillingPeriodUnit.YEAR,
                regularPriceMicros = 0,
            )
        )

        assertNull(terms.discountPercentage)
    }

    @Test
    fun `free trial never sets intro fields`() {
        val terms = resolveIntroOfferTerms(input())

        assertFalse(terms.hasIntroductoryOffer)
        assertNull(terms.introductoryPriceAmountMicros)
        assertNull(terms.introductoryPeriod)
        assertNull(terms.discountPercentage)
    }

    @Test
    fun `intro offer never sets trial fields`() {
        val terms = resolveIntroOfferTerms(input(paymentMode = IntroPaymentMode.PAY_AS_YOU_GO, introPriceMicros = 990_000))

        assertFalse(terms.hasFreeTrial)
        assertNull(terms.freeTrialDays)
        assertNull(terms.freeTrialPeriod)
    }

    @Test
    fun `period to days converts every unit`() {
        assertEquals(2, periodToDays(BillingPeriodUnit.DAY, 2))
        assertEquals(14, periodToDays(BillingPeriodUnit.WEEK, 2))
        assertEquals(60, periodToDays(BillingPeriodUnit.MONTH, 2))
        assertEquals(365, periodToDays(BillingPeriodUnit.YEAR, 1))
        assertNull(periodToDays(BillingPeriodUnit.UNKNOWN, 1))
    }

    @Test
    fun `store enum names map by name with safe fallbacks`() {
        assertEquals(BillingPeriodUnit.WEEK, BillingPeriodUnit.fromName("WEEK"))
        assertEquals(BillingPeriodUnit.UNKNOWN, BillingPeriodUnit.fromName("FORTNIGHT"))
        assertEquals(BillingPeriodUnit.UNKNOWN, BillingPeriodUnit.fromName(null))
        assertEquals(IntroPaymentMode.FREE_TRIAL, IntroPaymentMode.fromName("FREE_TRIAL"))
        assertNull(IntroPaymentMode.fromName("SOMETHING_NEW"))
    }
}
