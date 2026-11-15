package com.yadavard.app

import java.time.LocalDate

/**
 * Fixed yearly occasions whose date belongs to one calendar: the religious ones are Hijri (so the Gregorian or Persian
 * date moves from year to year), a few national or international ones are Persian or Gregorian. Public holidays are
 * not listed on purpose: they are decided every year.
 */
object Occasions {
    class Occasion(val names: List<String>, val calendar: CalendarSystem, val month: Int, val day: Int)

    private fun h(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.HIJRI, month, day)
    private fun p(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.PERSIAN, month, day)
    private fun g(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.GREGORIAN, month, day)

    val all: List<Occasion> = listOf(
        h(1, 9, "تاسوعا", "تاسوعای حسینی"),
        h(1, 10, "عاشورا", "روز عاشورا", "عاشورای حسینی"),
        h(1, 25, "شهادت امام سجاد", "شهادت امام زین العابدین"),
        h(2, 20, "اربعین", "اربعین حسینی", "اربعین امام حسین"),
        h(2, 28, "رحلت پیامبر", "رحلت رسول اکرم", "شهادت امام حسن", "شهادت امام حسن مجتبی", "رحلت حضرت محمد"),
        h(2, 30, "شهادت امام رضا", "آخر صفر"),
        h(3, 8, "شهادت امام حسن عسکری"),
        h(3, 9, "آغاز امامت امام زمان"),
        h(3, 12, "میلاد پیامبر اهل سنت", "میلاد پیامبر سنی"),
        h(3, 17, "میلاد پیامبر", "میلاد رسول اکرم", "میلاد حضرت محمد", "میلاد امام صادق", "ولادت پیامبر", "هفته وحدت"),
        h(6, 3, "شهادت حضرت فاطمه", "شهادت حضرت زهرا", "شهادت فاطمه زهرا"),
        h(6, 20, "میلاد حضرت فاطمه", "میلاد حضرت زهرا", "میلاد فاطمه زهرا", "روز مادر"),
        h(7, 1, "میلاد امام باقر"),
        h(7, 3, "شهادت امام هادی"),
        h(7, 10, "میلاد امام جواد"),
        h(7, 13, "میلاد امام علی", "ولادت امام علی", "میلاد حضرت علی", "روز پدر"),
        h(7, 25, "شهادت امام کاظم"),
        h(7, 27, "مبعث", "عید مبعث", "بعثت پیامبر"),
        h(8, 3, "میلاد امام حسین", "ولادت امام حسین", "روز پاسدار"),
        h(8, 4, "میلاد حضرت عباس", "میلاد ابوالفضل", "میلاد ابوالفضل العباس", "روز جانباز"),
        h(8, 5, "میلاد امام سجاد", "میلاد امام زین العابدین"),
        h(8, 11, "میلاد حضرت علی اکبر", "روز جوان"),
        h(8, 15, "میلاد امام زمان", "نیمه شعبان", "میلاد حضرت مهدی", "ولادت امام زمان"),
        h(9, 1, "آغاز رمضان", "اول ماه رمضان"),
        h(9, 15, "میلاد امام حسن", "میلاد امام حسن مجتبی", "ولادت امام حسن"),
        h(9, 19, "ضربت خوردن امام علی", "شب ضربت"),
        h(9, 21, "شهادت امام علی", "شب بیست و یکم رمضان"),
        h(10, 1, "عید فطر", "عید سعید فطر"),
        h(10, 25, "شهادت امام صادق"),
        h(11, 1, "میلاد حضرت معصومه", "روز دختر"),
        h(11, 11, "میلاد امام رضا", "ولادت امام رضا"),
        h(11, 29, "شهادت امام جواد"),
        h(12, 9, "عرفه", "روز عرفه"),
        h(12, 10, "عید قربان", "عید سعید قربان", "عید اضحی"),
        h(12, 18, "عید غدیر", "غدیر", "عید غدیر خم"),
        p(1, 1, "نوروز", "عید نوروز", "سال نو شمسی"),
        p(1, 13, "سیزده بدر", "سیزدهبدر"),
        p(9, 30, "شب یلدا", "یلدا"),
        g(1, 1, "سال نو میلادی", "اول ژانویه"),
        g(2, 14, "ولنتاین", "روز ولنتاین"),
        g(12, 25, "کریسمس", "روز کریسمس", "christmas"),
    )

    /** Letters that vary in writing (Arabic/Persian forms, spaces, half-spaces) are flattened before names are compared. */
    fun flat(text: String): String = buildString {
        text.lowercase().forEach { c ->
            when (c) {
                ' ', '‌', '‏', '‎', 'ـ', 'ً', 'ٌ', 'ٍ', 'َ', 'ُ', 'ِ', 'ّ', 'ْ', '،', ',', '.', '(', ')' -> Unit
                'ي', 'ى' -> append('ی')
                'ك' -> append('ک')
                'ة' -> append('ه')
                'أ', 'إ', 'ٱ' -> append('ا')
                else -> append(c)
            }
        }
    }

