package com.yadavard.app

import java.time.LocalDate

/**
 * Fixed yearly occasions whose date belongs to one calendar: the religious ones are Hijri (so the Gregorian or Persian
 * date moves from year to year), a few national or international ones are Persian or Gregorian. Public holidays are
 * not listed on purpose: they are decided every year.
 */
object Occasions {
    class Occasion(val names: List<String>, val calendar: CalendarSystem, val month: Int, val day: Int) {
        val title: String get() = names.first()
        /** "CAL:month:day", the way levels and people refer to an occasion. */
        val key: String get() = "${calendar.name}:$month:$day"
        /** Something to greet people on (not a day of mourning). */
        val joyful: Boolean get() = listOf("شهادت", "رحلت", "وفات", "عاشورا", "تاسوعا", "اربعین", "ضربت", "آخر صفر", "حماسه", "ملی شدن", "عرفه", "آزادسازی", "قیام")
            .none { title.contains(it) }
        /** An official day off in Iran. Hijri days are fixed by the calendar, but the real day can differ by one (moon sighting). */
        val holiday: Boolean get() = Triple(calendar, month, day) in official
    }

    private val official: Set<Triple<CalendarSystem, Int, Int>> = buildSet {
        listOf(1 to 9, 1 to 10, 2 to 20, 2 to 28, 2 to 30, 3 to 17, 6 to 3, 7 to 13, 7 to 27, 8 to 15, 9 to 21, 10 to 1, 10 to 2, 10 to 25, 12 to 10, 12 to 18)
            .forEach { add(Triple(CalendarSystem.HIJRI, it.first, it.second)) }
        listOf(1 to 1, 1 to 2, 1 to 3, 1 to 4, 1 to 12, 1 to 13, 3 to 14, 3 to 15, 11 to 22, 12 to 29)
            .forEach { add(Triple(CalendarSystem.PERSIAN, it.first, it.second)) }
    }

    private fun h(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.HIJRI, month, day)
    private fun p(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.PERSIAN, month, day)
    private fun g(month: Int, day: Int, vararg names: String) = Occasion(names.toList(), CalendarSystem.GREGORIAN, month, day)

