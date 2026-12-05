@file:OptIn(ExperimentalLayoutApi::class)

package com.yadavard.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * One page of the guide: what it is ([text], bullet points start with "•"), where to find it ([where]), sentences to
 * try ([examples]) and a picture: a real screenshot ([image]) or something drawn live ([visual]).
 */
private class Topic(val icon: ImageVector, val title: String, val text: String, val where: String = "", val examples: List<String> = emptyList(),
                    val image: Int? = null, val visual: (@Composable () -> Unit)? = null)

private class Section(val title: String, val emoji: String, val topics: List<Topic>)

@Composable
private fun TierSamples() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf(Tier.BRONZE to t("زیر ۲۰۰", "under 200"), Tier.SILVER to t("۲۰۰ تا ۵۰۰", "200–500"), Tier.GOLD to t("۵۰۰ تا ۱۵۰۰", "500–1500"),
            Tier.DIAMOND to t("بیش از ۱۵۰۰", "over 1500")).forEach { (tier, range) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TierFrame(tier, 84.dp) { Text("🐣", fontSize = 18.sp) }
                Text(t(tier.fa, tier.en), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(range, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuickSteps() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "➕" to t("بساز: دکمهٔ «یادآوری جدید»، یا فقط در کادر بالای خانه بنویس «فردا ساعت ۹ تماس با مامان».", "Create: the New reminder button, or just type “call mum tomorrow 9am” in the box on top."),
            "🎙️" to t("بگو: دکمهٔ میکروفون را بزن و عادی حرف بزن؛ دستیار خودش یادآوری را می‌سازد.", "Say it: tap the mic and talk normally; the assistant creates the reminder."),
            "🔔" to t("یادت می‌اندازد: سر وقت اعلان یا زنگ می‌آید؛ «انجام شد» یا «تعویق» را بزن.", "It reminds you: a notification or alarm arrives on time; tap Done or Snooze."),
            "✅" to t("انجام بده: کارت را در خانه به یک طرف بکش تا انجام شود؛ به طرف دیگر تا حذف شود (با امکان برگرداندن).", "Get it done: swipe a card one way for done, the other to delete (with undo)."),
        ).forEachIndexed { i, (emoji, text) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Text(emoji, fontSize = 18.sp) }
                Spacer(Modifier.width(10.dp))
                Text("${n(i + 1)}. $text", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun sections() = listOf(
    Section(t("شروع سریع", "Quick start"), "🚀", listOf(
        Topic(Icons.Rounded.AutoAwesome, t("چهار قدم تا اولین یادآوری", "Four steps to your first reminder"), "", visual = { QuickSteps() }),
        Topic(Icons.Rounded.AddAlert, t("ساختن یادآوری", "Create reminders"),
            t("زمان، تکرار، دسته و نوع یادآوری را از جمله‌ات می‌فهمد؛ یا خودت در صفحهٔ ساخت انتخاب می‌کنی.\n• زمان: تاریخ و ساعت، یا «فردا»، «۲ ساعت دیگه».\n• تکرار: یک‌باره، هر چند ساعت (برای دارو)، روزانه، هفتگی با انتخاب روزها، ماهانه، سالانه و «چند روز پس از انجام».\n• اعلان یا زنگ تمام‌صفحه (برای کارهای مهم، حتی روی صفحهٔ قفل).\n• یادآوری زودتر (مثلاً یک روز قبل) و «تکرار هشدار تا انجام».\n• دسته‌بندی رنگی و علامت «مهم».",
                "It understands time, repeat, category and alert type from your sentence, or you set them on the create page.\n• Time: date and hour, or “tomorrow”, “in 2 hours”.\n• Repeat: once, every few hours (pills), daily, weekly on chosen days, monthly, yearly and “N days after done”.\n• Notification or full-screen alarm (for important things, even on the lock screen).\n• Advance notice (e.g. a day before) and “keep reminding until done”.\n• A coloured category and an “important” mark."),
            where = t("دکمهٔ «یادآوری جدید» روی صفحهٔ خانه و تقویم", "The New reminder button on Home and Calendar"),
            examples = listOf(t("فردا ساعت ۱۰ جلسه کاری", "work meeting tomorrow 10am"), t("هر شب ساعت ۱۰ قرص، با زنگ", "pills every night 10pm, as an alarm"),
                t("۲۰ هر ماه قسط وام", "loan payment on the 20th every month"), t("هر شنبه و سه‌شنبه ساعت ۶ عصر باشگاه", "gym every Saturday and Tuesday 6pm"))),
        Topic(Icons.Rounded.TaskAlt, t("انجام شد، انجام نشد، تعویق، حذف", "Done, missed, snooze, delete"),
            t("• «انجام شد»: در آمار و امتیاز تو حساب می‌شود. اگر همان روز موعد (یا زودتر) بزنی سبز است؛ از فردای موعد به بعد زرد و «با تعویق انجام شد» ثبت می‌شود (بازهم انجام‌شده حساب می‌شود، فقط در آمار جدا دیده می‌شود).\n• «انجام نشد»: در آمار ثبت می‌شود و در بخش جدا دیده می‌شود.\n• تعویق: از اعلان، ۵ تا ۶۰ دقیقه عقب می‌اندازد (مدتش در تنظیمات است).\n• حذف: یادآوری و اعلان‌های آیندهاش پاک می‌شود و «انجام‌نشده»هایش هم از آمار برداشته می‌شود؛ کارهای انجام‌شده می‌مانند.\n• اگر یادآوریِ تکرارشونده را حذف کنی، می‌پرسد: «فقط همین بار» (بقیهٔ تکرارها می‌ماند) یا «همهٔ تکرارها».\n• هر کدام را با «برگرداندن» پایین صفحه پس بگیر.",
                "• Done: counts in your stats and points. On the due day (or earlier) it is green; from the day after it is yellow, “done late” (still counted as done, shown apart in the stats).\n• Missed: recorded in stats and shown apart.\n• Snooze: from the notification, 5–60 minutes (the length is in Settings).\n• Delete: the reminder and its alerts go, and its missed entries leave the stats; what you did stays counted.\n• Deleting a repeating reminder asks: “Only this time” (the rest stays) or “All repeats”.\n• Take any of them back with Undo at the bottom."),
            examples = listOf(t("قرص رو خوردم", "I took the pills"), t("باشگاه امروز نرفتم", "I skipped the gym today"))),
        Topic(Icons.Rounded.CalendarMonth, t("تقویم، جست‌وجو و فیلتر", "Calendar, search and filters"),
            t("• تقویم ماهانه شمسی یا میلادی، با نقطه‌های رنگی روزهای دارای یادآوری؛ روی یک روز بزن تا کارهایش را ببینی و بساز.\n• خانه: بخش‌های «نیاز به توجه»، امروز، فردا، این هفته، بعدتر و انجام‌شده.\n• بالای خانه: جست‌وجو در یادآوری‌ها و فیلترهای «فقط امروز»، «همه»، «عمومی»، «شخصی» و دسته‌ها.",
                "• A monthly Persian or Gregorian calendar with coloured dots on days that have reminders; tap a day to see and add.\n• Home: Needs attention, Today, Tomorrow, This week, Later and Done.\n• At the top of Home: search and the Today only, All, General, Personal and category filters."),
            where = t("تب «تقویم» و صفحهٔ «خانه»", "The Calendar tab and Home")),
    )),
    Section(t("قابلیت‌ها (پلاگین‌ها)", "Features (plugins)"), "🧩", listOf(
        Topic(Icons.Rounded.Extension, t("روشن و خاموش کردن قابلیت‌ها", "Turn features on and off"),
            t("• «ابزارها» (پایین صفحه): همهٔ قابلیت‌ها آنجاست؛ روشن‌ها بالا به صورت کاشی، خاموش‌ها پایین با کلید روشن کردن.\n• از اول فقط «یادداشت‌ها» و «آمار» روشن است؛ بقیه را خودت روشن می‌کنی.\n• خاموش کردن اطلاعات را پاک نمی‌کند؛ فقط قابلیت را از صفحه‌ها و از دستیار برمی‌دارد. دوباره روشن کنی همه‌چیز برمی‌گردد.\n• تنظیمات هر قابلیت داخل خودش است: آیکون ⚙️ بالای صفحهٔ همان قابلیت (مثلاً دسته‌های دخل و خرج، ساعت خلاصهٔ ارتباطات، صدای دارو).",
                "• Tools (bottom bar): every feature is there; the ones on as tiles at the top, the ones off below with a switch.\n• Only Notes and Stats start on; you turn on the rest.\n• Switching off never deletes data; it only removes the feature from the screens and the assistant. Switch it on and everything is back.\n• Each feature has its own settings inside it: the ⚙️ at the top of its screen (e.g. money categories, the relationships summary time, the medicine sound)."),
            where = t("ابزارها", "Tools")),
        Topic(Icons.Rounded.HourglassBottom, t("زمان صفحه", "Screen time"),
            t("• در «ابزارها» زمان صفحه را روشن کن و اجازهٔ «دسترسی به استفاده» را بده؛ دکمهٔ «زمان صفحه» در خانه می‌آید.\n• می‌بینی امروز هر برنامه چقدر باز بوده. روی هر برنامه بزن و سقف روزانه بگذار (مثلاً اینستاگرام ۳۰ دقیقه).\n• ۵ دقیقه مانده به سقف، یادیمو از گوشهٔ صفحه خبر می‌دهد (اگر یادیمو خاموش باشد، یک اعلان).\n• بعد از سقف، به انتخاب خودت: یا فقط یادآوری با یک پیشنهاد (کتاب، زنگ به خانواده، قدم زدن…؛ اگر «ارتباطات» روشن باشد، اسم کسی که نوبتش است)، یا صفحهٔ کامل «وقتت تمام شد» با «خارج می‌شوم» و «۵ یا ۱۵ دقیقهٔ دیگر».\n• برای نشان دادن صفحهٔ کامل و یادیمو روی برنامه‌ها، اجازهٔ «نمایش روی سایر برنامه‌ها» هم لازم است.\n• همهٔ این اطلاعات فقط روی گوشی است.",
                "• Turn on Screen time in Tools and allow “usage access”; a Screen time button shows on Home.\n• See how long each app was open today. Tap one to set a daily limit (e.g. Instagram 30 minutes).\n• 5 minutes before the limit Yadimo says so from the corner (or a notification when Yadimo is off).\n• After the limit, as you choose: a reminder with a tip (reading, calling family, a walk…; with Relationships on, the name of someone due), or a full “time is up” screen with “I'll stop” and “5 or 15 more minutes”.\n• The full screen and Yadimo over apps need “Display over other apps” too.\n• All of this stays on the phone."),
            where = t("ابزارها ← زمان صفحه", "Tools → Screen time")),
        Topic(Icons.Rounded.Medication, t("دارو و سلامت", "Medicine"),
            t("• در «ابزارها» دارو و سلامت را روشن کن.\n• داروی تازه: اسم، شکل (قرص، کپسول، شربت، آمپول، قطره، اسپری…)، قدرت، و «چه ساعت‌هایی و هر بار چقدر» (مثلاً صبح ۱ عدد، شب ۲ عدد؛ نیم قرص هم می‌شود).\n• هر چند وقت یک بار: هر روز، یک روز در میان، هر چند روز، روزهای هفته، یا در صورت نیاز. شروع و پایان دوره (مثلاً ۷ روز آنتی‌بیوتیک)، و قبل/بعد/همراه غذا یا ناشتا.\n• موجودی: چند تا داری و هر بستهٔ تمدید چند تاست؛ چند روز مانده به تمام شدن هم خبر بدهد (پیش‌فرض ۵ روز).\n• سر هر وقت زنگ دارو می‌زند و صفحهٔ سبز دارو می‌آید (یا اگر در تنظیمات بخواهی، فقط اعلان). داروهای هم‌ساعت با هم یک‌جا می‌آیند، با «همه رو خوردم»، تیک تک‌تک، «۱۰ دقیقه بعد» و «رد کردن». با هر «خوردم» به اندازهٔ همان نوبت از موجودی کم می‌شود (با «برگرداندن» برمی‌گردد). می‌توانی بخواهی اگر نخوردی هر چند دقیقه دوباره یادآوری کند.\n• کم‌موجودی: یک اعلان روزانه با دکمهٔ «تمدید کردم» و در برگهٔ «امروز» هشدار قرمز.\n• تا چند ساعت ثبت نکنی «جا افتاده» حساب می‌شود؛ در «آمار» درصد به‌موقع، با تأخیر و جا افتاده برای هر دارو و ۱۴ روز اخیر را می‌بینی.\n• این برنامه جای پزشک نیست؛ فقط یادآور است. اطلاعات فقط روی گوشی می‌ماند (و با همگام‌سازی ابری رمزشده) و به گروه‌ها نمی‌رود.",
                "• Turn on Medicine in Tools.\n• A new medicine: name, form (tablet, capsule, syrup, injection, drops, inhaler…), strength, and times with how much each time (e.g. morning 1, night 2; half tablets work).\n• How often: every day, every other day, every N days, weekdays or as needed. Start and end of the course (e.g. a 7-day antibiotic), and before/after/with a meal or an empty stomach.\n• Stock: how many you have and a usual pack; it warns you this many days before it runs out (default 5).\n• At each time a notification comes with Taken, In 10 minutes and Skip. Every Taken takes that dose off the stock (Undo puts it back). You can ask it to remind again every few minutes until you take it.\n• Running low: a daily notification with a Refilled button and a red warning in Today.\n• Not recorded for a few hours counts as missed; Stats show on time, late and missed per medicine and the last 14 days.\n• Add several medicines by voice or text: “Metformin 500 morning and night after meals, I have 60”.\n• This is a reminder, not medical advice. Data stays on the phone (encrypted if cloud sync is on) and never goes to groups."),
            where = t("ابزارها ← دارو و سلامت", "Tools → Medicine")),
        Topic(Icons.Rounded.Place, t("یادآور مکانی", "Location reminders"),
            t("• در «ابزارها» یادآور مکانی را روشن کن و اجازهٔ موقعیت (بهتر است «همیشه») را بده.\n• جا را روی نقشه بزن یا جست‌وجو کن، شعاع را بگذار (۵۰ متر تا ۵ کیلومتر) و بگو وقتی رسیدی یا رفتی، همان لحظه یا چند دقیقه/ساعت بعد یادت بیندازد.\n• تکرار: هر بار، روزی یک یا دو بار، یا فقط یک بار؛ فقط در ساعت‌ها یا روزهای مشخص.\n• «هر چند دقیقه نگاه کنم»: «همیشه» دقیق‌تر است و باتری بیشتری می‌برد؛ «هر ۱۰ یا ۱۵ دقیقه» کم‌مصرف و بدون اعلان ثابت.\n• موقعیتت فقط روی گوشی می‌ماند.",
                "• Turn on Location reminders in Tools and allow location (best: “all the time”).\n• Tap or search the place on the map, set a radius (50 m to 5 km) and say whether to remind you when you arrive or leave, right away or later.\n• Repeat: every time, once or twice a day, or once; only at certain hours or days.\n• How often to check: “always” is most precise and uses more battery; every 10 or 15 minutes is light and has no lasting notification.\n• Your location stays on the phone."),
            where = t("ابزارها ← یادآور مکانی", "Tools → Location reminders")),
        Topic(Icons.Rounded.Groups, t("ارتباطات: از آدم‌ها خبر بگیر", "Relationships: stay in touch"),
            t("• در «ابزارها» ارتباطات را روشن کن.\n• آدم‌ها را در «سطح»‌ها می‌گذاری: هفتگی، هر دو هفته، ماهی، یا «اعیاد و تولد». سطح‌ها را می‌توانی عوض یا اضافه کنی (فاصله به روز، مناسبت‌ها، تولد، و اینکه تماس، پیام یا دیدار «انجام شد» حساب شود).\n• افزودن: دستی، از مخاطبین گوشی (با اجازه)، یا با یک صدا یا نوشتهٔ طولانی: «سارا و علی هر هفته، مادربزرگ هر دو هفته، رضا فقط عیدها». قبل از ذخیره می‌بینی چه فهمید.\n• موعد هر نفر از آخرین ارتباطت حساب می‌شود. در فهرست یادآوری‌ها نمی‌آیند: هر روز یک اعلان کوتاه می‌گوید با چه کسانی ارتباط بگیری، و عقب‌افتاده‌ها در خانه با 🤝 دیده می‌شوند.\n• روی هر نفر بزن: «تماس گرفتم/پیام دادم/دیدار کردم»، «فردا یادآوری کن» یا «رد کردن این بار»، و دکمه‌های تماس، پیامک، واتس‌اپ و تلگرام.\n• مناسبت‌ها بیش از ۷۰ مورد است (قمری، شمسی، میلادی) و برای هر سطح تیک می‌خورد؛ برای هر آدم هم می‌توانی فاصله و مناسبت‌های مخصوص خودش را بگذاری (به‌جای سطح)، از جمله تولدش در هر سه تقویم.\n• همان روز موعد سبز است؛ از فردا زرد (با تعویق). «آمار» می‌گوید برای چه کسانی و در کدام سطح چقدر به‌موقع، با تعویق یا انجام‌نشده بوده‌ای.\n• اطلاعات فقط روی گوشی می‌ماند (و با همگام‌سازی ابری رمزشده)، و هرگز به گروه‌ها نمی‌رود.",
                "• Turn on Relationships in Tools.\n• You put people into levels: weekly, fortnightly, monthly or “Eids and birthdays”. Change them or add your own (a gap in days, occasions, birthdays, and whether a call, message or visit counts).\n• Add people by hand, from your phone contacts (with permission) or with one long voice note or text: “Sara and Ali every week, grandma every two weeks, Reza only on Eids”. You see what it understood before saving.\n• Each person due day counts from your last contact. They stay out of the reminder list: a short notification each day says who to get in touch with, and the late ones show on Home with 🤝.\n• Tap a person: “I called/messaged/visited”, “Tomorrow” or “Skip this time”, plus call, SMS, WhatsApp and Telegram buttons.\n• There are over 70 occasions (Hijri, Persian, Gregorian) to tick per level; for each person you can also set their own gap and occasions (instead of the level's), including their birthday in any calendar.\n• On the due day it is green; from the next day yellow (late). Stats show how on time, late or missed you were per person and level.\n• Data stays on the phone (encrypted if cloud sync is on) and never goes to groups."),
            where = t("ابزارها ← ارتباطات", "Tools → Relationships"),
            examples = listOf(t("سارا و علی هر هفته، مادربزرگ هر دو هفته، رضا فقط عیدها", "Sara and Ali every week, grandma every two weeks, Reza only on Eids"))),
    )),
    Section(t("تاریخ قمری، میلادی و شمسی", "Hijri, Gregorian and Persian dates"), "🌙", listOf(
        Topic(Icons.Rounded.Event, t("هر تاریخ در تقویم خودش می‌ماند", "Every date stays in its own calendar"),
            t("• برای هر یادآوری می‌توانی تقویمش را انتخاب کنی: شمسی، میلادی یا قمری.\n• تاریخ تبدیل نمی‌شود: «۱۵ رمضان» هر سال ۱۵ رمضان است (روزش در تقویم شمسی هر سال جابه‌جا می‌شود) و «۲۰ ژانویه» هر سال ۲۰ ژانویه است.\n• وقتی با صدا یا متن می‌گویی، همان تقویمی که گفتی ذخیره می‌شود؛ فقط اگر بگویی «شمسی ذخیره کن» به شمسی می‌رود.\n• مناسبت‌های ثابت را با اسم هم می‌فهمد: میلاد امام حسین، عاشورا، عید غدیر، کریسمس، نوروز…\n• «چند روز قبل»: مثلاً «هر سال یک هفته قبل از میلاد امام حسین یادم بنداز». برنامه هر سال روز میلاد را در تقویم قمری پیدا می‌کند و یک هفته قبلش خبر می‌دهد.\n• در «تقویم»، هر روزی را که انتخاب کنی تاریخش در هر سه تقویم و مناسبت‌های آن روز (مذهبی، ملی، جهانی) جدا از یادآوری‌ها نشان داده می‌شود؛ تعطیلات رسمی قرمزند.\n• روی کارت یادآوری، همان روز در دو تقویم دیگر هم ریز نوشته می‌شود. تقویم قمری محاسبه‌ای است و ممکن است با رؤیت هلال یک روز فرق کند؛ در «⚙️ تنظیمات ← ظاهر و زبان» می‌توانی یک روز جلو یا عقبش ببری.\n• اگر ماه قمری ۳۰ روز نداشت (مثلاً ۳۰ صفر)، روز ۲۹ام یادآوری می‌شود.\n• تعطیلات رسمی در برنامه نیست؛ مناسبت‌های ثابتِ مذهبی هست.",
                "• Each reminder has its own calendar: Persian, Gregorian or Hijri.\n• The date is never converted: “15 Ramadan” is 15 Ramadan every year (its Gregorian day moves), and “20 January” is 20 January every year.\n• What you say is saved in the calendar you said it in; only “save it in Persian” converts.\n• Fixed occasions are known by name: Imam Hussein's birthday, Ashura, Eid al-Ghadir, Christmas, Nowruz…\n• “Days before”: “every year a week before Imam Hussein's birthday”. Each year the app finds the day in the Hijri calendar and alerts you a week earlier.\n• In the Calendar tab, the day you pick shows its date in all three calendars and the day occasions (religious, national, international) apart from the reminders; official days off are red.\n• The reminder card also shows the day in the other two calendars, small. The Hijri calendar is calculated and can differ by a day from moon sighting; shift it by a day in ⚙️ Settings → Appearance.\n• If a Hijri month has no 30th day, the 29th is used.\n• Public holidays are not included; fixed religious occasions are."),
            where = t("ویرایش یادآوری ← «تقویم این تاریخ»", "Edit reminder → “Calendar of this date”"),
            examples = listOf(t("هر سال ۱۵ رمضان یادم بنداز روزه می‌گیرم", "every year on 15 Ramadan remind me about fasting"), t("هر سال یک هفته قبل از میلاد امام حسین یادم بنداز", "every year a week before Imam Hussein's birthday"),
                t("هر سال ۲۰ ژانویه تولد دوستم رو یادم بنداز", "every year on 20 January remind me of my friend's birthday"))),
    )),
    Section(t("دستیار هوشمند", "Smart assistant"), "🤖", listOf(
        Topic(Icons.Rounded.Mic, t("دستیار هوشمند", "Smart assistant"),
            t("دکمهٔ میکروفون را بزن و عادی حرف بزن، یا بنویس. دستیار یادآوری و یادداشت می‌سازد، عوض می‌کند، تیک می‌زند و به سؤال‌ها جواب می‌دهد. قبل از انجام، نشان می‌دهد چه می‌کند. چند کار را هم می‌شود با هم گفت. برای استفاده باید وارد حساب شوی و توکن داشته باشی (با ورود، ۱۰ توکن هدیه می‌گیری).",
                "Tap the mic and talk normally, or type. The assistant creates, changes and ticks reminders and notes and answers questions, and shows what it will do first. You can say several things at once. You need to be signed in with some tokens (you get 10 as a gift when you sign in)."),
            where = t("دکمهٔ میکروفون در خانه", "The mic button on Home"),
            examples = listOf(t("هفتهٔ بعد چه کارهایی دارم؟", "what do I have next week?"), t("جلسهٔ فردا رو ببر ساعت ۱۱", "move tomorrow's meeting to 11"),
                t("قرص رو هر ۸ ساعت کن", "make the pills every 8 hours"), t("نزدیک‌ترین تولد کیه؟", "whose birthday is next?"))),
        Topic(Icons.Rounded.Mic, t("ضبط شناور", "Floating recorder"),
            t("• با دکمهٔ میکروفون ویجت یا میان‌بر، ضبط شروع می‌شود و برنامه تمام‌صفحه باز نمی‌شود.\n• یک نوار کوچک ضبط روی همهٔ برنامه‌ها می‌ماند؛ می‌توانی همان‌طور که حرف می‌زنی در گوشی جابه‌جا شوی، پیام بخوانی یا برنامهٔ دیگری باز کنی.\n• با «ارسال» صدا برای دستیار می‌رود و جواب هم همان‌جا شناور می‌آید. با «لغو» دور ریخته می‌شود.\n• اگر «نمایش روی سایر برنامه‌ها» را اجازه نداده باشی، ضبط با یک اعلان (دکمهٔ ارسال و لغو) ادامه پیدا می‌کند.\n• ضبط بعد از ۹۰ ثانیه خودش ارسال می‌شود.",
                "• The mic button of the widget or shortcut starts recording without opening the app full screen.\n• A small recording bar floats over every app; keep talking while you move around the phone, read messages or open another app.\n• Send passes the voice to the assistant and the answer floats there too. Cancel throws it away.\n• Without “display over other apps”, recording goes on with a notification (Send and Cancel buttons).\n• After 90 seconds it is sent by itself."),
            where = t("ویجت صدا یا میان‌بر برنامه", "The voice widget or app shortcut")),
        Topic(Icons.Rounded.StickyNote2, t("یادداشت و لیست", "Notes and lists"),
            t("یادداشت‌ها رنگ، سنجاق، فهرست، شماره و چک‌لیست دارند. در کارت یادداشت روی آیتم‌های چک‌لیست بزن تا تیک بخورد. ویجت یادداشت با هر تغییر، حتی با دستیار، به‌روز می‌شود.",
                "Notes have colours, pins, bullet and numbered lists and checklists. Tap a checklist item on the note card to tick it. The note widget updates with every change, even from the assistant."),
            where = t("ابزارها ← یادداشت", "Tools → Notes"),
            examples = listOf(t("یه لیست خرید بذار: شیر، نان، تخم‌مرغ", "make a shopping list: milk, bread, eggs"), t("نان رو تیک بزن", "tick the bread"))),
    )),
    Section(t("دخل و خرج", "Money"), "💰", listOf(
        Topic(Icons.Rounded.Toll, t("ثبت دخل و خرج با صدا", "Record income and expense by voice"),
            t("• روشن کردن: «⚙️ تنظیمات ← دخل و خرج». بعد بالای خانه دکمهٔ 💰 می‌آید.\n• بگو (با میکروفون یا تایپ): هزینه یا درآمدت را عادی بگو؛ دستیار مبلغ، دسته و توضیح را درمی‌آورد. چند مورد را هم می‌شود در یک جمله گفت.\n• کارتی می‌بینی با مبلغ بزرگ، دسته و توضیح. چند ثانیه وقت داری با «اصلاح» درستش کنی یا با ✕ نادیده‌اش بگیری؛ اگر دست نزنی خودش ثبت می‌شود و پایین «برگرداندن» هم می‌آید.\n• «از الف به ب» و مسیر و مکان در توضیحات می‌رود.\n• عددی که بدون واحد گفته شود هزار تومان حساب می‌شود: «صد تومن» = ۱۰۰٬۰۰۰ تومان. «هزار»، «میلیون»، «میلیارد» و «ریال» را هم می‌فهمد. همیشه مبلغ کامل روی کارت نوشته می‌شود؛ اگر صدا را اشتباه شنید همان‌جا درستش کن.\n• دسته‌ها را خودش می‌گذارد (خوراک، حمل‌ونقل، قبض…) و اگر لازم باشد دستهٔ تازه می‌سازد. اگر دسته‌ای را عوض کنی، دفعهٔ بعد برای همان توضیح یادش می‌ماند.\n• می‌توانی بپرسی: «این ماه چقدر خرج کردم؟».\n• ثبت با صدا مثل بقیهٔ دستیار حساب و توکن می‌خواهد.",
                "• Turn on: ⚙️ Settings → Money. Then a 💰 button shows at the top of Home.\n• Say it (mic or typing): tell what you spent or got in plain words; the assistant works out the amount, category and note. Several in one sentence work too.\n• You see a card with a big amount, the category and the note. You have a few seconds to fix it with Edit or drop it with ✕; if you do nothing it saves itself and an Undo shows.\n• “From A to B”, routes and places go in the note.\n• A number without a unit counts as thousands of toman: “100 toman” = 100,000. It also understands thousand, million, billion and rial. The full amount is always on the card, so correct it there if the voice was misheard.\n• It picks the category (food, transport, bills…) and makes a new one if needed. If you change a category, it remembers it for that note.\n• You can ask: “how much did I spend this month?”.\n• Voice entry needs an account and tokens like the rest of the assistant."),
            where = t("دکمهٔ میکروفون در خانه", "The mic button on Home"),
            examples = listOf(t("۲۵۷ هزار اسنپ دادم از میدان آزادی تا ونک", "I paid 257 thousand for a taxi from A to B"), t("صد تومن نان و سیصد تومن میوه خریدم", "bread for 100 thousand and fruit for 300 thousand"),
                t("حقوق گرفتم ۲۰ میلیون", "I got my 20 million salary"), t("این ماه چقدر خرج کردم؟", "how much did I spend this month?"))),
        Topic(Icons.Rounded.Insights, t("گزارش، ثبت دستی و خروجی", "Report, manual entry and export"),
            t("دکمهٔ 💰 بالای خانه:\n• ماه را با فلش‌ها عوض کن (ماه‌های شمسی یا میلادی، مثل تنظیم تقویمت).\n• مانده، درآمد و هزینهٔ ماه، و مقایسه با ماه قبل.\n• حلقهٔ سهم هر دسته از خرج (یا درآمد) و نمودار هزینهٔ روزانه با میانگین.\n• فهرست ثبت‌ها به تفکیک روز؛ روی هر کدام بزن تا عوضش کنی یا حذفش کنی.\n• کادر بالا: بنویس «۲۵۷ هزار اسنپ» و فرم پر شده باز می‌شود تا تأیید کنی (رایگان و بی‌اینترنت).\n• «ثبت دستی»: مبلغ، هزینه یا درآمد، دسته (یا دستهٔ تازه)، توضیحات و روز.\n• جست‌وجو در توضیحات و دسته‌ها، و «خروجی CSV» برای اکسل از منوی ⋮.\n• این اطلاعات در پشتیبان و همگام‌سازی ابری هست، ولی به گروه‌ها نمی‌رود و در آمار یادآوری‌ها نمی‌آید.",
                "The 💰 button on Home:\n• Change month with the arrows (Persian or Gregorian months, like your calendar setting).\n• Balance, income and spending for the month, compared with last month.\n• A ring with each category's share of spending (or income) and a daily chart with the average.\n• Entries by day; tap one to change or delete it.\n• The box on top: type “257 thousand taxi” and the filled form opens to confirm (free and offline).\n• Add entry: amount, expense or income, category (or a new one), note and day.\n• Search notes and categories, and Export CSV for Excel from the ⋮ menu.\n• It is in backups and cloud sync, but never goes to groups or the reminder stats."),
            where = t("دکمهٔ 💰 بالای صفحهٔ خانه", "The 💰 button at the top of Home")),
    )),
    Section(t("یادیمو و بازی", "Yadimo and the game"), "🐣", listOf(
        Topic(Icons.Rounded.Face, t("یادیمو، دوست زندهٔ برنامه", "Yadimo, the app's living buddy"),
            t("• گاهی از کنار صفحه سرک می‌کشد و یک حرف کوتاه دربارهٔ روزت می‌زند.\n• سلام صبح: هر روز سر ساعتی که بگویی، صفحه‌ای مثل زنگ با برنامهٔ روز، آب‌وهوا و یک جمله.\n• کمد: رنگ، کلاه، عینک، لباس و وسیله؛ بعضی‌ها با سطح باز می‌شوند و بعضی با توکن.\n• چقدر حرف بزند را خودت تنظیم کن (ساکت تا پرحرف).",
                "• Now and then it peeks in from the side with a short word about your day.\n• Morning hello: every day at the time you pick, an alarm-like page with your day, the weather and a line.\n• Wardrobe: colour, hat, glasses, costume and item; some unlock with levels, some cost tokens.\n• Set how chatty it is (silent to chatty)."),
            where = t("من ← یادیمو و خانه‌اش", "Me → Yadimo and its home")),
        Topic(Icons.Rounded.Home, t("خانهٔ یادیمو", "Yadimo's home"),
            t("اتاق یادیمو: غذا بده (کلوچه توی ظرف می‌افتد)، توپ‌بازی کن، روی سکو شارژش کن، به گل آب بده، روی تخت بخوابانش، نازش کن، یا بلندش کن و جای دیگری بگذار. روی هر وسیله بزنی یادیمو می‌رود سراغش. اگر تنهایش بگذاری خودش هم به فکر خودش است. سیری، انرژی و خوشحالی‌اش با زمان کم می‌شود و با کارهایی که انجام می‌دهی بالا می‌رود.",
                "Yadimo's room: feed it (cookies drop in the bowl), play ball, charge it on the pad, water the plant, put it to bed, pat it, or pick it up and put it down elsewhere. Tap anything and Yadimo goes to it; left alone it looks after itself. Its food, energy and joy go down with time and up with what you get done."),
            where = t("من ← یادیمو و خانه‌اش ← رفتن به خانه", "Me → Yadimo and its home → Visit"), image = R.drawable.help_room),
        Topic(Icons.Rounded.Widgets, t("ویجت خانهٔ یادیمو", "Yadimo's home widget"),
            t("یک ویجت فقط برای تماشا: یادیمو آنجا خودش زندگی می‌کند؛ گل آب می‌دهد، کتاب می‌خواند، با توپ بازی می‌کند، غذا می‌خورد، شب می‌خوابد و با خودش حرف می‌زند. بالایش سیری، انرژی و خوشحالی‌اش دیده می‌شود. با زدن روی ویجت، به خانه‌اش می‌روی. روانی حرکتش را از «یادیمو و خانه‌اش» تنظیم کن.",
                "A watch-only widget: Yadimo lives its own life there; it waters the plant, reads, plays ball, eats, sleeps at night and talks to itself. Its food, energy and joy show at the top. Tap the widget to visit its home. Set how smooth it moves in “Yadimo and its home”."),
            where = t("نگه‌داشتن صفحهٔ اصلی گوشی ← ابزارک‌ها ← یادیمو", "Long-press the home screen → Widgets → Yadimo"), image = R.drawable.help_widget),
        Topic(Icons.Rounded.EmojiEvents, t("سطح، مأموریت و نشان", "Levels, missions and badges"),
            t("• امتیاز: ۱۰ برای هر کار انجام‌شده (۵ اگر دیرتر از دو ساعت)، ۵ برای هر روز فعال، ۵ برای ساختن یادآوری (۱۰ با صدا)، ۲ برای هر یادداشت، ۵۰ برای هر نشان.\n• سطح: با امتیاز بالا می‌رود؛ هر سطح لباس و وسیلهٔ تازه‌ای برای یادیمو باز می‌کند («جایزهٔ سطح‌ها»).\n• مأموریت‌ها: روی هر کدام بزن تا به جای انجامش بروی؛ بعد «دریافت» را بزن. جایزه (امتیاز و گاهی توکن) فقط یک بار داده می‌شود.\n• نشان‌ها: ۵ تا از آن‌ها زیر اسمت دیده می‌شود؛ روی ردیف بزن تا همه را ببینی و روی هر نشان بزن تا بفهمی چطور به دستش می‌آوری.",
                "• Points: 10 per thing done (5 if over two hours late), 5 per active day, 5 per reminder created (10 by voice), 2 per note, 50 per badge.\n• Level: goes up with points; each level unlocks new outfits and items for Yadimo (Level rewards).\n• Missions: tap one to go and do it, then tap Claim. A reward (points, sometimes tokens) is paid once.\n• Badges: five show under your name; tap the row to see all and tap one to learn how to earn it."),
            where = t("برگهٔ «من»", "The Me tab")),
        Topic(Icons.Rounded.MilitaryTech, t("قاب‌های درخشان خریداران", "Shining frames for buyers"),
            t("هر کس توکن خریده باشد، دور عکس پروفایلش یک مدال گرد فلزی می‌گیرد که هرچه بیشتر بخرد، باارزش‌تر می‌شود: برنزی، نقره‌ای (حلقهٔ دوم و یک نگین)، طلایی (دو نگین)، الماسی (سه نگین و درخشش بیشتر). اعضای گروه هم آن را می‌بینند. کنار اسم، مدالِ سطح بازی هم هست.",
                "Anyone who has bought tokens gets a round metal medal round their profile picture that gets finer the more they buy: bronze, silver (a second ring and a stone), gold (two stones), diamond (three stones and a stronger glow). Group members see it too. Next to the name is a medal with the game level."),
            visual = { TierSamples() }),
    )),
    Section(t("حساب و اطلاعات", "Account and data"), "🔐", listOf(
        Topic(Icons.Rounded.AccountCircle, t("پروفایل، اسم و نام کاربری", "Profile, name and username"),
            t("• اسم: روی اسمت بزن تا عوضش کنی؛ یادیمو با همین اسم صدایت می‌کند. اسم‌هایی مثل «ادمین» و «پشتیبانی» ثبت نمی‌شوند.\n• نام کاربری: اگر وارد حساب باشی، یک نام کاربری یکتا داری (مثلاً @sara_k) که دیگران با آن پیدایت می‌کنند و به گروه دعوتت می‌کنند. فقط حروف انگلیسی، عدد و _ ؛ هنگام نوشتن نشان می‌دهد آزاد است یا نه.\n• تنظیمات برنامه از چرخ‌دندهٔ بالای پروفایل باز می‌شود؛ نقطهٔ قرمز یعنی چیزی (مثل اجازهٔ اعلان) نیاز به توجه دارد.",
                "• Name: tap it to change it; Yadimo calls you by it. Names like “admin” and “support” cannot be taken.\n• Username: signed in, you have a unique username (e.g. @sara_k) others find and invite you by. English letters, digits and _ only; it tells you as you type whether it is free.\n• The app's settings open from the gear at the top of Profile; a red dot means something (e.g. notification permission) needs attention."),
            where = t("برگهٔ «من»", "The Me tab")),
        Topic(Icons.Rounded.Toll, t("توکن و حساب", "Tokens and account"),
            t("همهٔ امکانات بدون حساب کار می‌کنند؛ فقط دستیار هوشمند، همگام‌سازی ابری و گروه‌ها حساب می‌خواهند و دستیار توکن هم مصرف می‌کند. با «ورود با بازار» ۱۰ توکن هدیه می‌گیری. هر دستور به دستیار معمولاً کمتر از ۱ توکن است. اول با هدیه امتحان کن، بعد اگر به کارت آمد بسته بخر؛ توکن برای لباس و لوازم یادیمو هم خرج می‌شود.",
                "Everything works without an account; only the smart assistant, cloud sync and groups need one, and the assistant also uses tokens. Sign in with Bazaar for 10 free tokens. A command usually costs under 1 token. Try the gift first, then buy a pack if it helps; tokens also pay for Yadimo's outfits and items."),
            where = t("⚙️ تنظیمات ← حساب کاربری", "⚙️ Settings → Account")),
        Topic(Icons.Rounded.CloudSync, t("پشتیبان‌گیری و همگام‌سازی ابری", "Backup and cloud sync"),
            t("یادآوری‌ها و یادداشت‌ها روی همین گوشی‌اند. دو راه برای اینکه با عوض شدن گوشی از دست نروند:\n• همگام‌سازی ابری (وارد حساب باش و روشنش کن): یک نسخهٔ رمزنگاری‌شده روی سرور یادیمو نگه داشته می‌شود. روی گوشی جدید فقط با همان حساب وارد شو و آن را روشن کن تا همه‌چیز برگردد؛ روی دو گوشی هم هماهنگ می‌ماند. هر وقت خواستی «پاک کردن نسخهٔ ابری» را بزن.\n• فایل پشتیبان: «گرفتن نسخه» و «بازیابی». یادیمو بعد از هر تغییر هم یک پشتیبان خودکار در پوشهٔ Download/Yadar می‌گذارد که با حذف برنامه هم می‌ماند.\nنسخه‌های جدید را روی همین نصب کن تا اطلاعات بماند.",
                "Reminders and notes live on this phone. Two ways to keep them across phones:\n• Cloud sync (sign in and turn it on): an encrypted copy is kept on the Yadimo server. On a new phone sign in to the same account and turn it on to get everything back; two phones stay in step. Tap Delete cloud copy any time.\n• Backup file: Export and Restore. Yadimo also saves an automatic backup in Download/Yadar after every change, which survives uninstalling.\nInstall new versions over this one to keep your data."),
            where = t("⚙️ تنظیمات ← پشتیبان‌گیری", "⚙️ Settings → Backup")),
        Topic(Icons.Rounded.Inventory2, t("پک یادآوری", "Reminder packs"),
            t("چند یادآوری (مثلاً تولدهای خانواده) را به‌صورت «پک» برای دیگران بفرست تا با یک لمس به یادیمو خودشان اضافه کنند.",
                "Send reminders (e.g. family birthdays) as a pack others can add with one tap."),
            where = t("⚙️ تنظیمات ← اشتراک‌گذاری یادآوری‌ها", "⚙️ Settings → Share reminders")),
    )),
    Section(t("گروه‌ها", "Groups"), "👥", listOf(
        Topic(Icons.Rounded.Groups, t("یادآوری مشترک با خانواده و دوستان", "Shared reminders with family and friends"),
            t("• روشن کردن: «⚙️ تنظیمات ← گروه‌ها». بعد بالای خانه دکمهٔ 👥 می‌آید. (باید وارد حساب باشی و نام کاربری داشته باشی.)\n• ساختن گروه: اسم بده و انتخاب کن چه کسی یادآوری بسازد و عضو اضافه کند: فقط سازنده، یا همه.\n• دعوت: «+ افزودن عضو» و نام کاربری او. دعوت‌شده اعلان می‌گیرد و در صفحهٔ گروه‌ها «قبول» یا «رد» می‌زند.\n• یادآوری مشترک: برای همه یا فقط یک نفر (آن‌وقت فقط گوشی همان یک نفر زنگ می‌زند). «یک نفر کافیه» (مثل پرداخت قبض) یا «همه باید انجام بدن» (مثل دارو)؛ زیرش نوشته می‌شود چه کسانی انجام داده‌اند. اگر «به بقیه خبر بده» روشن باشد، وقتی کسی انجامش داد اعلان می‌آید.\n• پروفایل اعضا: روی اسم هر عضو بزن تا یادیمو، سطح، نشان‌ها و قابش را ببینی.\n• خروج: از منوی ⋮ بالای گروه. اگر سازنده برود، گروه به قدیمی‌ترین عضو می‌رسد. سازنده می‌تواند عضوی را حذف کند (نگه داشتن اسمش) یا گروه را پاک کند.\n• هر گروه تا ۲۰ نفر و هر نفر تا ۵ گروه.\n• حریم: یادآوری‌های گروه رمزنگاری‌شده روی سرور نگه داشته می‌شوند تا به همه برسند و بعد از ۳۰ روز از پایان کار پاک می‌شوند. کارهای گروه در آمار و امتیاز تو حساب نمی‌شوند و یادآوری‌های شخصی‌ات جدا می‌مانند.\n• به‌روز شدن: وقتی برنامه باز است چند ثانیه‌ای، در پس‌زمینه تا حدود ۱۵ دقیقه؛ دکمهٔ 🔄 همان لحظه به‌روز می‌کند.",
                "• Turn on: ⚙️ Settings → Groups. Then a 👥 button shows at the top of Home. (You need to be signed in with a username.)\n• Make a group: give it a name and choose who may add reminders and invite: only the owner, or everyone.\n• Invite: “+ Add” and their username. They get a notification and tap Accept or Decline on the Groups page.\n• A shared reminder: for everyone or just one person (then only their phone rings). “One is enough” (like paying a bill) or “Everyone does it” (like pills); it shows who did it. With “Tell the others” on, a notification arrives when someone does it.\n• Member profiles: tap a member's name to see their Yadimo, level, badges and frame.\n• Leave: the ⋮ menu on top of the group. If the owner leaves, the longest-standing member takes over. The owner can remove a member (long-press the name) or delete the group.\n• Up to 20 people per group and 5 groups each.\n• Privacy: group reminders are kept encrypted on the server so they reach everyone, and are deleted 30 days after they finish. Group things do not count in your stats or points, and your own reminders stay separate.\n• Updates: a few seconds while the app is open, up to about 15 minutes in the background; the 🔄 button updates at once."),
            where = t("⚙️ تنظیمات ← گروه‌ها", "⚙️ Settings → Groups")),
    )),
    Section(t("تنظیمات و ویجت‌ها", "Settings and widgets"), "⚙️", listOf(
        Topic(Icons.Rounded.HealthAndSafety, t("سلامت اعلان‌ها (مهم)", "Notification health (important)"),
            t("برای اینکه یادآوری‌ها سر وقت برسند: اجازهٔ اعلان، آلارم دقیق، زنگ تمام‌صفحه و برداشتن محدودیت باتری را سبز کن. در گوشی‌های شیائومی، سامسونگ و هواوی «اجرای خودکار» برنامه را هم روشن کن. با «اعلان آزمایشی» امتحانش کن. اگر یادآوری نیامد، اول اینجا را ببین.",
                "So reminders arrive on time: make notification permission, exact alarms, full-screen alarms and battery unrestricted all green. On Xiaomi, Samsung and Huawei also turn on the app's Autostart. Try it with the test notification. If a reminder did not arrive, look here first."),
            where = t("⚙️ تنظیمات ← سلامت اعلان‌ها", "⚙️ Settings → Notification health")),
        Topic(Icons.Rounded.Palette, t("ظاهر، زبان و پیش‌فرض‌ها", "Look, language and defaults"),
            t("• زبان فارسی یا انگلیسی، تقویم شمسی یا میلادی، حالت روشن یا تیره و چند تم رنگی.\n• صدا و لرزش یادآوری و زنگ (قابل پیش‌شنود).\n• پیش‌فرض‌ها: مدت تعویق، اعلان یا زنگ، یادآوری زودتر، مدت زنگ.\n• «حالت حداکثر دقت»: مثل ساعت زنگ‌دار زمان‌بندی می‌کند تا سیستم عقبش نیندازد.\n• دسته‌بندی‌ها: دستهٔ خودت را بساز.",
                "• Persian or English, Persian or Gregorian calendar, light or dark and several colour themes.\n• Reminder and alarm sound and vibration (with preview).\n• Defaults: snooze length, notification or alarm, advance notice, ring time.\n• Maximum reliability: schedules like an alarm clock so the system never delays it.\n• Categories: make your own."),
            where = t("⚙️ تنظیمات", "⚙️ Settings")),
        Topic(Icons.Rounded.Widgets, t("ویجت‌ها", "Widgets"),
            t("روی صفحهٔ اصلی گوشی انگشت را نگه دار ← ابزارک‌ها ← یادیمو. ثبت سریع، دستیار صوتی، امروز، هفته، پیش رو، نزدیک‌ترین یادآوری، یک یادداشت دلخواه و خانهٔ یادیمو را می‌توانی بگذاری. ویجت‌ها با زبان برنامه راست‌به‌چپ یا چپ‌به‌راست می‌شوند.",
                "Long-press the home screen → Widgets → Yadimo: quick add, voice assistant, today, week, coming up, next reminder, any note and Yadimo's home. Widgets follow the app's language direction.")),
        Topic(Icons.Rounded.Insights, t("آمار", "Stats"),
            t("در «آمار» می‌بینی چقدر از کارهایت را انجام داده‌ای، کدام دسته‌ها خوب پیش می‌روند و کدام کارها بیشتر جا می‌مانند، در بازه‌های هفته، ماه و کل. اگر یادآوری‌ای را حذف کنی، «انجام نشد»هایش هم از آمار پاک می‌شود؛ ولی کارهایی که انجام داده‌ای می‌مانند. کارهای گروه در آمار نمی‌آیند.",
                "Stats show how much you got done, which categories go well and what tends to slip, over a week, a month or all time. Deleting a reminder also removes its missed entries; what you did stays counted. Group things are not in your stats."),
            where = t("من ← آمار", "Me → Stats")),
    )),
    Section(t("اگر مشکلی بود", "If something is wrong"), "🛠", listOf(
        Topic(Icons.Rounded.Lightbulb, t("پرسش‌های پرتکرار", "Common questions"),
            t("• اعلان نمی‌آید: «⚙️ تنظیمات ← سلامت اعلان‌ها» را سبز کن و در شیائومی/سامسونگ «اجرای خودکار» را روشن کن.\n• گوشی عوض کردم: وارد همان حساب شو و «همگام‌سازی ابری» را روشن کن؛ یا از «بازیابی» فایل پشتیبان را برگردان.\n• دستیار می‌گوید توکن ندارم: از کارت توکن در تنظیمات بسته بخر، یا از مأموریت‌ها توکن هدیه بگیر.\n• نام کاربری را نمی‌پذیرد: فقط حروف انگلیسی، عدد و _ ؛ ۳ تا ۲۰ حرف؛ و کسی دیگر آن را نگرفته باشد.\n• گروه به‌روز نمی‌شود: دکمهٔ 🔄 را بزن و مطمئن شو اینترنت داری و وارد حسابی.\n• دخل و خرج: دکمهٔ 💰 را نمی‌بینی؟ «⚙️ تنظیمات ← دخل و خرج» را روشن کن. مبلغ را اشتباه شنید؟ روی کارت «اصلاح» را بزن یا بعد از ثبت «برگرداندن».\n• ویجت یادیمو کند است: در «یادیمو و خانه‌اش» روانی را «کم» یا «معمولی» کن.\n• نسخه‌های جدید را روی همین نصب کن تا اطلاعات نماند.",
                "• No notification: make ⚙️ Settings → Notification health green and turn on Autostart on Xiaomi/Samsung.\n• New phone: sign in to the same account and turn on Cloud sync, or Restore a backup file.\n• The assistant says no tokens: buy a pack on the token card in Settings, or earn some from missions.\n• The username is refused: English letters, digits and _ only, 3–20 characters, and not taken by someone else.\n• A group does not update: tap 🔄 and check you are online and signed in.\n• Money: no 💰 button? Turn on ⚙️ Settings → Money. Misheard amount? Tap Edit on the card, or Undo after it saves.\n• The Yadimo widget is slow: set smoothness to Low or Normal in “Yadimo and its home”.\n• Install new versions over this one to keep your data.")),
    )),
)

/** Everything Yadimo can do, in sections you open one at a time, with pictures and sentences to try. Opened from Settings. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    val all = remember { sections() }
    var open by rememberSaveable { mutableStateOf("0.0") }
    // Edge to edge, so the insets below are measured once and the last card is never hidden behind the nav bar.
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("بستن", "Close")) }
                    Text(t("راهنمای یادیمو", "Yadimo guide"), style = MaterialTheme.typography.titleLarge)
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 64.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text(t("روی هر عنوان بزن تا باز شود. هر بخش می‌گوید چیست، کجاست و چطور کار می‌کند.", "Tap a title to open it. Each part says what it is, where to find it and how it works."),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    all.forEachIndexed { si, section ->
                        item { Text("${section.emoji}  ${section.title}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
                        section.topics.forEachIndexed { ti, topic ->
                            val id = "$si.$ti"
                            item(key = id) { TopicCard(topic, open == id) { open = if (open == id) "" else id } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicCard(topic: Topic, expanded: Boolean, onToggle: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(topic.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(topic.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.rotate(if (expanded) 180f else 0f))
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (topic.where.isNotEmpty()) Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Flag, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
                            Spacer(Modifier.width(6.dp))
                            Text(topic.where, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                    }
                    topic.image?.let { res ->
                        Image(painterResource(res), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth)
                    }
                    topic.visual?.invoke()
                    if (topic.text.isNotEmpty()) Text(topic.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (topic.examples.isNotEmpty()) {
                        Text(t("امتحان کن:", "Try:"), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            topic.examples.forEach { example ->
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.FormatQuote, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                        Spacer(Modifier.width(6.dp))
                                        Text(example, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
