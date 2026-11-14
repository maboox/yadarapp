package com.yadavard.app

/** One entry of income or expense. [amount] is in toman; [category] is a key of [FinanceCats] (or a name the user made). */
data class Txn(
    val id: Long = 0,
    /** Stable id across phones (cloud sync); made when first saved. */
    val uid: String = "",
    val amount: Long,
    val income: Boolean = false,
    val category: String = FinanceCats.OTHER,
    /** What it was for, plus a route or place if said ("اسنپ از میدان آزادی تا ونک"). */
    val note: String = "",
    val at: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = 0,
)

/** A money category: a built-in one (fixed key) or one the user (or the assistant) made. */
class FCat(val key: String, val fa: String, val en: String, val emoji: String, val color: Long, val income: Boolean = false)

object FinanceCats {
    const val OTHER = "other"
    const val OTHER_INCOME = "otherin"

    val defaults = listOf(
        FCat("food", "خوراک", "Food", "🍽️", 0xFFEF8A3C),
        FCat("transport", "حمل‌ونقل", "Transport", "🚕", 0xFF3C8DEF),
        FCat("bills", "قبض و خدمات", "Bills", "💡", 0xFFE5B800),
        FCat("shopping", "خرید", "Shopping", "🛍️", 0xFFE0568F),
        FCat("health", "سلامت", "Health", "💊", 0xFF3FBF7F),
        FCat("fun", "تفریح", "Fun", "🎬", 0xFF8F5CF0),
        FCat("edu", "آموزش", "Education", "📚", 0xFF2BB3C0),
        FCat("home", "خانه و اجاره", "Home", "🏠", 0xFF8D6E63),
        FCat(OTHER, "سایر", "Other", "🧾", 0xFF8A8FA3),
        FCat("salary", "حقوق", "Salary", "💼", 0xFF2E9E5B, income = true),
        FCat(OTHER_INCOME, "درآمد دیگر", "Other income", "💰", 0xFF5BC27A, income = true),
    )

    private val palette = listOf(0xFFD35400, 0xFF16A085, 0xFF8E44AD, 0xFFC0392B, 0xFF2980B9, 0xFF7F8C8D, 0xFFB8860B, 0xFF27AE60)

    /** A colour for a category the user made, the same every time. */
    fun colorFor(key: String): Long = palette[Math.floorMod(key.hashCode(), palette.size)]

    fun default(income: Boolean) = if (income) OTHER_INCOME else OTHER

    /** Words in a note that point to a category; used when the assistant or the quick box gives none. */
    private val hints = listOf(
        "food" to listOf("اسنپ\u200cفود", "اسنپ فود", "اسنپفود", "snappfood"),
        "transport" to listOf("اسنپ", "تپسی", "تاکسی", "بنزین", "مترو", "اتوبوس", "کرایه", "عوارض", "پارکینگ", "snapp", "taxi", "uber", "fuel"),
        "food" to listOf("ناهار", "شام", "صبحانه", "رستوران", "کافه", "نان", "میوه", "سوپرمارکت", "خوراک", "پیتزا", "ساندویچ", "غذا", "قهوه", "food", "lunch", "dinner", "coffee"),
        "bills" to listOf("برق", "آب", "گاز", "تلفن", "اینترنت", "قبض", "شارژ", "موبایل", "بیمه", "bill", "internet", "electric"),
        "health" to listOf("دارو", "دکتر", "دندان", "بیمارستان", "ویزیت", "داروخانه", "آزمایش", "pharmacy", "doctor"),
        "fun" to listOf("سینما", "بازی", "تفریح", "کنسرت", "پارک", "سفر", "نتفلیکس", "cinema", "movie", "game"),
        "edu" to listOf("کتاب", "کلاس", "دوره", "شهریه", "آموزش", "course", "book", "tuition"),
        "home" to listOf("اجاره", "رهن", "تعمیر", "لوازم خانه", "شوینده", "rent"),
        "shopping" to listOf("خرید", "لباس", "کفش", "پوشاک", "دیجی‌کالا", "دیجیکالا", "هدیه", "shop", "clothes", "shoes"),
    )
    private val incomeHints = listOf("حقوق", "دستمزد", "salary", "wage")