    private val index: List<Pair<String, Occasion>> = all.flatMap { o -> o.names.map { flat(it) to o } }
        .sortedByDescending { it.first.length }

    /** The occasion named somewhere in [text] (the longest name wins), or null. */
    fun find(text: String): Occasion? {
        val f = flat(text)
        return index.firstOrNull { f.contains(it.first) }?.second
    }

    /** The Hijri month (1..12) written as [name] ("رمضان", "ذی‌القعده", "ربیع الاول"…), or 0. */
    fun hijriMonth(name: String): Int {
        val f = flat(name).replace("ال", "ال")
        val table = listOf("محرم", "صفر", "ربیعالاول", "ربیعالثانی", "جمادیالاول", "جمادیالثانی", "رجب", "شعبان", "رمضان",
            "شوال", "ذیقعده", "ذیحجه")
        table.indexOf(f).takeIf { it >= 0 }?.let { return it + 1 }
        return when (f) {
            "ربیعالاولی", "ربیع1", "ربیعاول" -> 3
            "ربیعالثانی", "ربیعثانی", "ربیع2" -> 4
            "جمادیالاولی", "جمادیاول" -> 5
            "جمادیالثانیه", "جمادیثانی" -> 6
            "ذیالقعده", "ذیقعدة" -> 11
            "ذیالحجه", "ذیحجة" -> 12
            else -> 0
        }
    }

    /** The next date on or after [today] that falls on [day] of [month] in [cal] (the day is shortened to fit the month). */
    fun nextDate(cal: CalendarSystem, month: Int, day: Int, today: LocalDate, year: Int? = null): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        val current = Dates.parts(today, cal).year
        fun build(y: Int): LocalDate? = runCatching {
            Dates.date(y, month, minOf(day, Dates.monthLength(y, month, cal)), cal)
        }.getOrNull()
        if (year != null) return build(year)
        val thisYear = build(current) ?: return null
        return if (thisYear.isBefore(today)) build(current + 1) else thisYear
    }

    /** A date as the user said it: the real day, and the calendar it belongs to. */
    class Said(val date: LocalDate, val calendar: CalendarSystem)

    /**
     * What the assistant gave for a date said in a calendar: an occasion by name, or the calendar with a month and a day.
     * The app (not the model) works out the real day, so Hijri dates are exact.
     */
    fun resolve(occasion: String?, calendarName: String?, month: Int?, day: Int?, year: Int?, today: LocalDate): Said? {
        if (!occasion.isNullOrBlank()) find(occasion)?.let { o ->
            nextDate(o.calendar, o.month, o.day, today)?.let { return Said(it, o.calendar) }
        }
        val cal = runCatching { CalendarSystem.valueOf(calendarName?.trim()?.uppercase() ?: return null) }.getOrNull() ?: return null
        if (month == null || day == null) return null
        return nextDate(cal, month, day, today, year)?.let { Said(it, cal) }
    }

    /** What the model is told about dates in other calendars (shared by the reminder prompts). */
    val PROMPT = """Dates in other calendars: keep a date in the calendar the user said it in; never convert it. If they say a Hijri (قمری) date, a Gregorian (میلادی) date or a Persian (شمسی) date, give date_calendar (PERSIAN|GREGORIAN|HIJRI), date_month (1..12) and date_day, plus date_year only when a year was said; the app finds the real day. Hijri months: 1 محرم, 2 صفر, 3 ربیع‌الاول, 4 ربیع‌الثانی, 5 جمادی‌الاول, 6 جمادی‌الثانی, 7 رجب, 8 شعبان, 9 رمضان, 10 شوال, 11 ذی‌القعده, 12 ذی‌الحجه. A Gregorian month name means GREGORIAN, a Persian month name means PERSIAN. For a named occasion (میلاد امام حسین، عاشورا، عید غدیر، کریسمس، نوروز…) put its name in "occasion" exactly as said and give no date; the app knows its date. "Every year on that date" = unit YEARS with the same fields (the date then repeats in its own calendar every year); without "every year" it is one reminder at the next such date. offset_days = days from that date to the alert, negative = before ("یک هفته قبل از میلاد امام حسین" = occasion + offset_days -7; "a week before 20 January" = -7). When date_* or occasion is used, first_at only needs the time of day (its date is ignored; 09:00 when no time was said). Only when the user asks to SAVE the date in another calendar ("شمسی ذخیره کن") set save_as to that calendar; otherwise leave it out."""
}