    val all: List<Occasion> = listOf(
        // ---- Hijri (religious; the first name is the title) ----
        h(1, 1, "آغاز سال قمری", "اول محرم", "سال نو قمری"),
        h(1, 9, "تاسوعا", "تاسوعای حسینی"),
        h(1, 10, "عاشورا", "روز عاشورا", "عاشورای حسینی"),
        h(1, 25, "شهادت امام سجاد", "شهادت امام زین العابدین"),
        h(2, 20, "اربعین", "اربعین حسینی", "اربعین امام حسین"),
        h(2, 28, "رحلت پیامبر و شهادت امام حسن", "رحلت پیامبر", "رحلت رسول اکرم", "شهادت امام حسن", "شهادت امام حسن مجتبی", "رحلت حضرت محمد"),
        h(2, 30, "شهادت امام رضا", "آخر صفر"),
        h(3, 1, "هجرت پیامبر از مکه به مدینه", "هجرت پیامبر"),
        h(3, 8, "شهادت امام حسن عسکری"),
        h(3, 9, "آغاز امامت امام زمان", "عید زهرا"),
        h(3, 12, "میلاد پیامبر (اهل سنت)", "میلاد پیامبر اهل سنت", "میلاد پیامبر سنی"),
        h(3, 17, "میلاد پیامبر و امام صادق", "میلاد پیامبر", "میلاد رسول اکرم", "میلاد حضرت محمد", "میلاد امام صادق", "ولادت پیامبر", "هفته وحدت"),
        h(4, 8, "میلاد امام حسن عسکری"),
        h(4, 10, "وفات حضرت معصومه"),
        h(5, 5, "میلاد حضرت زینب و روز پرستار", "میلاد حضرت زینب", "روز پرستار"),
        h(6, 3, "شهادت حضرت فاطمه", "شهادت حضرت زهرا", "شهادت فاطمه زهرا"),
        h(6, 20, "میلاد حضرت فاطمه و روز مادر", "میلاد حضرت فاطمه", "میلاد حضرت زهرا", "میلاد فاطمه زهرا", "روز مادر", "روز زن"),
        h(7, 1, "میلاد امام باقر"),
        h(7, 3, "شهادت امام هادی"),
        h(7, 10, "میلاد امام جواد"),
        h(7, 13, "میلاد امام علی و روز پدر", "میلاد امام علی", "ولادت امام علی", "میلاد حضرت علی", "روز پدر"),
        h(7, 15, "وفات حضرت زینب"),
        h(7, 25, "شهادت امام کاظم"),
        h(7, 26, "وفات حضرت ابوطالب"),
        h(7, 27, "مبعث پیامبر", "مبعث", "عید مبعث", "بعثت پیامبر"),
        h(8, 3, "میلاد امام حسین و روز پاسدار", "میلاد امام حسین", "ولادت امام حسین", "روز پاسدار"),
        h(8, 4, "میلاد حضرت عباس و روز جانباز", "میلاد حضرت عباس", "میلاد ابوالفضل", "میلاد ابوالفضل العباس", "روز جانباز"),
        h(8, 5, "میلاد امام سجاد", "میلاد امام زین العابدین"),
        h(8, 11, "میلاد حضرت علی اکبر و روز جوان", "میلاد حضرت علی اکبر", "روز جوان"),
        h(8, 15, "میلاد امام زمان", "نیمه شعبان", "میلاد حضرت مهدی", "ولادت امام زمان"),
        h(9, 1, "آغاز ماه رمضان", "آغاز رمضان", "اول ماه رمضان"),
        h(9, 10, "وفات حضرت خدیجه"),
        h(9, 15, "میلاد امام حسن", "میلاد امام حسن مجتبی", "ولادت امام حسن"),
        h(9, 17, "جنگ بدر", "روز جنگ بدر"),
        h(9, 19, "ضربت خوردن امام علی", "شب ضربت", "شب قدر اول"),
        h(9, 21, "شهادت امام علی", "شب بیست و یکم رمضان", "شب قدر دوم"),
        h(9, 23, "شب قدر", "شب بیست و سوم رمضان", "شب قدر سوم"),
        h(10, 1, "عید فطر", "عید سعید فطر"),
        h(10, 2, "دومین روز عید فطر", "تعطیلی عید فطر"),
        h(10, 25, "شهادت امام صادق"),
        h(11, 1, "میلاد حضرت معصومه و روز دختر", "میلاد حضرت معصومه", "روز دختر"),
        h(11, 11, "میلاد امام رضا", "ولادت امام رضا"),
        h(11, 25, "دحوالارض"),
        h(11, 29, "شهادت امام جواد"),
        h(12, 1, "ازدواج حضرت علی و حضرت فاطمه", "ازدواج حضرت علی", "ازدواج حضرت زهرا"),
        h(12, 9, "روز عرفه", "عرفه"),
        h(12, 10, "عید قربان", "عید سعید قربان", "عید اضحی"),
        h(12, 15, "میلاد امام هادی"),
        h(12, 18, "عید غدیر خم", "عید غدیر", "غدیر", "غدیر خم"),
        h(12, 24, "عید مباهله", "مباهله"),
        h(12, 25, "نزول سورهٔ هل اتی", "سوره هل اتی"),
        // ---- Persian (national) ----
        p(1, 1, "نوروز", "عید نوروز", "سال نو شمسی", "اول فروردین"),
        p(1, 2, "دومین روز نوروز"),
        p(1, 3, "سومین روز نوروز"),
        p(1, 4, "چهارمین روز نوروز"),
        p(1, 12, "روز جمهوری اسلامی"),
        p(1, 13, "سیزده بدر", "سیزدهبدر"),
        p(2, 1, "روز بزرگداشت سعدی", "روز سعدی"),
        p(2, 10, "روز ملی خلیج فارس", "روز خلیج فارس"),
        p(2, 9, "روز شوراها"),
        p(2, 12, "روز معلم", "روز بزرگداشت استاد مطهری"),
        p(2, 25, "روز بزرگداشت فردوسی", "روز فردوسی"),
        p(2, 27, "روز ارتباطات و روابط عمومی", "روز روابط عمومی"),
        p(3, 3, "آزادسازی خرمشهر", "فتح خرمشهر"),
        p(3, 14, "رحلت امام خمینی", "رحلت امام"),
        p(3, 15, "قیام ۱۵ خرداد", "قیام پانزده خرداد"),
        p(4, 7, "روز قوه قضاییه", "روز قوه قضائیه"),
        p(5, 14, "سالروز مشروطیت", "روز مشروطه"),
        p(6, 5, "روز بزرگداشت رازی و روز داروسازی", "روز رازی", "روز داروسازی"),
        p(6, 8, "روز مبارزه با تروریسم"),
        p(6, 31, "آغاز هفته دفاع مقدس", "هفته دفاع مقدس"),
        p(7, 7, "روز آتش‌نشانی", "روز آتشنشانی"),
        p(9, 5, "روز بسیج مستضعفان", "روز بسیج"),
        p(9, 7, "روز نیروی دریایی"),
        p(8, 7, "روز کوروش بزرگ", "روز کوروش"),
        p(8, 13, "روز دانش‌آموز", "روز دانشآموز"),
        p(9, 16, "روز دانشجو"),
        p(9, 30, "شب یلدا", "یلدا"),
        p(10, 9, "حماسه ۹ دی", "حماسه نه دی"),
        p(11, 12, "آغاز دهه فجر", "ورود امام خمینی"),
        p(11, 19, "روز نیروی هوایی"),
        p(11, 22, "پیروزی انقلاب اسلامی", "۲۲ بهمن", "بائیس بهمن"),
        p(12, 5, "روز مهندس", "روز بزرگداشت خواجه نصیر"),
        p(12, 15, "روز درختکاری"),
        p(12, 29, "روز ملی شدن صنعت نفت", "ملی شدن نفت"),
        // ---- Gregorian (international) ----
        g(1, 1, "سال نو میلادی", "اول ژانویه"),
        g(2, 14, "روز ولنتاین", "ولنتاین"),
        g(3, 8, "روز جهانی زن"),
        g(3, 20, "روز جهانی شادی"),
        g(4, 7, "روز جهانی بهداشت"),
        g(4, 22, "روز جهانی زمین"),
        g(5, 1, "روز جهانی کارگر", "روز کارگر"),
        g(6, 1, "روز جهانی کودک"),
        g(6, 5, "روز جهانی محیط زیست"),
        g(9, 21, "روز جهانی صلح"),
        g(10, 1, "روز جهانی سالمندان"),
        g(10, 5, "روز جهانی معلم"),
        g(10, 16, "روز جهانی غذا"),
        g(10, 31, "هالووین"),
        g(11, 19, "روز جهانی مرد"),
        g(12, 10, "روز جهانی حقوق بشر"),
        g(12, 24, "شب کریسمس"),
        g(12, 25, "کریسمس", "روز کریسمس", "christmas"),
        g(12, 31, "شب سال نو میلادی"),
    )

    /** The occasions worth greeting people on, one per day (the first name of a day wins), for pickers. */
    fun greetingChoices(): List<Occasion> = all.filter { it.joyful }.distinctBy { it.key }

    /** Every occasion that falls on [date], in any of the three calendars (a 30th of a 29-day Hijri month falls on the 29th). */
    fun on(date: LocalDate): List<Occasion> {
        val parts = CalendarSystem.entries.associateWith { Dates.parts(date, it) }
        return all.filter { o ->
            val pt = parts.getValue(o.calendar)
            pt.month == o.month && pt.day == minOf(o.day, Dates.monthLength(pt.year, pt.month, o.calendar))
        }
    }

    /** The official days off among [days] (Iranian official events; Fridays are not included). */
    fun holidays(days: List<LocalDate>): Set<LocalDate> = days.filter { d -> on(d).any { it.holiday } }.toSet()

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
