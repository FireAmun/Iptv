package com.fireamun.iptv.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/**
 * The language the app is in: the one chosen in Settings, or else Windows' own (Arabic when Windows is in Arabic,
 * otherwise English), as Android does. Reading it in a composable redraws that composable when the language changes.
 */
object AppLanguage {
    private var settings by mutableStateOf<DesktopSettings?>(null)

    val arabic: Boolean get() = settings?.choices?.arabic ?: (Locale.getDefault(Locale.Category.DISPLAY).language == ARABIC)

    /** For the names of languages. */
    val locale: Locale get() = if (arabic) Locale.forLanguageTag(ARABIC) else Locale.ENGLISH

    /** For dates: as Windows writes them, unless that is in Arabic while the app is in English. */
    val dates: Locale get() = if (arabic) locale else Locale.getDefault().takeUnless { it.language == ARABIC } ?: locale

    /** The app's window follows the language chosen in [chosen] for as long as it shows. */
    @Composable
    fun Follow(chosen: DesktopSettings) {
        remember(chosen) { settings = chosen }
        DisposableEffect(chosen) { onDispose { if (settings === chosen) settings = null } }
    }

    private const val ARABIC = "ar"
}

/** One text of the app in both languages. `phrase()` gives it in the app's language. */
class Phrase(internal val english: String, internal val arabic: String) {
    operator fun invoke(): String = if (AppLanguage.arabic) arabic else english

    /** With each `%s` filled in, in order (or `%1$s`, `%2$s` where the order differs). */
    operator fun invoke(vararg values: Any): String = with(*values)()

    fun with(vararg values: Any) = Phrase(english.format(Locale.ROOT, *values), arabic.format(Locale.ROOT, *values.map { if (it is String) isolate(it) else it }.toTypedArray()))
}

/** A text with a number in it, by the plural rules of both languages. `%s` is the number. */
class Counted(private val one: String, private val other: String, private val arabicZero: String, private val arabicOne: String, private val arabicTwo: String, private val arabicFew: String,
    private val arabicMany: String, private val arabicOther: String) {
    operator fun invoke(count: Int): String {
        val text = if (!AppLanguage.arabic) { if (count == 1) one else other } else when {
            count == 0 -> arabicZero
            count == 1 -> arabicOne
            count == 2 -> arabicTwo
            count % 100 in 3..10 -> arabicFew
            count % 100 in 11..99 -> arabicMany
            else -> arabicOther
        }
        return text.format(Locale.ROOT, count)
    }
}

/** Keeps [text] in its own reading order inside Arabic: without this, "News One!" would show as "!News One". */
private fun isolate(text: String) = "\u2068$text\u2069"

/** A name from a playlist (a channel, film, category or the playlist itself), ready to show in the app's language. */
fun named(text: String): String = if (AppLanguage.arabic && text.isNotEmpty()) isolate(text) else text

/** Parts that run from left to right in every language: times, seek bars and the player's buttons. */
@Composable
fun LeftToRight(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)