    /** The most likely category key for [note], or the "other" of its kind. */
    fun guess(note: String, income: Boolean): String {
        val s = note.lowercase()
        if (income) return if (incomeHints.any { s.contains(it) }) "salary" else OTHER_INCOME
        return hints.firstOrNull { (_, words) -> words.any { s.contains(it) } }?.first ?: OTHER
    }
}

/** Turning what was said into toman, and showing toman. Pure code, covered by unit tests. */
object Money {
    /** More than 100 billion toman in one entry is a mistake in what was heard. */
    const val MAX = 100_000_000_000L

    /**
     * The amount in toman for [value] said with [unit] ("thousand", "million", "billion", "toman", "rial" or none).
     * A bare number under 1000 means thousands of toman (صد تومن = ۱۰۰٬۰۰۰). Returns 0 when it makes no sense.
     */
    fun toman(value: Double, unit: String?): Long {
        if (value.isNaN() || value.isInfinite() || value <= 0) return 0
        val v = when (unit?.trim()?.lowercase().orEmpty()) {
            "thousand", "k" -> value * 1_000
            "million" -> value * 1_000_000
            "billion" -> value * 1_000_000_000
            "rial" -> value / 10
            else -> if (value < 1000) value * 1000 else value
        }
        val r = Math.round(v)
        return if (r in 1..MAX) r else 0
    }

    /** 257000 → "257,000". */
    fun group(amount: Long): String = amount.toString().reversed().chunked(3).joinToString(",").reversed()

    /** The number as shown: Persian digits and "٬" in Persian, plain digits and "," in English. */
    fun format(amount: Long, fa: Boolean): String {
        val g = group(amount)
        return if (!fa) g else g.map { c -> if (c in '0'..'9') '۰' + (c - '0') else if (c == ',') '٬' else c }.joinToString("")
    }

    /** Persian and Arabic-Indic digits to plain ones; thousands separators between digits are dropped. */
    fun asciiDigits(text: String): String {
        val s = buildString { for (c in text) append(when (c) { in '۰'..'۹' -> '0' + (c - '۰'); in '٠'..'٩' -> '0' + (c - '٠'); else -> c }) }
        return s.replace(Regex("(?<=\\d)[,٬،](?=\\d{3})"), "")
    }

    class Quick(val amount: Long, val income: Boolean, val note: String)

    private val incomeWords = Regex("حقوق|درآمد|واریز|دریافت|پاداش|عیدی|سود|فروختم|salary|income|received")
    private val filler = Regex("(^|\\s)(پول|دادم|بابت|برای|خرج|کردم|پرداخت|پرداختم|هزینه|تومان|تومن|تومانی)(?=\\s|$)")

    /** "۲۵۷ هزار اسنپ" typed without the assistant: the amount, whether it is income, and the rest as the note. */
    fun parseQuick(text: String): Quick? {
        val s = asciiDigits(text)
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*(میلیارد|میلیون|هزار|k|تومان|تومن|ریال)?").find(s) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val unit = when (m.groupValues[2]) {
            "میلیارد" -> "billion"; "میلیون" -> "million"; "هزار", "k" -> "thousand"; "ریال" -> "rial"; "تومان", "تومن" -> "toman"; else -> "none"
        }
        val amount = toman(value, unit)
        if (amount <= 0) return null
        var rest = s.removeRange(m.range)
        repeat(2) { rest = rest.replace(filler, " ") }
        return Quick(amount, incomeWords.containsMatchIn(s), rest.replace(Regex("\\s+"), " ").trim().take(120))
    }
}
