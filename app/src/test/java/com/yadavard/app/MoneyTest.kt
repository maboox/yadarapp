package com.yadavard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test fun unitsBecomeToman() {
        assertEquals(257_000L, Money.toman(257.0, "thousand"))
        assertEquals(2_500_000L, Money.toman(2.5, "million"))
        assertEquals(1_000_000_000L, Money.toman(1.0, "billion"))
        assertEquals(500_000L, Money.toman(5_000_000.0, "rial"))
        assertEquals(257_000L, Money.toman(257_000.0, "toman"))
    }

    @Test fun aBareSmallNumberMeansThousands() {
        // "صد تومن" = 100,000 toman, and a number with no unit word is treated the same way
        assertEquals(100_000L, Money.toman(100.0, "toman"))
        assertEquals(300_000L, Money.toman(300.0, "none"))
        assertEquals(300_000L, Money.toman(300.0, null))
        assertEquals(999_000L, Money.toman(999.0, ""))
        // a big bare number is already toman
        assertEquals(1_200_000L, Money.toman(1_200_000.0, "none"))
        assertEquals(1000L, Money.toman(1000.0, "none"))
    }

    @Test fun nonsenseIsRefused() {
        assertEquals(0L, Money.toman(0.0, "thousand"))
        assertEquals(0L, Money.toman(-5.0, "thousand"))
        assertEquals(0L, Money.toman(Double.NaN, "toman"))
        assertEquals(0L, Money.toman(1e9, "billion"))   // more than 100 billion toman
    }

    @Test fun amountsAreShownWithSeparators() {
        assertEquals("257,000", Money.group(257_000))
        assertEquals("1,257,000", Money.group(1_257_000))
        assertEquals("999", Money.group(999))
        assertEquals("257,000", Money.format(257_000, fa = false))
        assertEquals("۲۵۷٬۰۰۰", Money.format(257_000, fa = true))
    }

    @Test fun persianDigitsAreRead() {
        assertEquals("257000", Money.asciiDigits("۲۵۷٬۰۰۰"))
        assertEquals("1234567", Money.asciiDigits("١٬٢٣٤٬٥٦٧"))
        assertEquals("12 ab", Money.asciiDigits("۱۲ ab"))
    }

    @Test fun quickBoxUnderstandsASentence() {
        val a = Money.parseQuick("۲۵۷ هزار اسنپ")!!
        assertEquals(257_000L, a.amount); assertFalse(a.income); assertEquals("اسنپ", a.note)
        val b = Money.parseQuick("اسنپ 257 هزار تومان از میدان آزادی تا ونک دادم")!!
        assertEquals(257_000L, b.amount); assertEquals("اسنپ از میدان آزادی تا ونک", b.note)
        val c = Money.parseQuick("حقوق ۲۰ میلیون")!!
        assertEquals(20_000_000L, c.amount); assertTrue(c.income)
        val d = Money.parseQuick("صد تومن نان")  // no digits: not understood without the assistant
        assertNull(d)
        val e = Money.parseQuick("300 تومن میوه")!!
        assertEquals(300_000L, e.amount); assertEquals("میوه", e.note)
        assertNull(Money.parseQuick("نان و پنیر"))
    }

    @Test fun categoriesAreGuessedFromTheNote() {
        assertEquals("transport", FinanceCats.guess("اسنپ از میدان آزادی تا ونک", false))
        assertEquals("food", FinanceCats.guess("اسنپ\u200cفود شام", false))
        assertEquals("food", FinanceCats.guess("اسنپ فود شام", false))
        assertEquals("bills", FinanceCats.guess("قبض برق", false))
        assertEquals("health", FinanceCats.guess("داروخانه", false))
        assertEquals("other", FinanceCats.guess("چیز عجیب", false))
        assertEquals("salary", FinanceCats.guess("حقوق آبان", true))
        assertEquals("otherin", FinanceCats.guess("فروش", true))
    }

    @Test fun everyDefaultCategoryHasANameAndAnEmoji() {
        FinanceCats.defaults.forEach { c -> assertTrue(c.key, c.fa.isNotBlank() && c.en.isNotBlank() && c.emoji.isNotBlank()) }
        assertEquals(FinanceCats.defaults.size, FinanceCats.defaults.map { it.key }.toSet().size)
        assertNotNull(FinanceCats.defaults.firstOrNull { it.key == FinanceCats.OTHER })
        assertNotNull(FinanceCats.defaults.firstOrNull { it.key == FinanceCats.OTHER_INCOME && it.income })
        assertEquals(FinanceCats.colorFor("کافه"), FinanceCats.colorFor("کافه"))
    }
}