/** The app's own reading direction, also for a menu opened from a [LeftToRight] part. */
@Composable
fun AppDirection(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides if (AppLanguage.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr, content = content)

/**
 * Everything the Windows app says. The Arabic is the Android app's (its values-ar files) wherever Android says the same
 * thing; addresses in Arabic sentences are isolated so they keep their order.
 */
object Words {
    // Pages
    val live = Phrase("Live TV", "البث المباشر")
    val movies = Phrase("Movies", "الأفلام")
    val series = Phrase("Series", "المسلسلات")
    val favourites = Phrase("Favourites", "المفضلة")
    val settings = Phrase("Settings", "الإعدادات")
    val search = Phrase("Search", "البحث")
    val liveCaption = Phrase("Your channels. Ready when you are.", "قنواتك جاهزة للمشاهدة.")
    val moviesCaption = Phrase("Make tonight a movie night.", "ليلتك مع فيلم جديد.")
    val seriesCaption = Phrase("Find your next story.", "اكتشف حكايتك القادمة.")
    val favouritesCaption = Phrase("Everything you saved, in one place.", "كل ما حفظته في مكان واحد.")
    val settingsCaption = Phrase("Make it yours.", "اجعل التجربة مناسبة لك.")
    val searchCaption = Phrase("Find channels, movies and series.", "ابحث عن القنوات والأفلام والمسلسلات.")

    // Buttons used in many places
    val back = Phrase("Back", "رجوع")
    val cancel = Phrase("Cancel", "إلغاء")
    val close = Phrase("Close", "إغلاق")
    val done = Phrase("Done", "تم")
    val save = Phrase("Save", "حفظ")
    val play = Phrase("Play", "تشغيل")
    val tryAgain = Phrase("Try again", "إعادة المحاولة")

    // Library
    val welcomeTo = Phrase("Welcome to", "مرحبًا بك في")
    val allCategories = Phrase("All categories", "كل التصنيفات")
    val everything = Phrase("Everything", "الكل")
    val browseCategories = Phrase("Browse all categories", "تصفح كل التصنيفات")
    val findCategory = Phrase("Find a category", "ابحث عن تصنيف")
    val noCategories = Phrase("No matching categories", "لا توجد تصنيفات مطابقة")
    val searchLibrary = Phrase("Search your library", "ابحث في مكتبتك")
    val addFavourite = Phrase("Add to favourites", "إضافة إلى المفضلة")
    val removeFavourite = Phrase("Remove from favourites", "إزالة من المفضلة")
    val rating = Phrase("Rating %s out of 10", "التقييم %s من 10")
    val continueWatching = Phrase("Continue Watching", "متابعة المشاهدة")
    val rowEarlier = Phrase("Earlier in the row", "السابق في الصف")
    val rowFurther = Phrase("Further in the row", "التالي في الصف")
    val viewEpisodes = Phrase("View episodes", "عرض الحلقات")
    val episodes = Phrase("Episodes", "الحلقات")
    val season = Phrase("Season %s", "الموسم %s")
    val seasonShort = Phrase("S%s", "الموسم %s")
    val episodeShort = Phrase("E%s", "الحلقة %s")
    val continueEpisode = Phrase("Continue %s from %s", "متابعة %s من %s")
    val watched = Phrase("Watched", "تمت المشاهدة")
    val stoppedAt = Phrase("Stopped at %s", "توقفت عند %s")
    val recentlyWatched = Phrase("Recently watched", "شوهد مؤخرًا")
    val newestFirst = Phrase("Newest first.", "الأحدث أولًا.")
    val clearRecent = Phrase("Clear recently watched", "مسح ما شوهد مؤخرًا")
    val nothingWatched = Phrase("Nothing watched yet", "لم تشاهد شيئًا بعد")
    val nothingWatchedBody = Phrase("What you watch from this playlist shows here, newest first.", "يظهر هنا ما تشاهده من هذه القائمة، الأحدث أولًا.")
    val noFavourites = Phrase("Save something you love", "احفظ ما تحب مشاهدته")
    val noFavouritesBody = Phrase("Use the heart on a channel, movie or series to find it here.", "استخدم القلب بجوار القناة أو الفيلم أو المسلسل لتجده هنا.")
    val nothingHere = Phrase("Nothing here yet", "لا توجد نتائج هنا")
    val tryAnotherSearch = Phrase("Try another search.", "جرّب بحثًا آخر.")
    val nothingHereBody = Phrase("Try another category or search. Add or refresh a playlist in Settings.", "جرّب تصنيفًا أو بحثًا آخر. يمكنك إضافة قائمة أو تحديثها من الإعدادات.")
    val allHidden = Phrase("Everything here is hidden", "كل ما هنا مخفي")
    val allHiddenBody = Phrase("You hid the categories of this page. Bring them back in Settings, under Display.", "أخفيت تصنيفات هذه الصفحة. يمكنك إظهارها من الإعدادات، ضمن العرض.")
    val startOver = Phrase("Start over", "البدء من جديد")
    val continueAt = Phrase("Continue at %s", "متابعة من %s")
    val youStoppedAt = Phrase("You stopped watching at %s.", "توقفت عن المشاهدة عند %s.")

    // Adding a playlist
    val welcomeTitle = Phrase("Your library, your screen", "مكتبتك على شاشتك")
    val welcomeBody = Phrase("Bring your own compatible sources. This player does not provide channels or content subscriptions.", "أضف مصادرك المتوافقة. لا يوفّر هذا المشغّل قنوات أو اشتراكات محتوى.")
    val addPlaylist = Phrase("Add a playlist", "إضافة قائمة تشغيل")
    val serverLogin = Phrase("Server login", "تسجيل الدخول إلى الخادم")
    val webAddress = Phrase("M3U web address", "رابط M3U")
    val open = Phrase("Open", "فتح")
    val chooseFile = Phrase("Choose file", "اختيار ملف")
    val choosePlaylist = Phrase("Choose a playlist", "اختيار قائمة تشغيل")
    val httpTyping = Phrase("This address starts with http://, so it is not encrypted. People on your network, or along the way to your provider, could see your provider login and what you watch. Use https:// if your provider offers it.",
        "يبدأ هذا العنوان بـ \u2068http://\u2069، لذا فهو غير مشفّر. قد يرى من على شبكتك، أو في الطريق إلى مزوّدك، بيانات دخولك إلى المزوّد وما تشاهده. استخدم \u2068https://\u2069 إن كان مزوّدك يوفّره.")
    val httpSource = Phrase("Not encrypted (http://): your provider login and what you watch can be seen on the network.",
        "غير مشفّر (\u2068http://\u2069): يمكن رؤية بيانات دخولك إلى المزوّد وما تشاهده على الشبكة.")
    val loginIntro = Phrase("Use your Xtream-compatible provider details. Your playlist is saved on this computer.", "أدخل بيانات مزوّد الخدمة المتوافق مع Xtream. تُحفظ قائمتك على هذا الكمبيوتر.")
    val editLoginIntro = Phrase("Change what your provider gave you. The playlist keeps its favourites and recently watched.", "غيّر البيانات التي أعطاك إياها مزوّدك. تحتفظ القائمة بالمفضلة وما شوهد مؤخرًا.")
    val playlistName = Phrase("Playlist name", "اسم قائمة التشغيل")
    val serverAddress = Phrase("Server address", "رابط الخادم")
    val userName = Phrase("User name", "اسم المستخدم")
    val password = Phrase("Password", "كلمة المرور")
    val connect = Phrase("Connect", "اتصال")
    val loginRefused = Phrase("Check the server address (it starts with http:// or https://), user name and password.", "تحقق من رابط الخادم (يبدأ بـ \u2068http://\u2069 أو \u2068https://\u2069) واسم المستخدم وكلمة المرور.")

    // Saved playlists
    val yourLibrary = Phrase("Your library", "مكتبتك")
    val entries = Counted("%s entry", "%s entries", "لا توجد عناصر", "عنصر واحد", "عنصران", "%s عناصر", "%s عنصرًا", "%s عنصر")
    val active = Phrase("Active", "نشطة")
    val moreFor = Phrase("More for %s", "المزيد عن %s")
    val readAgain = Phrase("Read the file again", "قراءة الملف مجددًا")
    val refresh = Phrase("Refresh", "تحديث")
    val rename = Phrase("Rename", "إعادة تسمية")
    val renamePlaylist = Phrase("Rename playlist", "إعادة تسمية القائمة")
    val editLogin = Phrase("Edit login", "تعديل بيانات الدخول")
    val remove = Phrase("Remove", "إزالة")
    val removeNamed = Phrase("Remove %s?", "إزالة %s؟")
    val removeBody = Phrase("Its saved channels, login, favourites and playback positions are deleted from this computer. The playlist itself, at your provider or in its file, is not changed.",
        "تُحذف قنواتها المحفوظة وبيانات دخولها والمفضلة ومواضع المشاهدة من هذا الكمبيوتر. لا تتغيّر القائمة نفسها لدى مزوّدك أو في ملفها.")
    val clearSaved = Phrase("Clear saved playlists", "مسح القوائم المحفوظة")
    val clearSavedTitle = Phrase("Clear saved playlists?", "مسح القوائم المحفوظة؟")
    val clearSavedBody = Phrase("Every playlist saved on this computer is deleted, so the app can save again. Your playlists at your provider or in their files are not changed; open them again afterwards.",
        "تُحذف كل القوائم المحفوظة على هذا الكمبيوتر ليتمكّن التطبيق من الحفظ مجددًا. لا تتغيّر قوائمك لدى مزوّدك أو في ملفاتها؛ افتحها مرة أخرى بعد ذلك.")
    val clear = Phrase("Clear", "مسح")
    val playlist = Phrase("Playlist", "قائمة تشغيل")

    // What went wrong
    val marksUnread = Phrase("The favourites, recently watched channels and hidden categories of this playlist could not be read. New ones are saved from now on.", "تعذّرت قراءة المفضلة وما شوهد مؤخرًا والتصنيفات المخفية في هذه القائمة. سيُحفظ الجديد منها من الآن.")
    val marksUnsaved = Phrase("Favourites, recently watched and hidden categories could not be saved on this computer.", "تعذّر حفظ المفضلة وما شوهد مؤخرًا والتصنيفات المخفية على هذا الكمبيوتر.")
    val loginInUse = Phrase("Another saved playlist already uses this server and user name.", "تستخدم قائمة محفوظة أخرى هذا الخادم واسم المستخدم.")
    val openFailed = Phrase("The playlist could not be opened.", "تعذّر فتح قائمة التشغيل.")
    val openedUnsaved = Phrase("The playlist opened, but it could not be saved on this computer.", "فُتحت القائمة، لكن تعذّر حفظها على هذا الكمبيوتر.")
    val noEpisodes = Phrase("This series has no episodes to play.", "لا توجد في هذا المسلسل حلقات للتشغيل.")
    val episodesFailed = Phrase("The episodes could not be loaded.", "تعذّر تحميل الحلقات.")
    val invalidAddress = Phrase("Enter a playlist web address or choose a playlist file.", "أدخل رابط قائمة تشغيل أو اختر ملف قائمة.")
    val networkFailed = Phrase("The playlist could not be reached. Check the address and your connection.", "تعذّر الوصول إلى القائمة. تحقّق من الرابط والاتصال.")
    val httpRefused = Phrase("The server refused the playlist request.", "رفض الخادم طلب القائمة.")
    val readFailed = Phrase("The file could not be read.", "تعذّرت قراءة الملف.")
    val noChannels = Phrase("The playlist has no channels.", "لا توجد قنوات في القائمة.")
    val tooLarge = Phrase("The playlist is too large.", "القائمة كبيرة جدًا.")
    val loginFailed = Phrase("The server did not accept the login.", "لم يقبل الخادم بيانات الدخول.")
    val accountExpired = Phrase("The server account has expired.", "انتهت صلاحية حساب الخادم.")
    val accountDisabled = Phrase("The server account is disabled.", "حساب الخادم موقوف.")
    val storageFailed = Phrase("Saved playlists could not be read or written on this computer.", "تعذّرت قراءة القوائم المحفوظة أو كتابتها على هذا الكمبيوتر.")
    val invalidName = Phrase("Enter a name of up to 128 characters.", "أدخل اسمًا لا يزيد على 128 حرفًا.")
    val notPlaylist = Phrase("This is not a playlist the app can read.", "هذه ليست قائمة يستطيع التطبيق قراءتها.")

    // Subscription
    val subscription = Phrase("Subscription", "الاشتراك")
    val checkingShort = Phrase("Checking…", "جارٍ التحقق…")
    val checkSubscription = Phrase("Check subscription", "تحقّق من الاشتراك")
    val checkAgain = Phrase("Check again", "تحقّق مرة أخرى")
    val checking = Phrase("Checking with your provider…", "جارٍ التحقق مع مزوّدك…")
    val providerRefused = Phrase("Your provider refused this login.", "رفض مزوّدك بيانات الدخول هذه.")
    val providerFailed = Phrase("Couldn't reach your provider to check the subscription.", "تعذّر الوصول إلى مزوّدك للتحقق من الاشتراك.")
    val notChecked = Phrase("Press Check to ask your provider. The app only asks when you do.", "اضغط تحقّق لسؤال مزوّدك. لا يسأل التطبيق إلا عندما تفعل ذلك.")
    val accountActive = Phrase("Active", "فعّال")
    val accountTrial = Phrase("Active (trial)", "فعّال (تجريبي)")
    val expired = Phrase("Expired", "منتهٍ")
    val disabledByProvider = Phrase("Disabled by your provider", "أوقفه مزوّدك")
    val noExpiry = Phrase("No expiry date", "لا يوجد تاريخ انتهاء")
    val endedOn = Phrase("Ended %s", "انتهى في %s")
    val expiresOn = Phrase("Expires %s · %s", "ينتهي في %s · %s")
    val daysLeft = Counted("%s day left", "%s days left", "لم يتبقَّ أي يوم", "يتبقّى يوم واحد", "يتبقّى يومان", "يتبقّى %s أيام", "يتبقّى %s يومًا", "يتبقّى %s يوم")
    val connectionsOf = Phrase("Connections in use: %s of %s", "الاتصالات المستخدمة: %s من %s")
    val connections = Phrase("Connections in use: %s", "الاتصالات المستخدمة: %s")

    // Settings: display
    val language = Phrase("Language", "اللغة")
    val appearance = Phrase("Appearance", "المظهر")
    val lightMode = Phrase("Light mode", "الوضع الفاتح")
    val darkMode = Phrase("Dark mode", "الوضع الداكن")
    val display = Phrase("Display", "العرض")
    val textSize = Phrase("Text size", "حجم النص")
    val small = Phrase("Small", "صغير")
    val normal = Phrase("Normal", "عادي")
    val large = Phrase("Large", "كبير")
    val extraLarge = Phrase("Extra large", "كبير جدًا")
    val highlight = Phrase("Highlight colour", "لون التمييز")
    val saffron = Phrase("Saffron", "زعفراني")
    val teal = Phrase("Teal", "فيروزي")
    val coral = Phrase("Coral", "مرجاني")
    val violet = Phrase("Violet", "بنفسجي")
    val sky = Phrase("Sky", "سماوي")
    val openOn = Phrase("Open on", "الفتح على")
    val openOnDetail = Phrase("A playlist without that page opens on its first one.", "القائمة التي تخلو من هذه الصفحة تُفتح على أول صفحة فيها.")
    val liveChannels = Phrase("Live channels", "القنوات المباشرة")
    val grid = Phrase("Grid", "شبكة")
    val list = Phrase("List", "قائمة")
    val channelLogos = Phrase("Channel logos", "شعارات القنوات")
    val show = Phrase("Show", "إظهار")
    val hide = Phrase("Hide", "إخفاء")
    val categoryOrder = Phrase("Category order", "ترتيب التصنيفات")
    val aToZ = Phrase("A to Z", "أبجدي")
    val playlistOrder = Phrase("Playlist order", "ترتيب القائمة")
    val hiddenCategories = Phrase("Hidden categories", "التصنيفات المخفية")
    val hiddenCategoriesDetail = Phrase("Hidden categories leave the open playlist's lists, search and favourites. They are not a lock: anyone can bring them back here.",
        "لا تظهر التصنيفات المخفية في صفحات القائمة المفتوحة ولا في بحثها ولا في مفضلتها. هذا ليس قفلًا: يمكن لأي شخص إظهارها من هنا.")
    val hiddenCount = Phrase("%s · %s hidden", "%s · %s مخفية")
    val hiddenNoPlaylist = Phrase("Open a playlist to choose categories to hide.", "افتح قائمة تشغيل لاختيار التصنيفات المخفية.")
    val categoriesToHide = Phrase("Categories to hide", "اختر التصنيفات لإخفائها")

    // Settings: player
    val player = Phrase("Player", "المشغّل")
    val picture = Phrase("Picture", "الصورة")
    val fit = Phrase("Fit", "ملاءمة")
    val fill = Phrase("Fill", "ملء")
    val stretch = Phrase("Stretch", "تمديد")
    val fitDetail = Phrase("The whole picture, with black bars when shapes differ.", "الصورة كاملة، مع أشرطة سوداء إذا اختلف الشكل.")
    val fillDetail = Phrase("Fills the player and crops the edges.", "تملأ المشغّل وتقصّ الأطراف.")
    val stretchDetail = Phrase("Fills the player and may distort the picture.", "تملأ المشغّل وقد تبدو ممدّدة.")
    val whenEpisodeEnds = Phrase("When an episode ends", "عند انتهاء الحلقة")
    val playNextOne = Phrase("Play the next one", "تشغيل التالية")
    val stop = Phrase("Stop", "التوقف")
    val languages = Phrase("Languages", "اللغات")
    val languagesDetail = Phrase("The player remembers the audio and subtitle languages you pick and uses them for the next videos.", "يتذكّر المشغّل لغتي الصوت والترجمة اللتين تختارهما ويستخدمهما في الفيديوهات التالية.")
    val audioIs = Phrase("Audio: %s", "الصوت: %s")
    val subtitlesAre = Phrase("Subtitles: %s", "الترجمة: %s")
    val off = Phrase("Off", "إيقاف")
    val automatic = Phrase("Automatic", "تلقائي")
    val forgetLanguages = Phrase("Forget languages", "نسيان اللغات")
    val subtitleLook = Phrase("Subtitle look", "شكل الترجمة")
    val standard = Phrase("Standard", "قياسي")
    val custom = Phrase("Custom", "شكل من اختياري")
    val size = Phrase("Size", "الحجم")
    val colour = Phrase("Colour", "اللون")
    val white = Phrase("White", "أبيض")
    val yellow = Phrase("Yellow", "أصفر")
    val background = Phrase("Background", "الخلفية")
    val none = Phrase("None", "بدون")
    val outline = Phrase("Outline", "إطار حول الحروف")
    val box = Phrase("Box", "مربع داكن")
    val position = Phrase("Position", "الموضع")
    val raised = Phrase("Raised", "أعلى قليلًا")
    val subtitleDetail = Phrase("A new look restarts the video that is playing, from the same place. It applies to text subtitles; picture-based subtitles are shown as they come.",
        "يعيد الشكل الجديد تشغيل الفيديو الحالي من الموضع نفسه. ينطبق على الترجمة النصية فقط؛ أما الترجمة المصوّرة فتظهر كما هي.")
    val subtitleSample = Phrase("Subtitles will look like this.", "ستظهر الترجمة هكذا.")

    // Settings: keyboard and about
    val keyboard = Phrase("Keyboard", "لوحة المفاتيح")
    val keyPause = Phrase("Pause or play", "إيقاف مؤقت أو تشغيل")
    val keySeek = Phrase("Back or forward 10 seconds", "رجوع أو تقديم 10 ثوانٍ")
    val keyVolume = Phrase("Volume up or down", "رفع الصوت أو خفضه")
    val keyMute = Phrase("Mute or unmute", "كتم الصوت أو إعادته")
    val keySmallPlayer = Phrase("Small player that stays in front", "مشغّل مصغّر يبقى في المقدمة")
    val keyLeave = Phrase("Leave full screen or the small player", "الخروج من ملء الشاشة أو من المشغّل المصغّر")
    val keyboardDetail = Phrase("They work while a video shows.", "تعمل أثناء عرض الفيديو.")
    val about = Phrase("Legal & About", "القانونية وحول التطبيق")
    val aboutBody = Phrase("Amar Iptv for Windows (preview). It is free and does not provide channels; it plays the playlists you add.", "تطبيق Amar Iptv لنظام Windows (نسخة تجريبية). التطبيق مجاني ولا يقدّم قنوات، بل يشغّل القوائم التي تضيفها.")
    val terms = Phrase("Terms of Use", "شروط الاستخدام")
    val privacy = Phrase("Privacy Policy", "سياسة الخصوصية")
    val notices = Phrase("Open-source notices", "تراخيص البرمجيات مفتوحة المصدر")
    val support = Phrase("Support: %s", "الدعم: %s")
    val version = Phrase("Version %s", "الإصدار %s")
    val madeWith = Phrase("Made with", "مكوّنات التطبيق")
    val licenceTexts = Phrase("Licence texts and VLC's source code", "نصوص التراخيص والشيفرة المصدرية لبرنامج VLC")

    // The Terms on the first start
    val beforeYouStart = Phrase("Before you start", "قبل أن تبدأ")
    val gatePlayerOnly = Phrase("Amar Iptv is a player only. It does not provide channels, films or any other content.", "تطبيق Amar Iptv مشغّل فقط، ولا يقدّم قنوات أو أفلامًا أو أي محتوى آخر.")
    val gateAuthorized = Phrase("Add only playlists and logins that you own or have permission to use.", "أضف فقط قوائم التشغيل وبيانات الدخول التي تملكها أو المسموح لك باستخدامها.")
    val gatePrivate = Phrase("Your playlists and logins stay encrypted on this computer, and the app collects no usage statistics.", "تبقى قوائمك وبيانات دخولك مشفّرة على هذا الكمبيوتر، ولا يجمع التطبيق أي إحصاءات استخدام.")
    val gateAgree = Phrase("I agree to the Terms of Use and have read the Privacy Policy", "أوافق على شروط الاستخدام وقد قرأت سياسة الخصوصية")
    val agreeAndContinue = Phrase("Agree and continue", "موافقة ومتابعة")
    val decline = Phrase("Decline", "رفض")
    val gateDeclineHint = Phrase("Declining closes the app.", "يؤدي الرفض إلى إغلاق التطبيق.")

    // Player
    val playerSettings = Phrase("Player settings", "إعدادات المشغّل")
    val showList = Phrase("Show %s", "إظهار %s")
    val hideList = Phrase("Hide %s", "إخفاء %s")
    val pause = Phrase("Pause", "إيقاف مؤقت")
    // These three stand in the player's bar, which runs from left to right; the marks keep their own Arabic order.
    val backTen = Phrase("−10 s", "\u2067\u2066−10\u2069 ث\u2069")
    val forwardTen = Phrase("+10 s", "\u2067\u2066+10\u2069 ث\u2069")
    val backTenLabel = Phrase("Back 10 seconds", "رجوع 10 ثوانٍ")
    val forwardTenLabel = Phrase("Forward 10 seconds", "تقديم 10 ثوانٍ")
    val seekPosition = Phrase("Position", "موضع التشغيل")
    val liveNow = Phrase("Live", "مباشر")
    val audio = Phrase("Audio", "الصوت")
    val subtitles = Phrase("Subtitles", "الترجمة")
    val quality = Phrase("Quality", "الجودة")
    val videoBitrate = Phrase("%s · %s Mb/s", "%s · %s ميغابت/ث")
    val oneQuality = Phrase("Only one quality is available for this stream.", "تتوفر جودة واحدة فقط لهذا البث.")
    val qualityReading = Phrase("Looking for qualities…", "جارٍ البحث عن الجودات المتاحة…")
    val qualityUnknown = Phrase("This stream does not say which qualities it has.", "لا يوضّح هذا البث الجودات المتاحة فيه.")
    val track = Phrase("Track %s", "المسار %s")
    val volume = Phrase("Volume", "مستوى الصوت")
    val mute = Phrase("Mute", "كتم الصوت")
    val unmute = Phrase("Unmute", "إعادة الصوت")
    val fullScreen = Phrase("Full screen", "ملء الشاشة")
    val leaveFullScreen = Phrase("Leave full screen", "الخروج من ملء الشاشة")
    val smallPlayer = Phrase("Small player", "المشغّل المصغّر")
    val leaveSmallPlayer = Phrase("Back to the window", "العودة إلى النافذة")
    val closePlayer = Phrase("Close player", "إغلاق المشغّل")
    val sleep = Phrase("Sleep", "النوم")
    val minutesLeft = Phrase("%s min", "\u2067%s د\u2069")
    // The choices are 15 to 120 minutes, all of which take the same Arabic form.
    val minutes = Phrase("%s minutes", "%s دقيقة")
    val oneHour = Phrase("1 hour", "ساعة واحدة")
    val twoHours = Phrase("2 hours", "ساعتان")
    val turnOff = Phrase("Turn off", "إيقاف المؤقت")
    val opening = Phrase("Opening…", "جارٍ الفتح…")
    val playing = Phrase("Playing", "قيد التشغيل")
    val paused = Phrase("Paused", "متوقف مؤقتًا")
    val finished = Phrase("Finished", "انتهى التشغيل")
    val playFailed = Phrase("This channel could not be played. Check the playlist, or try another channel.", "تعذّر تشغيل هذه القناة. تحقّق من القائمة أو جرّب قناة أخرى.")
    val cannotPlay = Phrase("%s cannot be played here yet.", "لا يمكن تشغيل %s هنا بعد.")
    // The card over the video while a stream opens, waits, reconnects or has stopped.
    val cueLoading = Phrase("Loading…", "جارٍ التحميل…")
    val cueSlow = Phrase("Taking longer than usual", "يستغرق وقتًا أطول من المعتاد")
    val cueSlowDetail = Phrase("Your internet connection or the server may be slow. You can wait, or try again.", "قد يكون اتصال الإنترنت أو الخادم بطيئًا. يمكنك الانتظار أو إعادة المحاولة.")
    val cueReconnecting = Phrase("Connection lost. Reconnecting…", "انقطع الاتصال. جارٍ إعادة الاتصال…")
    val cueReconnectTry = Phrase("Try %s of %s", "المحاولة %s من %s")
    val cueFailed = Phrase("Can’t play this", "تعذّر التشغيل")
    val cueNoInternet = Phrase("No internet connection. Check your network, then try again.", "لا يوجد اتصال بالإنترنت. تحقّق من الشبكة ثم أعد المحاولة.")
    val cueUnreachable = Phrase("The server isn’t responding. Check your internet connection; the server may also be down or busy.", "الخادم لا يستجيب. تحقّق من اتصالك بالإنترنت، وقد يكون الخادم متوقفًا أو مشغولًا.")
    val cueRefused = Phrase("The server refused this stream. Your subscription may have ended, or too many devices are watching at once.", "رفض الخادم هذا البث. ربما انتهى اشتراكك، أو أن عدد الأجهزة التي تشاهد في الوقت نفسه أكثر من المسموح.")
    val cueNotFound = Phrase("This channel or video is no longer on the server. Refresh the playlist, or pick another.", "لم تعد هذه القناة أو هذا الفيديو موجودًا على الخادم. حدّث القائمة أو اختر غيره.")
    val cueServerError = Phrase("The server had a problem. Try again in a moment.", "حدثت مشكلة في الخادم. أعد المحاولة بعد قليل.")
    val cueUnsupported = Phrase("This video’s format can’t be played here.", "لا يمكن تشغيل صيغة هذا الفيديو هنا.")
    val cueUnknown = Phrase("Playback stopped. Try again, or pick another channel.", "توقّف التشغيل. أعد المحاولة أو اختر قناة أخرى.")
    val nextEpisodeIn = Phrase("Next episode in %s s", "الحلقة التالية خلال %s ث")
    val playNow = Phrase("Play now", "تشغيل الآن")
    val vlcNotStarted = Phrase("VLC could not start.", "تعذّر تشغيل VLC.")
    val vlcReinstall = Phrase("%s Reinstall Amar Iptv to restore its video player.", "%s أعد تثبيت Amar Iptv لاستعادة مشغّل الفيديو.")
    val vlcWindowsOnly = Phrase("Playback is built for Windows.", "التشغيل مخصّص لنظام Windows.")
    val vlcMissing = Phrase("The video player's files (VLC 3, 64-bit) were not found.", "لم يُعثر على ملفات مشغّل الفيديو (VLC 3، إصدار 64 بت).")
    val vlcOther = Phrase("VLC %s was found; version 3 is needed.", "عُثر على VLC %s، والمطلوب الإصدار 3.")
    val vlcUnloadable = Phrase("VLC was found but could not be loaded (a 64-bit VLC is needed).", "عُثر على VLC لكن تعذّر تحميله (يلزم إصدار 64 بت).")
    // The phone remote, with this PC in the TV's place (the Android TV app's texts).
    val phoneRemote = Phrase("Phone remote", "الهاتف كجهاز تحكم")
    val phoneRemoteBody = Phrase("Use a phone with Amar Iptv as a remote for this PC: move around, type and send playlists. The phone and the PC must be on the same home network, and this app must be open on the PC.",
        "استخدم هاتفًا عليه Amar Iptv كجهاز تحكم لهذا الكمبيوتر: للتنقل والكتابة وإرسال قوائم التشغيل. يجب أن يكون الهاتف والكمبيوتر على الشبكة المنزلية نفسها، وأن يكون التطبيق مفتوحًا على الكمبيوتر.")
    val allowPhoneRemote = Phrase("Allow phone remote", "السماح بالتحكم من الهاتف")
    val pairPhone = Phrase("Pair a phone", "ربط هاتف")
    val pairedPhones = Phrase("Paired phones", "الهواتف المرتبطة")
    val noPhones = Phrase("No phones paired yet.", "لا توجد هواتف مرتبطة بعد.")
    val phoneConnected = Phrase("Connected", "متصل")
    val removePhoneNamed = Phrase("Remove %s", "إزالة %s")
    val removeAllPhones = Phrase("Remove all phones", "إزالة كل الهواتف")
    val remoteNoNetwork = Phrase("Connect this PC to Wi-Fi or Ethernet to pair a phone.", "وصّل هذا الكمبيوتر بشبكة Wi-Fi أو Ethernet لربط هاتف.")
    val remoteUnavailable = Phrase("Phone remote is not available because Windows could not protect its key on this PC.", "التحكم من الهاتف غير متاح لأن Windows تعذّر عليه حماية مفتاحه على هذا الكمبيوتر.")
    val remoteFirewall = Phrase("If Windows asks, allow Amar Iptv on private networks so the phone can reach it.", "إذا سألك Windows، فاسمح لـ Amar Iptv على الشبكات الخاصة حتى يصل إليه الهاتف.")
    val pairSteps = Phrase("On your phone, open Amar Iptv, go to Settings › TV remote and choose Scan TV code.", "على هاتفك، افتح Amar Iptv ثم الإعدادات › التحكم في التلفزيون واختر مسح رمز التلفزيون.")
    val pairQr = Phrase("Pairing QR code", "رمز QR للربط")
    val codeExpiresIn = Phrase("Code expires in %s", "ينتهي الرمز خلال %s")
    val codeExpired = Phrase("This code has expired.", "انتهت صلاحية هذا الرمز.")
    val newCode = Phrase("New code", "رمز جديد")
    val pairNoCamera = Phrase("No camera? On the phone choose Pair with a code and type this address:", "لا توجد كاميرا؟ اختر على الهاتف «الربط برمز» ثم اكتب هذا العنوان:")
    val allowPhoneQuestion = Phrase("Allow “%s” to control this PC?", "هل تسمح لـ «%s» بالتحكم في هذا الكمبيوتر؟")
    val allowPhoneDetail = Phrase("Only allow a phone you recognise. You can remove it later in Settings.", "اسمح فقط لهاتف تعرفه. يمكنك إزالته لاحقًا من الإعدادات.")
    val compareCode = Phrase("Allow only if the phone shows this code:", "اسمح فقط إذا كان الهاتف يعرض هذا الرمز:")
    val allow = Phrase("Allow", "السماح")
    val dontAllow = Phrase("Don't allow", "عدم السماح")
    val phonePaired = Phrase("“%s” can now control this PC.", "يمكن لـ «%s» الآن التحكم في هذا الكمبيوتر.")
    val sourceFromPhone = Phrase("Add a playlist from “%s”?", "هل تريد إضافة قائمة تشغيل من «%s»؟")
    val sourcePlaylist = Phrase("M3U playlist from %s", "قائمة M3U من %s")
    val sourceServer = Phrase("“%1\$s”: server login for %2\$s", "«%1\$s»: تسجيل الدخول إلى خادم %2\$s")
    val sourceNote = Phrase("Only add playlists you trust. It is saved on this PC.", "أضف فقط قوائم تثق بها. تُحفظ على هذا الكمبيوتر.")
    val addIt = Phrase("Add", "إضافة")
    val dontAdd = Phrase("Don't add", "عدم الإضافة")
}
