package ir.uozlms.client

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ContentValues
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.net.URL
import java.util.Calendar
import javax.net.ssl.HttpsURLConnection

/**
 * lms-client: native Persian shell (home / lessons / class / notifications /
 * settings, dark forest-green + gold) around the Railine LMS WebView.
 *
 * The student signs in on Railine's own page; this app never sees or
 * stores the password. Session cookies live in the WebView's private
 * storage. URLs are never logged because class join links carry a
 * session value that must be treated like a password. Course content,
 * grades, files and the Adobe Connect class open in the WebView; the
 * native screens only carry the student's own timetable and settings,
 * never invented LMS data.
 */
class MainActivity : Activity() {

    // ---- design tokens (from the approved screenshots) ----
    private val cBg = Color.parseColor("#050807")
    private val cBg2 = Color.parseColor("#0B1210")
    private val cCard = Color.parseColor("#14231D")
    private val cCard2 = Color.parseColor("#192B23")
    private val cCard3 = Color.parseColor("#1E3329")
    private val cEmerald = Color.parseColor("#087A49")
    private val cEmerald2 = Color.parseColor("#11965D")
    private val cText = Color.parseColor("#F3F5F2")
    private val cText2 = Color.parseColor("#A5B1AA")
    private val cMuted = Color.parseColor("#74827A")
    private val cBadge = Color.parseColor("#E84D58")
    private val cBorder = Color.argb(18, 255, 255, 255)
    private var accent = Color.parseColor("#F3B83F")
    private var fontScale = 1f
    private var layoutMode = "cards"

    // ---- shell state ----
    private lateinit var contentScroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var webPanel: LinearLayout
    private lateinit var navBar: LinearLayout
    private var currentTab = "home"
    private var detailCourseId: String? = null
    private var webOpen = false
    private var courseQuery = ""
    private var courseFilter = "all"
    private var notifFilter = "all"

    // ---- web state (unchanged behaviour from the test shell) ----
    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private var audioOnly = false
    private var pendingPermission: PermissionRequest? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    // Bumped on logout/clear so in-flight extraction callbacks from a
    // previous user can never write into the next user's data.
    private var sessionEpoch = 0
    private var pendingClearHistoryAfterLogin = false
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        AppLog.i("app", "start v1.0.0 android=${Build.VERSION.SDK_INT} model=${Build.MODEL}")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = cBg
        window.navigationBarColor = cBg

        val prefs = prefs()
        accent = prefs.getInt(KEY_ACCENT, accent)
        fontScale = prefs.getFloat(KEY_FONT, 1f)
        layoutMode = prefs.getString(KEY_LAYOUT, "cards") ?: "cards"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(cBg)
        }

        val contentArea = FrameLayout(this)
        root.addView(
            contentArea,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
        }
        contentScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        contentArea.addView(
            contentScroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        webPanel = buildWebPanel()
        webPanel.visibility = View.INVISIBLE
        contentArea.addView(
            webPanel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(Color.parseColor("#122019"), 30, cBorder)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val navParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(dp(14), dp(6), dp(14), dp(12)) }
        root.addView(navBar, navParams)

        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
                )
                v.setPadding(b.left, b.top, b.right, 0)
                navParams.bottomMargin = dp(12) + b.bottom
                navBar.layoutParams = navParams
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, 0
                )
            }
            insets
        }
        setContentView(root)

        Schedule.courses = extractedCourses()
        setupWebView()
        showTab("home")
        // Warm the LMS session in the background so joining a class or
        // opening the dashboard is instant; the native home shows first.
        AppLog.i("app", "load start (background)")
        webView.loadUrl(startUrl())
    }

    private fun buildWebPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(cBg)
        }
        // No toolbar over the site: back is the bottom menu / system back,
        // audio-only lives in the class tab, the log in settings.
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(accent)
        }
        panel.addView(progress)

        webView = WebView(this)
        webView.setBackgroundColor(cBg)
        panel.addView(
            webView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        return panel
    }

    private fun setupWebView() {
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, false)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Adobe's launch page may reject the WebView marker in the UA.
            userAgentString = userAgentString.replace("; wv", "").replace(" Version/4.0", "")
        }
        webView.webViewClient = buildWebViewClient()
        webView.webChromeClient = buildWebChromeClient()
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            onDownload(url, userAgent, contentDisposition, mimeType)
        }
    }

    // ---------- navigation ----------
    private fun showTab(tab: String) {
        currentTab = tab
        if (tab != "course") detailCourseId = null
        webOpen = false
        webPanel.visibility = View.INVISIBLE
        contentScroll.visibility = View.VISIBLE
        renderContent()
        renderNav()
        contentScroll.scrollTo(0, 0)
    }

    private fun openCourse(id: String) {
        detailCourseId = id
        currentTab = "course"
        webOpen = false
        webPanel.visibility = View.INVISIBLE
        contentScroll.visibility = View.VISIBLE
        renderContent()
        renderNav()
        contentScroll.scrollTo(0, 0)
    }

    /** Opens the LMS WebView; [forceUrl] navigates even if a page is loaded. */
    private fun openWeb(forceUrl: String? = null) {
        val go = {
            webOpen = true
            webPanel.visibility = View.VISIBLE
            contentScroll.visibility = View.GONE
            if (forceUrl != null) webView.loadUrl(forceUrl)
            else if (webView.url == null) webView.loadUrl(startUrl())
        }
        if (forceUrl != null && webView.url != null && forceUrl != webView.url) {
            confirmIfInClass(go)
        } else {
            go()
        }
    }

    private fun closeWeb() {
        confirmIfInClass {
            webOpen = false
            webPanel.visibility = View.INVISIBLE
            contentScroll.visibility = View.VISIBLE
            renderNav()
        }
    }

    private fun renderNav() {
        navBar.removeAllViews()
        val items = listOf(
            Triple("home", "خانه", "home"),
            Triple("lessons", "درس‌ها", "book"),
            Triple("class", "کلاس", "video"),
            Triple("notifications", "اعلان‌ها", "bell"),
            Triple("settings", "تنظیمات", "gear")
        )
        val activeTab = if (currentTab == "course") "lessons" else currentTab
        for ((tab, label, icon) in items) {
            val active = tab == activeTab && !webOpen
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(7), dp(2), dp(5))
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { showTab(tab) }
            }
            item.addView(iconView(icon, if (active) accent else cMuted, 27))
            item.addView(
                tv(label, 12.5f, if (active) accent else cMuted, bold = active)
                    .apply { gravity = Gravity.CENTER }
            )
            navBar.addView(
                item,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
    }

    private fun renderContent() {
        content.removeAllViews()
        when (currentTab) {
            "home" -> homeScreen(content)
            "lessons" -> lessonsScreen(content)
            "course" -> courseScreen(content)
            "class" -> classScreen(content)
            "notifications" -> notificationsScreen(content)
            "settings" -> settingsScreen(content)
        }
    }

    // ---------- screens ----------
    private fun now(): Pair<Int, Int> {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.DAY_OF_WEEK) to
            (cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }

    private fun homeScreen(root: LinearLayout) {
        val loggedIn = prefs().getBoolean(KEY_LOGGED_IN, false)
        val courses = extractedCourses()
        val studentName = prefs().getString(KEY_NAME, "") ?: ""

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val headTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headTexts.addView(tv("سامانهٔ آموزش مجازی دانشگاه زابل", 12.5f, cMuted))
        headTexts.addView(
            tv(if (studentName.isBlank()) "سلام 👋" else "سلام $studentName 👋", 27f, cText, bold = true)
        )
        headTexts.addView(
            tv(
                when {
                    !loggedIn -> "برای دیدن درس‌هایت وارد سامانه شو؛ ورودت ذخیره می‌ماند."
                    courses.isEmpty() -> "وارد شده‌ای؛ درس‌ها را از سامانه همگام کن."
                    else -> "${Schedule.faNum(courses.size)} درس از سامانه خوانده شده است."
                },
                14f, cText2
            )
        )
        head.addView(headTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(avatarView(studentName.take(1).ifBlank { "د" }, 52))
        root.addView(head)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradient(cEmerald2, Color.parseColor("#065C37"), 28)
            setPadding(dp(22), dp(22), dp(22), dp(20))
        }
        if (!loggedIn) {
            hero.addView(tv("ورود به سامانه", 13.5f, Color.parseColor("#CDEEDD")))
            hero.addView(tv("درس‌ها و کلاس‌هایت اینجاست", 24f, Color.WHITE, bold = true))
            hero.addView(
                tv("با نام کاربری دانشگاه وارد شو؛ رمزت دست برنامه نمی‌رسد و ورود ذخیره می‌ماند.",
                    13.5f, Color.parseColor("#B7E3CC"))
            )
            hero.addView(goldButton("ورود") { openWeb(LOGIN_URL) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(16) })
        } else {
            hero.addView(tv("کلاس آنلاین", 13.5f, Color.parseColor("#CDEEDD")))
            hero.addView(tv("ورود به کلاس از سامانه", 24f, Color.WHITE, bold = true))
            hero.addView(
                tv("کلاس زنده داخل همین برنامه باز می‌شود، بدون اپ جدا.",
                    13.5f, Color.parseColor("#B7E3CC"))
            )
            hero.addView(goldButton("ورود به کلاس") { openWeb(sectionUrl("sessions").ifBlank { CLASS_URL }) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(16) })
        }
        root.addView(hero, blockParams(top = 20))

        val tiles = listOf(
            Tile("lessons", "book", "green", "درس‌ها",
                if (courses.isEmpty()) "بعد از ورود خوانده می‌شود"
                else "${Schedule.faNum(courses.size)} درس تو") { showTab("lessons") },
            Tile("files", "folder", "blue", "فایل‌ها", "جزوه و اسلاید در سامانه") { openWeb(sectionUrl("classes").ifBlank { startUrl() }) },
            Tile("assignments", "clip", "gold", "تکلیف‌ها", "مهلت‌ها در سامانه") { openWeb(sectionUrl("assignments").ifBlank { startUrl() }) },
            Tile("grades", "award", "purple", "نمره‌ها", "نمره‌های ثبت‌شده در سامانه") { openWeb(sectionUrl("grades").ifBlank { startUrl() }) }
        )
        root.addView(tilesView(tiles), blockParams(top = 16))

        root.addView(sectionHead("درس‌های من", "همه") { showTab("lessons") })
        val cardView = card()
        if (courses.isEmpty()) {
            cardView.addView(
                tv(
                    if (loggedIn) "هنوز درسی خوانده نشده؛ یک بار داشبورد سامانه را باز کن تا درس‌هایت خوانده شوند."
                    else "بعد از ورود، درس‌های خودت اینجا می‌آیند.",
                    14f, cText2
                ).apply { setPadding(dp(4), dp(12), dp(4), dp(12)) }
            )
        } else {
            courses.take(4).forEachIndexed { index, course ->
                cardView.addView(
                    listRow("book", "green", course.name, "برای باز کردن در سامانه بزن",
                        divider = index < minOf(4, courses.size) - 1) { openCourse(course.id) }
                )
            }
        }
        root.addView(cardView)
    }

    private data class Tile(
        val id: String, val icon: String, val tone: String,
        val title: String, val sub: String, val action: () -> Unit
    )

    private fun tilesView(tiles: List<Tile>): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        when (layoutMode) {
            "timeline", "large" -> {
                for (tile in tiles) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = cardGradient(22)
                        setPadding(dp(18), dp(16), dp(18), dp(16))
                        isClickable = true; isFocusable = true
                        setOnClickListener { tile.action() }
                    }
                    row.addView(iconTile(tile.icon, tile.tone, 54))
                    val texts = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                    }
                    texts.addView(tv(tile.title, 18f, cText, bold = true))
                    texts.addView(tv(tile.sub, 13f, cText2))
                    row.addView(
                        texts,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            .apply { marginStart = dp(14) }
                    )
                    wrap.addView(row, blockParams(top = if (wrap.childCount == 0) 0 else 12))
                }
            }
            else -> { // cards / compact: 2-column grid, RTL order as approved
                val compact = layoutMode == "compact"
                var i = 0
                while (i < tiles.size) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    for (j in 0..1) {
                        if (i + j >= tiles.size) break
                        val tile = tiles[i + j]
                        val cell = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            background = cardGradient(28)
                            setPadding(dp(14), dp(if (compact) 16 else 22), dp(14), dp(16))
                            minimumHeight = dp(if (compact) 118 else 156)
                            isClickable = true; isFocusable = true
                            setOnClickListener { tile.action() }
                        }
                        cell.addView(iconTile(tile.icon, tile.tone, if (compact) 46 else 58))
                        cell.addView(
                            tv(tile.title, 18f, cText, bold = true)
                                .apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
                        )
                        cell.addView(
                            tv(tile.sub, 13f, cText2).apply { gravity = Gravity.CENTER }
                        )
                        val p = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        if (j == 0) p.marginEnd = dp(7) else p.marginStart = dp(7)
                        row.addView(cell, p)
                    }
                    wrap.addView(row, blockParams(top = if (i == 0) 0 else 14))
                    i += 2
                }
            }
        }
        return wrap
    }

    private fun lessonsScreen(root: LinearLayout) {
        val courses = extractedCourses()
        root.addView(tv("درس‌ها", 25f, cText, bold = true))
        root.addView(
            tv(
                if (courses.isEmpty()) "درس‌هایت بعد از ورود از سامانه خوانده می‌شوند."
                else "${Schedule.faNum(courses.size)} درس تو · برای دیدن جزئیات، روی هر درس بزن.",
                14f, cText2
            )
        )
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(cCard, 18, cBorder)
            setPadding(dp(16), dp(2), dp(16), dp(2))
        }
        searchRow.addView(iconView("search", cMuted, 21))
        val search = EditText(this).apply {
            hint = "جست‌وجوی درس…"
            setHintTextColor(cMuted); setTextColor(cText)
            textSize = 15f * fontScale; background = null
            setPadding(dp(10), dp(12), dp(10), dp(12))
            setText(courseQuery); setSelection(text.length)
        }
        searchRow.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(searchRow, blockParams(top = 16))

        val listWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listWrap, blockParams(top = 4))
        fun renderList() {
            listWrap.removeAllViews()
            val list = courses.filter {
                courseQuery.isBlank() || it.name.contains(courseQuery)
            }
            if (list.isEmpty()) {
                val empty = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = cardGradient(24)
                    setPadding(dp(24), dp(30), dp(24), dp(26))
                }
                empty.addView(iconTile("book", "green", 58))
                empty.addView(tv("هنوز درسی نیست", 17f, cText, bold = true)
                    .apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
                empty.addView(
                    tv("وارد سامانه شو و داشبورد را باز کن؛\nدرس‌های خودت خودکار خوانده می‌شوند.",
                        13.5f, cText2).apply { gravity = Gravity.CENTER }
                )
                empty.addView(goldButton("باز کردن سامانه") { openWeb(startUrl()) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = dp(18) })
                listWrap.addView(empty, blockParams(top = 12))
            }
            for (course in list) {
                val cardView = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = cardGradient(24)
                    setPadding(dp(18), dp(18), dp(18), dp(18))
                    isClickable = true; isFocusable = true
                    setOnClickListener { openCourse(course.id) }
                }
                cardView.addView(iconTile(course.icon, course.tone, 54))
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(tv(course.name, 17.5f, cText, bold = true))
                texts.addView(tv(
                    listOf(course.teacher, if (course.term.isBlank()) "" else "ترم " + course.term)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank { "از سامانهٔ دانشگاه" },
                    13f, cText2))
                cardView.addView(texts,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginStart = dp(14) })
                cardView.addView(tv("مشاهدهٔ درس", 13.5f, accent, bold = true))
                listWrap.addView(cardView, blockParams(top = 12))
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                courseQuery = s?.toString()?.trim() ?: ""
                renderList()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        renderList()
    }

    private fun courseScreen(root: LinearLayout) {
        val course = extractedCourses().firstOrNull { it.id == detailCourseId }
        root.addView(tv("›  بازگشت به درس‌ها", 14.5f, accent, bold = true).apply {
            setPadding(dp(4), dp(8), dp(4), dp(8))
            isClickable = true; isFocusable = true
            setOnClickListener { showTab("lessons") }
        })
        if (course == null) {
            root.addView(tv("این درس پیدا نشد؛ از سامانه همگام کن.", 15f, cText2))
            return
        }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradient(cEmerald2, Color.parseColor("#065C37"), 28)
            setPadding(dp(22), dp(22), dp(22), dp(20))
        }
        hero.addView(tv("درس تو در سامانه", 13.5f, Color.parseColor("#CDEEDD")))
        hero.addView(tv(course.name, 24f, Color.WHITE, bold = true))
        hero.addView(tv(
            listOf(course.teacher,
                if (course.code.isBlank()) "" else "کد " + course.code,
                if (course.term.isBlank()) "" else "ترم " + course.term)
                .filter { it.isNotBlank() }.joinToString(" · "),
            13.5f, Color.parseColor("#B7E3CC")))
        hero.addView(goldButton("باز کردن این درس در سامانه") { openWeb(course.url.ifBlank { startUrl() }) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(16) })
        root.addView(hero, blockParams(top = 8))

        root.addView(sectionHead("محتوا، فایل و تکلیف"))
        val linksCard = card()
        val links = listOf(
            Triple("book", "محتوای درس", "جزوه و اسلاید جلسه‌ها در سامانه"),
            Triple("folder", "فایل‌ها", "دانلود جزوه‌ها از سامانه"),
            Triple("clip", "تکلیف‌ها", "مهلت و تحویل در سامانه"),
            Triple("award", "نمره‌ها", "نمره‌های این درس در سامانه")
        )
        links.forEachIndexed { index, (icon, title, sub) ->
            linksCard.addView(
                listRow(icon, "green", title, sub, divider = index < links.size - 1) {
                    openWeb(course.url.ifBlank { startUrl() })
                }
            )
        }
        root.addView(linksCard)
    }

    private fun classScreen(root: LinearLayout) {
        root.addView(tv("کلاس آنلاین", 25f, cText, bold = true))
        root.addView(tv("کلاس زنده داخل همین برنامه باز می‌شود.", 14f, cText2))

        val stage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = gradient(Color.parseColor("#1D3A2D"), Color.parseColor("#0D1A14"), 28)
            setPadding(dp(22), dp(30), dp(22), dp(28))
        }
        stage.addView(iconTile("video", "green", 92))
        stage.addView(tv("ورود به کلاس از سامانه", 19f, cText, bold = true)
            .apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
        stage.addView(
            tv("از داشبورد سامانه وارد جلسه شو؛\nمیکروفون، دوربین و چت آنجاست.", 13.5f, cText2)
                .apply { gravity = Gravity.CENTER }
        )
        stage.addView(goldButton("ورود به کلاس") { openWeb(sectionUrl("sessions").ifBlank { CLASS_URL }) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(20) })
        root.addView(stage, blockParams(top = 18))

        root.addView(sectionHead("گزینه‌های کلاس"))
        val options = card()
        options.addView(
            switchRow("speaker", "فقط صدا",
                "تصویرها پنهان می‌شوند تا اینترنت کمتر مصرف شود", audioOnly) { on ->
                audioOnly = on
                applyAudioOnly()
            }
        )
        options.addView(
            listRow("mic", "green", "اجازهٔ میکروفون", "فقط برای سایت دانشگاه و کلاس", divider = false) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) toast("اجازهٔ میکروفون داده شده است")
                else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            }
        )
        root.addView(options)
    }

    private fun notificationsScreen(root: LinearLayout) {
        root.addView(tv("اعلان‌ها", 25f, cText, bold = true))
        root.addView(
            tv("تکلیف، کلاس، نمره و اطلاعیه‌ها اینجا جمع می‌شوند.", 14f, cText2)
        )
        val cats = listOf(
            "all" to "همه", "assignment" to "تکلیف", "class" to "کلاس",
            "grade" to "نمره", "announce" to "اطلاعیه", "material" to "جزوه"
        )
        root.addView(chipRow(cats, notifFilter) { picked ->
            notifFilter = picked
            renderContent()
        }, blockParams(top = 16))

        val fetched = listOf(
            "assignments" to "تکالیف", "exams" to "آزمون‌ها",
            "grades" to "ارزیابی‌ها", "notices" to "اطلاعیه‌ها",
            "calendar" to "تقویم"
        )
        for ((key, title) in fetched) {
            val rows = sectionRows(key)
            if (rows.isEmpty()) continue
            root.addView(sectionHead(title))
            val box = card()
            for (row in rows.take(20)) {
                box.addView(tv(row, 13.5f, cText2).apply {
                    setPadding(0, dp(6), 0, dp(6))
                })
            }
            root.addView(box)
        }
        val empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = cardGradient(24)
            setPadding(dp(24), dp(34), dp(24), dp(28))
        }
        empty.addView(iconTile("bell", "gold", 58))
        empty.addView(
            tv("هنوز اعلانی نیست", 17f, cText, bold = true)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }
        )
        empty.addView(
            tv(
                "اعلان خودکار هنوز وصل نشده؛ سامانه رابط رسمی برای آن ندارد.\n" +
                    "فعلاً تکلیف و نمره را از خود سامانه ببین.",
                13.5f, cText2
            ).apply { gravity = Gravity.CENTER }
        )
        val open = goldButton("دیدن در سامانهٔ دانشگاه") { openWeb(startUrl()) }
        empty.addView(open, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })
        root.addView(empty, blockParams(top = 8))

        root.addView(sectionHead("یادآوری‌ها"))
        val remind = card()
        remind.addView(
            switchRow("clip", "یادآوری تکلیف", "یک روز پیش از مهلت تحویل",
                prefs().getBoolean(KEY_REMIND_ASSIGN, true)) { on ->
                prefs().edit().putBoolean(KEY_REMIND_ASSIGN, on).apply()
            }
        )
        remind.addView(
            switchRow("video", "یادآوری کلاس", "۱۵ دقیقه پیش از شروع کلاس",
                prefs().getBoolean(KEY_REMIND_CLASS, false), divider = false) { on ->
                prefs().edit().putBoolean(KEY_REMIND_CLASS, on).apply()
            }
        )
        root.addView(remind)
    }

    private fun settingsScreen(root: LinearLayout) {
        root.addView(tv("تنظیمات", 25f, cText, bold = true))
        root.addView(goldButton("کاوش خودکار همهٔ بخش‌ها") { startAutoProbe() },
            blockParams(top = 12))
        root.addView(tv("حساب، ظاهر و اعلان‌ها را از اینجا تنظیم کن.", 14f, cText2))

        val profile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardGradient(24)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        profile.addView(avatarView((prefs().getString(KEY_NAME, "") ?: "").take(1).ifBlank { "د" }, 62))
        val pTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val studentName = prefs().getString(KEY_NAME, "") ?: ""
        pTexts.addView(
            tv(studentName.ifBlank { "دانشجوی دانشگاه زابل" }, 19f, cText, bold = true)
        )
        pTexts.addView(tv("دانشجوی دانشگاه زابل", 13f, cText2))
        pTexts.addView(tv("دانشگاه زابل · سامانهٔ ریلاین", 13f, cMuted))
        profile.addView(
            pTexts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(15) }
        )
        profile.addView(tv("ویرایش", 14f, accent, bold = true).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isClickable = true; isFocusable = true
            setOnClickListener { editStudentName() }
        })
        root.addView(profile, blockParams(top = 18))

        root.addView(sectionHead("ظاهر و شخصی‌سازی"))
        val appearance = card()
        appearance.addView(
            switchRow("moon", "تم تیره", "سبز جنگلی و طلایی، مثل طرح انتخابی تو", true) { on ->
                if (!on) toast("تم روشن در نسخهٔ بعدی می‌آید؛ فعلاً تم تیره می‌ماند")
            }
        )
        // accent swatches
        val accentRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), dp(14))
        }
        accentRow.addView(tv("رنگ تأکیدی", 15.5f, cText, bold = true))
        accentRow.addView(tv("رنگ دکمه‌ها و بخش فعال منو", 12.5f, cMuted))
        val swatches = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val accentOptions = listOf("#F3B83F", "#3DDC84", "#38B6E8", "#A78BFA", "#FF8A93")
        for (hex in accentOptions) {
            val color = Color.parseColor(hex)
            val swatch = View(this).apply {
                background = rounded(
                    color, 999,
                    if (color == accent) Color.WHITE else Color.TRANSPARENT,
                    strokeWidth = if (color == accent) 3 else 0
                )
                isClickable = true; isFocusable = true
                contentDescription = "رنگ تأکیدی $hex"
                setOnClickListener {
                    accent = color
                    prefs().edit().putInt(KEY_ACCENT, color).apply()
                    progress.progressTintList = ColorStateList.valueOf(accent)
                    renderContent(); renderNav()
                    toast("رنگ تأکیدی عوض شد")
                }
            }
            swatches.addView(swatch, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginEnd = dp(12)
            })
        }
        accentRow.addView(swatches)
        appearance.addView(accentRow)
        appearance.addView(dividerView())

        val layoutRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), dp(14))
        }
        layoutRow.addView(tv("چیدمان صفحهٔ خانه", 15.5f, cText, bold = true))
        layoutRow.addView(tv("هر چهار مدل ساخته شده؛ خودت انتخاب کن", 12.5f, cMuted))
        layoutRow.addView(
            segmented(
                listOf(
                    "cards" to "کارت‌ها", "timeline" to "خط زمانی",
                    "compact" to "فشرده", "large" to "بزرگ"
                ),
                layoutMode
            ) { picked ->
                layoutMode = picked
                prefs().edit().putString(KEY_LAYOUT, picked).apply()
                renderContent()
                toast("چیدمان خانه عوض شد؛ برگرد خانه ببینش")
            },
            blockParams(top = 10)
        )
        appearance.addView(layoutRow)
        appearance.addView(dividerView())

        val fontRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), dp(6))
        }
        fontRow.addView(tv("اندازهٔ نوشته‌ها", 15.5f, cText, bold = true))
        fontRow.addView(tv("برای خوانایی بهتر روی گوشی", 12.5f, cMuted))
        val fontKey = when {
            fontScale < 0.97f -> "small"
            fontScale > 1.05f -> "large"
            else -> "normal"
        }
        fontRow.addView(
            segmented(
                listOf("small" to "کوچک", "normal" to "معمولی", "large" to "بزرگ"),
                fontKey
            ) { picked ->
                fontScale = when (picked) {
                    "small" -> 0.92f
                    "large" -> 1.12f
                    else -> 1f
                }
                prefs().edit().putFloat(KEY_FONT, fontScale).apply()
                renderContent(); renderNav()
            },
            blockParams(top = 10)
        )
        appearance.addView(fontRow)
        root.addView(appearance)

        root.addView(sectionHead("اعلان‌ها"))
        val notifs = card()
        notifs.addView(
            switchRow("bell", "اعلان‌های برنامه", "بررسی دوره‌ای سامانه و خبررسانی",
                prefs().getBoolean(KEY_PUSH, true)) { on ->
                prefs().edit().putBoolean(KEY_PUSH, on).apply()
            }
        )
        notifs.addView(
            switchRow("clip", "یادآوری تکلیف", "یک روز پیش از مهلت تحویل",
                prefs().getBoolean(KEY_REMIND_ASSIGN, true)) { on ->
                prefs().edit().putBoolean(KEY_REMIND_ASSIGN, on).apply()
            }
        )
        notifs.addView(
            switchRow("video", "یادآوری کلاس", "۱۵ دقیقه پیش از شروع کلاس",
                prefs().getBoolean(KEY_REMIND_CLASS, false), divider = false) { on ->
                prefs().edit().putBoolean(KEY_REMIND_CLASS, on).apply()
            }
        )
        root.addView(notifs)

        root.addView(sectionHead("برنامه"))
        val appCard = card()
        appCard.addView(
            listRow("globe", "blue", "زبان", "فارسی", divider = true) {
                toast("زبان برنامه فارسی است")
            }
        )
        appCard.addView(
            listRow("download", "blue", "دانلودها", "جزوه‌های ذخیره‌شده در پوشهٔ دانلود گوشی", divider = true) {
                openWeb(startUrl())
            }
        )
        appCard.addView(
            listRow("trash", "purple", "پاک‌کردن حافظهٔ موقت", "صفحه‌های ذخیره‌شدهٔ سامانه پاک می‌شود", divider = true) {
                webView.clearCache(true)
                toast("حافظهٔ موقت پاک شد")
            }
        )
        appCard.addView(
            listRow("info", "green", "لاگ برنامه", "برای گزارش مشکل به خورکک", divider = true) {
                showLog()
            }
        )
        appCard.addView(
            listRow("grad", "green", "دربارهٔ برنامه", "lms-client · نسخهٔ ۰٫۴٫۲", divider = false) {
                toast("lms-client برای دانشگاه زابل")
            }
        )
        root.addView(appCard)

        root.addView(sectionHead("امنیت"))
        val security = card()
        security.addView(
            listRow(
                "shield", "green", "حریم خصوصی",
                "رمز عبور ذخیره نمی‌شود؛ ورود روی صفحهٔ خود سامانه است",
                divider = false
            ) {
                toast("رمز عبورت دست برنامه نمی‌رسد")
            }
        )
        root.addView(security)

        val logout = Button(this).apply {
            text = "خروج از حساب"
            textSize = 16f * fontScale
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FF8A93"))
            background = rounded(
                Color.argb(30, 232, 77, 88), 22, Color.argb(76, 232, 77, 88)
            )
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("خروج از حساب؟")
                    .setMessage("نشست ذخیره‌شده پاک می‌شود و دفعهٔ بعد باید دوباره وارد شوی.")
                    .setPositiveButton("خروج") { _, _ -> logout() }
                    .setNegativeButton("انصراف", null)
                    .show()
            }
        }
        root.addView(logout, blockParams(top = 22))
    }

    /** The student's name lives only in on-device preferences. */
    private fun editStudentName() {
        val input = EditText(this).apply {
            hint = "نامت را بنویس"
            setText(prefs().getString(KEY_NAME, "") ?: "")
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        AlertDialog.Builder(this)
            .setTitle("نام نمایشی")
            .setMessage("فقط روی همین گوشی ذخیره می‌شود و جایی فرستاده نمی‌شود.")
            .setView(input)
            .setPositiveButton("ذخیره") { _, _ ->
                prefs().edit().putString(KEY_NAME, input.text.toString().trim()).apply()
                renderContent()
                toast("ذخیره شد")
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    /**
     * Clears everything that belongs to the signed-in user: stored
     * name/courses/sections, in-memory schedule, log and WebView form
     * data. Bumps [sessionEpoch] first so any extraction callback
     * still in flight from the previous user is ignored. Idempotent:
     * a no-op (apart from the epoch bump) when nothing is stored, so
     * showing the login page on first run keeps the debug log.
     */
    private fun clearUserData() {
        sessionEpoch++
        val prefs = prefs()
        val hasUserData = prefs.getBoolean(KEY_LOGGED_IN, false) ||
            !(prefs.getString(KEY_NAME, "") ?: "").isBlank() ||
            !(prefs.getString(KEY_COURSES, "") ?: "").isBlank() ||
            !(prefs.getString(KEY_DASHBOARD_URL, "") ?: "").isBlank()
        if (!hasUserData) {
            prefs.edit().putBoolean(KEY_LOGGED_IN, false).apply()
            return
        }
        val edit = prefs.edit()
            .putBoolean(KEY_LOGGED_IN, false)
            .remove(KEY_COURSES).remove(KEY_NAME).remove(KEY_TABLE_SYNCED_AT)
            .remove(KEY_DASHBOARD_URL)
        for (key in listOf("classes", "sessions", "assignments", "exams", "grades", "calendar")) {
            edit.remove("section_" + key)
        }
        edit.apply()
        Schedule.courses = emptyList()
        triedClassesSync = false
        if (::webView.isInitialized) webView.clearFormData()
        AppLog.clear()
        if (!webOpen) renderContent()
    }

    /**
     * Logged-in state comes from the page itself (a logout link/form),
     * never from the URL alone. On the first confirmed page after a
     * login, the back history (which contains the login page) is cut.
     */

    // Endpoint discovery (owner-approved): logs only URL paths found in
    // inline scripts / bindTable, numbers masked. No bodies, cookies,
    // tokens or personal data.
    private fun probeEndpointPaths(view: WebView) {
        val js = """
            (() => {
              const src = [...document.scripts].filter(s => !s.src)
                .map(s => s.textContent).join('\n')
                + (typeof window.bindTable === 'function' ? String(window.bindTable) : '');
              const hits = src.match(/["'`]\/[A-Za-z0-9_\-\/]+/g) || [];
              const paths = [...new Set(hits.map(h =>
                h.slice(1).replace(/\d+/g, '{n}')))];
              const forms = [...document.forms].map(f =>
                new URL(f.action, location.href).pathname.replace(/\d+/g, '{n}'));
              return JSON.stringify({page: location.pathname, paths, forms});
            })()
        """.trimIndent()
        view.evaluateJavascript(js) { result ->
            try {
                val json = org.json.JSONObject(
                    org.json.JSONTokener(result).nextValue().toString()
                )
                AppLog.i("probe", "page=" + json.optString("page"))
                val paths = json.optJSONArray("paths")
                if (paths != null) for (i in 0 until paths.length()) {
                    AppLog.i("probe", "path " + paths.optString(i))
                }
                val forms = json.optJSONArray("forms")
                if (forms != null) for (i in 0 until forms.length()) {
                    AppLog.i("probe", "form " + forms.optString(i))
                }
            } catch (e: Exception) {
                AppLog.w("probe", "parse failed")
            }
        }
    }

    private fun checkLoggedIn(view: WebView) {
        val epoch = sessionEpoch
        val js = "(function(){return !!document.querySelector(" +
            "'a[href*=\"logout\" i],a[href*=\"logoff\" i]," +
            "a[href*=\"signout\" i],form[action*=\"logout\" i]," +
            "form[action*=\"logoff\" i],form[action*=\"signout\" i]');})();"
        view.evaluateJavascript(js) { result ->
            if (epoch != sessionEpoch) return@evaluateJavascript
            if (result == "true") {
                prefs().edit().putBoolean(KEY_LOGGED_IN, true).apply()
                directFetchCourses()
                directFetchAllSections()
                if (pendingClearHistoryAfterLogin) {
                    pendingClearHistoryAfterLogin = false
                    view.clearHistory()
                }
            }
        }
    }

    private fun logout() {
        pendingClearHistoryAfterLogin = true
        clearUserData()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView.clearCache(true)
            webView.clearHistory()
            webView.loadUrl(LOGIN_URL)
            showTab("home")
            toast("از حساب خارج شدی")
        }
    }

    // ---------- UI helpers ----------
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun blockParams(top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(top) }

    private fun rounded(
        color: Int, radiusDp: Int, stroke: Int? = null, strokeWidth: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
        if (stroke != null && strokeWidth > 0) setStroke(dp(strokeWidth), stroke)
    }

    private fun gradient(from: Int, to: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), cBorder)
        }

    private fun cardGradient(radiusDp: Int): GradientDrawable = gradient(cCard2, cCard, radiusDp)

    private fun tv(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp * fontScale
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.25f)
        }

    private fun iconRes(name: String): Int =
        resources.getIdentifier("ic_$name", "drawable", packageName)

    private fun iconView(name: String, color: Int, sizeDp: Int): ImageView =
        ImageView(this).apply {
            setImageResource(iconRes(name))
            setColorFilter(color)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun toneColors(tone: String): Pair<Int, Int> = when (tone) {
        "blue" -> Color.parseColor("#38B6E8") to Color.argb(36, 56, 182, 232)
        "purple" -> Color.parseColor("#A78BFA") to Color.argb(40, 167, 139, 250)
        "gold" -> accent to Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
        else -> Color.parseColor("#3DDC84") to Color.argb(36, 61, 220, 132)
    }

    private fun iconTile(icon: String, tone: String, sizeDp: Int): FrameLayout {
        val (fg, bg) = toneColors(tone)
        val tile = FrameLayout(this).apply {
            background = rounded(bg, (sizeDp / 3).coerceAtLeast(12))
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }
        val image = iconView(icon, fg, (sizeDp * 0.52f).toInt())
        tile.addView(
            image,
            FrameLayout.LayoutParams(dp((sizeDp * 0.52f).toInt()), dp((sizeDp * 0.52f).toInt()))
                .apply { gravity = Gravity.CENTER }
        )
        return tile
    }

    private fun avatarView(letter: String, sizeDp: Int): TextView =
        tv(letter, sizeDp * 0.42f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = gradient(cEmerald2, cEmerald, sizeDp / 3)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = cardGradient(22)
        setPadding(dp(18), dp(6), dp(18), dp(6))
    }

    private fun dividerView(): View = View(this).apply {
        setBackgroundColor(cBorder)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        )
    }

    private fun sectionHead(
        title: String, actionLabel: String? = null, action: (() -> Unit)? = null
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(24), dp(2), dp(10))
        }
        row.addView(
            tv(title, 16.5f, cText, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (actionLabel != null && action != null) {
            row.addView(tv(actionLabel, 13f, accent, bold = true).apply {
                setPadding(dp(6), dp(6), dp(6), dp(6))
                isClickable = true; isFocusable = true
                setOnClickListener { action() }
            })
        }
        return row
    }

    private fun listRow(
        icon: String, tone: String, title: String, sub: String,
        divider: Boolean = true, action: () -> Unit
    ): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(13), dp(2), dp(13))
            isClickable = true; isFocusable = true
            setOnClickListener { action() }
        }
        row.addView(iconTile(icon, tone, 46))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(tv(title, 15.5f, cText, bold = true))
        texts.addView(tv(sub, 12.5f, cMuted))
        row.addView(
            texts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(13) }
        )
        row.addView(iconView("chev", cMuted, 19).apply { scaleX = -1f })
        wrap.addView(row)
        if (divider) wrap.addView(dividerView())
        return wrap
    }

    private fun switchRow(
        icon: String, title: String, sub: String, initial: Boolean,
        divider: Boolean = true, onChange: (Boolean) -> Unit
    ): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(12), dp(2), dp(12))
        }
        row.addView(iconTile(icon, "green", 44))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(tv(title, 15.5f, cText, bold = true))
        texts.addView(tv(sub, 12.5f, cMuted))
        row.addView(
            texts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(13) }
        )
        val toggle = Switch(this).apply {
            isChecked = initial
            showText = false
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.parseColor("#CFD8D2"))
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(cEmerald2, Color.argb(48, 255, 255, 255))
            )
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        row.addView(toggle)
        wrap.addView(row)
        if (divider) wrap.addView(dividerView())
        return wrap
    }

    private fun chipRow(
        options: List<Pair<String, String>>, selected: String,
        onPick: (String) -> Unit
    ): View {
        val scroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((value, label) in options) {
            val on = value == selected
            val chip = tv(label, 13.5f, if (on) Color.parseColor("#2A1D03") else cText2, bold = true)
                .apply {
                    background = rounded(if (on) accent else cCard, 999, cBorder)
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    isClickable = true; isFocusable = true
                    setOnClickListener { onPick(value) }
                }
            row.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
        scroll.addView(row)
        return scroll
    }

    private fun segmented(
        options: List<Pair<String, String>>, selected: String,
        onPick: (String) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(cBg2, 15, cBorder)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        for ((value, label) in options) {
            val on = value == selected
            val item = tv(label, 13.5f, if (on) accent else cText2, bold = true).apply {
                gravity = Gravity.CENTER
                if (on) background = rounded(cCard3, 11)
                setPadding(dp(6), dp(9), dp(6), dp(9))
                isClickable = true; isFocusable = true
                setOnClickListener { onPick(value) }
            }
            row.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return row
    }

    private fun goldButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 16f * fontScale
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#2A1D03"))
            background = rounded(accent, 16)
            setPadding(dp(26), dp(13), dp(26), dp(13))
            minimumWidth = dp(168)
            setOnClickListener { action() }
        }

    // ---------- WebView (behaviour preserved from the test shell) ----------
    private fun buildWebViewClient(): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean {
            if (!request.isForMainFrame) return false
            AppLog.d("nav", "main-frame ${AppLog.redactUrl(request.url.toString())} gesture=${request.hasGesture()}")
            return route(request.url.toString(), request.hasGesture())
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            AppLog.d("page", "started ${AppLog.redactUrl(url ?: "")}")
        }

        override fun onPageFinished(view: WebView, url: String?) {
            AppLog.d(
                "page",
                "finished ${AppLog.redactUrl(url ?: "")} titleLen=${view.title?.length ?: 0}"
            )
            CookieManager.getInstance().flush()
            if (url != null && url.startsWith("https://lms.uoz.ac.ir/")) {
                if (url.contains("/Identity/Account/Login", ignoreCase = true)) {
                    // Login page shown (incl. website logout): the
                    // previous user's on-device data must not survive.
                    pendingClearHistoryAfterLogin = true
                    clearUserData()
                    styleLoginPage(view)
                } else {
                    CookieManager.getInstance().flush()
                    checkLoggedIn(view)
                    probeEndpointPaths(view)
                    preciseProbe(view)
                    if (autoProbeQueue.isNotEmpty() ||
                        (url ?: "").contains("/Student/")) {
                        // advance only while auto-probe running
                        if (autoProbeRunning) autoProbeNext(view)
                    }
                    extractUserData(view)
                    view.postDelayed({ extractUserData(view) }, 1800)
                    view.postDelayed({ extractUserData(view) }, 4500)
                }
            }
            if (audioOnly) applyAudioOnly()
        }

        override fun onReceivedSslError(
            view: WebView,
            handler: SslErrorHandler,
            error: SslError
        ) {
            handler.cancel()
            val cert = error.certificate
            val detail = "primaryError=${error.primaryError} url=${AppLog.redactUrl(error.url ?: "")} " +
                "subject=${cert?.issuedTo?.cName} issuer=${cert?.issuedBy?.cName} " +
                "valid=${cert?.validNotBeforeDate}..${cert?.validNotAfterDate}"
            AppLog.e("ssl", detail)
            AlertDialog.Builder(this@MainActivity)
                .setTitle("خطای گواهی امنیتی")
                .setMessage("گواهی سایت تأیید نشد و صفحه باز نشد.\n\n$detail\n\nجزئیات در لاگ ثبت شد؛ از دکمه «لاگ» می‌توانی بفرستی.")
                .setPositiveButton("باشه", null)
                .show()
        }

        override fun onRenderProcessGone(
            view: WebView,
            detail: RenderProcessGoneDetail
        ): Boolean {
            toast("صفحه از نو باز شد")
            recreate()
            return true
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            AppLog.e("net", "code=${error.errorCode} ${error.description} url=${AppLog.redactUrl(request.url.toString())} main=${request.isForMainFrame}")
            if (request.isForMainFrame) {
                toast("صفحه بارگذاری نشد؛ اینترنت را بررسی کن")
            }
        }
    }

    private fun buildWebChromeClient(): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress.progress = newProgress
            progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
        }

        // Never let page console output reach logcat: Adobe scripts may
        // log the join link, which carries a session value.
        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            val level = consoleMessage.messageLevel()
            if (level == ConsoleMessage.MessageLevel.WARNING ||
                level == ConsoleMessage.MessageLevel.ERROR
            ) {
                AppLog.w(
                    "console",
                    "$level ${consoleMessage.message()} " +
                        "@${AppLog.redactUrl(consoleMessage.sourceId() ?: "")}:" +
                        "${consoleMessage.lineNumber()}"
                )
            }
            return true
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingPermission === request) pendingPermission = null
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            customView = view
            customViewCallback = callback
            (window.decorView as ViewGroup).addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        override fun onHideCustomView() {
            customView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            customView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val host = request.origin?.host
            AppLog.i("perm", "request host=$host resources=${request.resources.joinToString()}")
            val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
            if (!wantsAudio || !UrlPolicy.mayUseMicrophone(host)) {
                request.deny()
                toast("میکروفن فقط برای سایت دانشگاه و کلاس اجازه دارد")
                return
            }
            pendingPermission?.deny()
            pendingPermission = null
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            } else {
                pendingPermission = request
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            }
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean {
            AppLog.d("popup", "onCreateWindow dialog=$isDialog gesture=$isUserGesture")
            if (!isUserGesture) return false
            val popup = WebView(this@MainActivity)
            popup.setBackgroundColor(cBg)
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    pv: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    val target = request.url.toString()
                    openWeb()
                    // route() loads/handles rewritten, external and
                    // blocked URLs; a plain trusted URL returns false
                    // and is loaded in the main WebView here.
                    if (!route(target, true) &&
                        !target.equals("about:blank", ignoreCase = true)
                    ) {
                        webView.loadUrl(target)
                    }
                    pv.destroy()
                    return true
                }
            }
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = popup
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = callback
            val intent = params.createIntent()
            return try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_FILE)
                true
            } catch (e: Exception) {
                fileChooserCallback = null
                false
            }
        }
    }

    /**
     * In-app download: the session cookie never leaves the app (the
     * system DownloadManager would need it handed over and follows
     * redirects to any host). Redirects are followed manually, only
     * to trusted https hosts, with a hard size cap.
     */
    private fun onDownload(
        url: String, userAgent: String, contentDisposition: String, mimeType: String
    ) {
        AppLog.i("download", "request ${AppLog.redactUrl(url)} mime=$mimeType")
        val host = try { Uri.parse(url).host } catch (e: Exception) { null }
        if (!url.startsWith("https://", ignoreCase = true) ||
            !UrlPolicy.isTrustedHost(host)
        ) {
            toast("دانلود فقط از سایت دانشگاه انجام می‌شود")
            return
        }
        val filename = DownloadPolicy.sanitiseFilename(
            URLUtil.guessFileName(url, contentDisposition, mimeType)
        )
        val mime = mimeType.ifBlank { "application/octet-stream" }
        toast("دانلود شروع شد")
        Thread {
            val saved = try {
                downloadToDownloads(url, userAgent, filename, mime)
            } catch (e: Exception) {
                AppLog.e("download", "failed: " + e.javaClass.simpleName)
                null
            }
            runOnUiThread {
                if (saved != null) toast("ذخیره شد: $saved")
                else toast("دانلود انجام نشد")
            }
        }.start()
    }

    /** Returns the saved filename, or null on any failure. */
    private fun downloadToDownloads(
        startUrl: String, userAgent: String, filename: String, mime: String
    ): String? {
        var current = startUrl
        var connection: HttpsURLConnection? = null
        var redirects = 0
        while (true) {
            val conn = URL(current).openConnection() as? HttpsURLConnection
                ?: return null
            connection = conn
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(current)?.let {
                conn.setRequestProperty("Cookie", it)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location") ?: return null
                conn.disconnect()
                if (++redirects > DownloadPolicy.MAX_REDIRECTS) return null
                val next = URL(URL(current), location).toString()
                if (!next.startsWith("https://", ignoreCase = true) ||
                    !UrlPolicy.isTrustedHost(
                        try { Uri.parse(next).host } catch (e: Exception) { null }
                    )
                ) {
                    AppLog.w("download", "redirect to untrusted host refused")
                    return null
                }
                current = next
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                return null
            }
            break
        }
        val conn = connection ?: return null
        try {
            if (conn.contentLengthLong > DownloadPolicy.MAX_DOWNLOAD_BYTES) {
                AppLog.w("download", "refused: larger than size cap")
                return null
            }
            val openSink: () -> Pair<java.io.OutputStream, (Boolean) -> Unit> =
                if (Build.VERSION.SDK_INT >= 29) {
                    { mediaStoreSink(filename, mime) }
                } else {
                    { appDownloadsSink(filename) }
                }
            val (output, finish) = try {
                openSink()
            } catch (e: Exception) {
                return null
            }
            var total = 0L
            try {
                conn.inputStream.use { input ->
                    output.use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > DownloadPolicy.MAX_DOWNLOAD_BYTES) {
                                throw IllegalStateException("download too large")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
            } catch (e: Exception) {
                finish(false)
                AppLog.e("download", "failed: " + e.javaClass.simpleName)
                return null
            }
            finish(true)
            AppLog.i("download", "saved bytes=$total")
            return filename
        } finally {
            conn.disconnect()
        }
    }

    /** API 29+: public Downloads via MediaStore, pending until done. */
    private fun mediaStoreSink(
        filename: String, mime: String
    ): Pair<java.io.OutputStream, (Boolean) -> Unit> {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
        ) ?: throw IllegalStateException("mediastore insert failed")
        val stream = contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("mediastore open failed")
        return stream to { success: Boolean ->
            if (success) {
                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                contentResolver.update(uri, done, null, null)
            } else {
                contentResolver.delete(uri, null, null)
            }
        }
    }

    /** Pre-API 29: app-specific Downloads dir, no storage permission. */
    private fun appDownloadsSink(
        filename: String
    ): Pair<java.io.OutputStream, (Boolean) -> Unit> {
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IllegalStateException("no external files dir")
        var file = java.io.File(dir, filename)
        var suffix = 1
        while (file.exists()) {
            val dot = filename.lastIndexOf('.')
            val renamed = if (dot > 0) {
                filename.substring(0, dot) + " (" + suffix + ")" +
                    filename.substring(dot)
            } else {
                filename + " (" + suffix + ")"
            }
            file = java.io.File(dir, renamed)
            suffix++
        }
        return java.io.FileOutputStream(file) to { success: Boolean ->
            if (!success) file.delete()
        }
    }


    // Direct data fetch (owner direction): call the site's own data
    // endpoints with the session cookie instead of showing web pages.
    // Logs status/counts only, never bodies or cookies.
    private fun directFetchCourses() {
        Thread {
            try {
                val url = java.net.URL("https://lms.uoz.ac.ir/Student/Course/_Grid")
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15000
                conn.readTimeout = 20000
                CookieManager.getInstance().getCookie(url.toString())
                    ?.let { conn.setRequestProperty("Cookie", it) }
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty(
                    "Content-Type", "application/x-www-form-urlencoded"
                )
                conn.outputStream.write("pageIndex=1".toByteArray())
                val code = conn.responseCode
                AppLog.i("direct", "Course status=" + code)
                if (code != 200) return@Thread
                val html = conn.inputStream.bufferedReader().readText()
                if (html.contains("type=\"password\"")) {
                    AppLog.w("direct", "session expired")
                    return@Thread
                }
                val courses = parseCourseRows(html)
                AppLog.i("direct", "Course parsed=" + courses.size)
                if (courses.isNotEmpty()) {
                    runOnUiThread {
                        if (storeExtractedCourses(courses, true)) renderContent()
                    }
                }
            } catch (e: Exception) {
                AppLog.w("direct", "fetch failed " + e.javaClass.simpleName)
            }
        }.start()
    }

    private fun parseCourseRows(html: String): List<Course> {
        val out = mutableListOf<Course>()
        val rowRe = Regex("(?is)<tr[^>]*>(.*?)</tr>")
        val cellRe = Regex("(?is)<t[dh][^>]*>(.*?)</t[dh]>")
        val tagRe = Regex("(?s)<[^>]+>")
        for (row in rowRe.findAll(html)) {
            val cells = cellRe.findAll(row.groupValues[1]).map {
                android.text.Html.fromHtml(
                    it.groupValues[1].replace(tagRe, " ")
                ).toString().replace(Regex("\\s+"), " ").trim()
            }.toList()
            val courseCell = cells.firstOrNull {
                Regex("\\(\\d{5,}\\)").containsMatchIn(it)
            } ?: continue
            val code = Regex("\\((\\d{5,})\\)").find(courseCell)
                ?.groupValues?.get(1) ?: ""
            val name = courseCell.replace(Regex("\\(\\d+\\)"), "").trim()
            val id = cells.firstOrNull { it.matches(Regex("\\d{1,6}")) } ?: code
            val term = cells.firstOrNull {
                it.contains("ترم") || it.matches(Regex("1[34]\\d{2}.*"))
            } ?: ""
            val teacher = cells.lastOrNull {
                it.isNotBlank() && it != courseCell && it != id &&
                    it != term && !it.contains("دانشکده") &&
                    !it.contains("مرکز") && it.length in 3..40
            } ?: ""
            if (name.isNotBlank()) out.add(
                Course(id = id, name = name, kind = "theory", icon = "book",
                    tone = "green", teacher = teacher, code = code, term = term,
                    url = "https://lms.uoz.ac.ir/Student/Course/Detail/" + id)
            )
        }
        return out.distinctBy { it.code.ifBlank { it.id } }
    }


    // Direct fetch of every section's data endpoint; rows stored on-device
    // and rendered natively. Logs status/counts only.
    private fun directFetchAllSections() {
        val sections = listOf(
            "sessions" to "/Student/OnlineClass/_Grid",
            "assignments" to "/Student/HomeWork/_Grid",
            "exams" to "/Student/Match/_Grid",
            "grades" to "/Student/Evaluation/_Grid",
            "notices" to "/Student/UserNotice/_Grid",
            "inbox" to "/Student/Inbox/_Grid"
        )
        Thread {
            for ((key, path) in sections) {
                try {
                    val url = java.net.URL("https://lms.uoz.ac.ir" + path)
                    val conn = url.openConnection() as java.net.HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 15000
                    conn.readTimeout = 20000
                    CookieManager.getInstance().getCookie(url.toString())
                        ?.let { conn.setRequestProperty("Cookie", it) }
                    conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty(
                        "Content-Type", "application/x-www-form-urlencoded"
                    )
                    val body = when (key) {
                        "sessions" -> "from=&to=&pageIndex=1"
                        "notices" -> "pageIndex=1&title="
                        else -> "pageIndex=1"
                    }
                    conn.outputStream.write(body.toByteArray())
                    val code = conn.responseCode
                    AppLog.i("direct", key + " status=" + code)
                    if (code != 200) continue
                    val html = conn.inputStream.bufferedReader().readText()
                    if (html.contains("type=\"password\"")) {
                        AppLog.w("direct", key + " session expired"); continue
                    }
                    val rows = parseGenericRows(html)
                    AppLog.i("direct", key + " rows=" + rows.size)
                    if (rows.isNotEmpty()) {
                        prefs().edit().putString(
                            "rows_" + key,
                            rows.joinToString("\n") { Uri.encode(it) }
                        ).apply()
                    }
                } catch (e: Exception) {
                    AppLog.w("direct", key + " failed " + e.javaClass.simpleName)
                }
            }
            runOnUiThread { renderContent() }
        }.start()
    }

    private fun parseGenericRows(html: String): List<String> {
        val out = mutableListOf<String>()
        val rowRe = Regex("(?is)<tr[^>]*>(.*?)</tr>")
        val cellRe = Regex("(?is)<td[^>]*>(.*?)</td>")
        val tagRe = Regex("(?s)<[^>]+>")
        for (row in rowRe.findAll(html)) {
            val cells = cellRe.findAll(row.groupValues[1]).map {
                android.text.Html.fromHtml(it.groupValues[1].replace(tagRe, " "))
                    .toString().replace(Regex("\\s+"), " ").trim()
            }.filter { it.isNotBlank() }.toList()
            if (cells.size >= 2) out.add(cells.joinToString(" · "))
            if (out.size >= 60) break
        }
        return out
    }

    private fun sectionRows(key: String): List<String> {
        val raw = prefs().getString("rows_" + key, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lines().map { Uri.decode(it) }
    }


    // Precise endpoint probe (Claude-designed, owner-approved): hooks XHR,
    // replays bindTable(1), logs only paths, field/header names, status,
    // response shape. Never values, bodies, cookies or personal data.
    private fun preciseProbe(view: WebView) {
        val js = """
            (() => {
              window.__probe = [];
              if (window.__hooked) return; window.__hooked = true;
              const mask = s => String(s).replace(/[0-9a-f]{8}-[0-9a-f-]{27}/gi,'{id}').replace(/\d+/g,'{n}');
              const path = u => { try { const x = new URL(u, location.href);
                if (!/^https?:${'$'}/.test(x.protocol)) return x.protocol;
                return x.origin === location.origin ? mask(x.pathname) : x.host; } catch { return '?'; } };
              const keys = b => {
                if (b == null) return [];
                if (typeof b === 'string' && /^\s*[\[{]/.test(b))
                  try { return Object.keys(JSON.parse(b)).map(mask); } catch { return ['unreadable']; }
                if (typeof b === 'string' || b instanceof FormData || b instanceof URLSearchParams)
                  return [...new Set([...new URLSearchParams(b).keys()].map(mask))];
                return ['other'];
              };
              const shape = (text, type) => {
                if (type.includes('json')) try { const j = JSON.parse(text), o = Array.isArray(j) ? j[0] : j;
                  return { array: Array.isArray(j), keys: o && typeof o === 'object' ? Object.keys(o).map(mask) : [] };
                } catch { return 'bad json'; }
                const t = document.createElement('template'); t.innerHTML = text;
                const all = sel => [...t.content.querySelectorAll(sel)];
                return { rows: all('tr').length, headers: all('thead th').map(e => e.textContent.trim()),
                  actions: [...new Set(all('a,button,form,[onclick],[data-page]').map(e => {
                    const u = e.getAttribute('href') || e.getAttribute('action');
                    const fn = (e.getAttribute('onclick') || '').match(/^\s*[A-Za-z_.]+/);
                    return [e.tagName, e.getAttributeNames().join(' '), u ? path(u) : '', fn ? fn[0] : ''].join('|');
                  }))] };
              };
              const X = XMLHttpRequest.prototype, { open, send, setRequestHeader } = X;
              X.open = function (m, u, ...r) {
                this._p = { m, p: path(u), h: [], query: [...new URL(u, location.href).searchParams.keys()].map(mask) };
                return open.call(this, m, u, ...r);
              };
              X.setRequestHeader = function (n, v) { this._p && this._p.h.push(n); return setRequestHeader.call(this, n, v); };
              X.send = function (b) {
                const pr = this._p;
                if (pr) { pr.body = keys(b); this.addEventListener('loadend', () => {
                  pr.status = this.status;
                  pr.type = (this.getResponseHeader('content-type') || '').split(';')[0];
                  if (['', 'text'].includes(this.responseType)) pr.shape = shape(this.responseText, pr.type);
                  window.__probe.push(pr);
                }); }
                return send.call(this, b);
              };
            })()
        """.trimIndent()
        view.evaluateJavascript(js) {
            view.evaluateJavascript(
                "window.bindTable && window.bindTable(1)", null
            )
            view.postDelayed({
                view.evaluateJavascript("JSON.stringify(window.__probe)") { result ->
                    AppLog.i("probe2", (result ?: "null").take(3500))
                }
            }, 5000)
        }
    }


    // Auto-probe: visit every section once, probe logs each, toast at end.
    private val autoProbeQueue = mutableListOf<String>()
    private var autoProbeRunning = false
    private fun startAutoProbe() {
        autoProbeQueue.clear()
        autoProbeQueue.addAll(listOf(
            "/Student/Course", "/Student/OnlineClass", "/Student/HomeWork",
            "/Student/Match", "/Student/Evaluation", "/Student/Calendar",
            "/Student/UserNotice", "/Student/Inbox"
        ))
        autoProbeRunning = true
        AppLog.i("autoprobe", "start sections=" + autoProbeQueue.size)
        openWeb("https://lms.uoz.ac.ir" + autoProbeQueue.removeAt(0))
    }
    private fun autoProbeNext(view: WebView) {
        if (autoProbeQueue.isEmpty()) {
            autoProbeRunning = false
            AppLog.i("autoprobe", "done")
            android.widget.Toast.makeText(
                this, "کاوش همهٔ بخش‌ها ثبت شد ✅ لاگ رو بفرست",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val next = autoProbeQueue.removeAt(0)
        AppLog.i("autoprobe", "next " + next)
        view.postDelayed({
            view.loadUrl("https://lms.uoz.ac.ir" + next)
        }, 6000)
    }

    private fun prefs() = getSharedPreferences("app", MODE_PRIVATE)

    /**
     * Courses extracted from the signed-in user's own LMS dashboard.
     * Stored only on this device, per user; nothing is built into the app.
     */
    private fun extractedCourses(): List<Course> {
        // Older builds stored menu links as courses; only trust data that
        // came from the classes table/text parser (timestamped).
        if (prefs().getLong(KEY_TABLE_SYNCED_AT, 0L) == 0L) return emptyList()
        val raw = prefs().getString(KEY_COURSES, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size < 2) null else Course(
                id = Uri.decode(parts[1]),
                name = Uri.decode(parts[0]),
                kind = "theory",
                icon = "book",
                tone = "green",
                teacher = Uri.decode(parts.getOrElse(2) { "" }),
                code = Uri.decode(parts.getOrElse(3) { "" }),
                term = Uri.decode(parts.getOrElse(4) { "" }),
                url = Uri.decode(parts.getOrElse(5) { "" })
            )
        }
    }

    private fun sectionUrl(key: String): String =
        prefs().getString("section_" + key, "") ?: ""

    private var triedClassesSync = false

    private fun storeExtractedCourses(
        courses: List<Course>,
        dashboardLike: Boolean
    ): Boolean {
        val deduped = courses.distinctBy { course ->
            if (course.url.isNotBlank()) {
                ExtractionPolicy.dedupeKey(course.url)
            } else {
                "id:" + course.id
            }
        }
        if (!ExtractionPolicy.mayReplaceCourses(
                deduped.size, extractedCourses().size, dashboardLike
            )
        ) {
            AppLog.i(
                "extract",
                "kept stored courses; new=" + deduped.size +
                    " dashboardLike=" + dashboardLike
            )
            return false
        }
        val raw = deduped.joinToString("\n") {
            listOf(it.name, it.id, it.teacher, it.code, it.term, it.url)
                .joinToString("\t") { field -> Uri.encode(field) }
        }
        prefs().edit().putString(KEY_COURSES, raw)
            .putLong(KEY_TABLE_SYNCED_AT, System.currentTimeMillis()).apply()
        Schedule.courses = deduped
        return true
    }

    /**
     * Reads the signed-in dashboard's own DOM (headings, links, greeting)
     * to learn this user's name and courses. Runs inside the WebView on
     * the university site only; the password is never seen or stored.
     */
    private fun extractUserData(view: WebView) {
        val pageUrl = view.url ?: return
        if (!pageUrl.startsWith("https://lms.uoz.ac.ir/") ||
            pageUrl.contains("/Identity/Account/Login", ignoreCase = true)
        ) {
            return
        }
        val epoch = sessionEpoch
        val dashboardLike = ExtractionPolicy.isDashboardLike(
            pageUrl, sectionUrl("classes"),
            prefs().getString(KEY_DASHBOARD_URL, "") ?: ""
        )
        val js = """
            (function(){
              var links=[];
              document.querySelectorAll('a[href]').forEach(function(a){
                var t=(a.innerText||'').trim().replace(/\s+/g,' ');
                if(t && a.href.indexOf(location.origin)===0 && links.length<250)
                  links.push({t:t,h:a.href});
              });
              var rows=[];
              document.querySelectorAll('table tr,[role=row],.row,[class*=row]').forEach(function(tr){
                var cells=[];
                tr.querySelectorAll('td,th,[role=cell],div,span').forEach(function(td){
                  cells.push((td.innerText||'').trim().replace(/\s+/g,' '));
                });
                var a=tr.querySelector('a[href]');
                if(cells.length>=4 && rows.length<80)
                  rows.push({cells:cells,href:a?a.href:''});
              });
              var headerText='';
              document.querySelectorAll(
                'header,nav,[class*=header i],[class*=navbar i],' +
                '[class*=topbar i],[class*=user i]'
              ).forEach(function(el){
                if(headerText.length<600)
                  headerText+=(el.innerText||'')+'\n';
              });
              var hasLogout=!!document.querySelector(
                'a[href*="logout" i],a[href*="logoff" i],' +
                'a[href*="signout" i],form[action*="logout" i],' +
                'form[action*="logoff" i],form[action*="signout" i]');
              if(!hasLogout){
                document.querySelectorAll('a,button').forEach(function(el){
                  var t=(el.innerText||'').trim();
                  if(t==='خروج'||t==='خروج از حساب') hasLogout=true;
                });
              }
              var xhr=[];
              try{
                performance.getEntriesByType('resource').forEach(function(e){
                  if(e.initiatorType==='fetch'||e.initiatorType==='xmlhttprequest'){
                    try{
                      var p=new URL(e.name).pathname;
                      if(p.indexOf('/Identity/')!==0 && xhr.indexOf(p)<0 && xhr.length<30)
                        xhr.push(p);
                    }catch(_){}
                  }
                });
              }catch(_){}
              return JSON.stringify({
                hasLogout:hasLogout,
                xhr:xhr,
                headerText:headerText.slice(0,600),
                text:(document.body?document.body.innerText:'').slice(0,6000),
                links:links,
                rows:rows
              });
            })();
        """.trimIndent()
        view.evaluateJavascript(js) { result ->
            if (epoch != sessionEpoch) return@evaluateJavascript
            try {
                val json = org.json.JSONObject(
                    org.json.JSONTokener(result).nextValue() as String
                )
                val text = json.optString("text")
                if (!json.optBoolean("hasLogout")) {
                    if (text.contains("اخبار") && webOpen &&
                        prefs().getBoolean(KEY_LOGGED_IN, false)
                    ) {
                        // Public news home: session expired. Clear the
                        // previous user, then go to login.
                        pendingClearHistoryAfterLogin = true
                        clearUserData()
                        view.loadUrl(LOGIN_URL)
                    }
                    // Not a confirmed signed-in page: store nothing
                    // and keep previous data.
                    return@evaluateJavascript
                }
                val edit = prefs().edit().putBoolean(KEY_LOGGED_IN, true)
                if (dashboardLike) {
                    ExtractionPolicy.safeStoredUrl(pageUrl)?.let {
                        edit.putString(KEY_DASHBOARD_URL, it)
                    }
                }
                edit.apply()
                // Diagnostics for the data layer (paths only, no query,
                // no join/session/token paths): which menu routes and
                // XHR endpoints the signed-in page actually uses.
                if (dashboardLike) {
                    val menuPaths = mutableSetOf<String>()
                    val linksArr = json.optJSONArray("links")
                    if (linksArr != null) {
                        for (i in 0 until linksArr.length()) {
                            val path = ExtractionPolicy.pathOf(
                                linksArr.optJSONObject(i)?.optString("h") ?: ""
                            )
                            val lower = path.lowercase()
                            if (path.isNotBlank() && path != "/" &&
                                !lower.contains("join") &&
                                !lower.contains("session") &&
                                !lower.contains("token") &&
                                !lower.startsWith("/identity/")
                            ) menuPaths.add(path)
                        }
                    }
                    val xhrArr = json.optJSONArray("xhr")
                    val xhrPaths = mutableListOf<String>()
                    if (xhrArr != null) {
                        for (i in 0 until xhrArr.length()) {
                            xhrPaths.add(xhrArr.optString(i))
                        }
                    }
                    AppLog.i(
                        "routes",
                        "page=" + ExtractionPolicy.pathOf(pageUrl) +
                            " menu=" + menuPaths.take(40).joinToString(",") +
                            " xhr=" + xhrPaths.joinToString(",")
                    )
                }
                if (pendingClearHistoryAfterLogin) {
                    pendingClearHistoryAfterLogin = false
                    view.clearHistory()
                }
                // Name only from header/nav greeting, never free
                // body text (announcements mention other names).
                val nameMatch = Regex(
                    "(?:سلام|خوش آمدید|خوش‌آمدید)[،, ]+([^\n]{2,40})"
                ).find(json.optString("headerText"))
                if (nameMatch != null) {
                    val name = ExtractionPolicy.cleanStudentName(
                        nameMatch.groupValues[1]
                    )
                    if (name != null) {
                        prefs().edit().putString(KEY_NAME, name).apply()
                    }
                }
                // Railine "کلاس ها" table: شناسه | مرکز/دانشکده | ترم |
                // درس (نام + کد) | زیرگروه | مدرس — in DOM order either way,
                // so anchor on the numeric id and the (code) in the name.
                val rows = json.optJSONArray("rows")
                if (rows != null) {
                    val fromTable = mutableListOf<Course>()
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        val cellsJson = row.optJSONArray("cells") ?: continue
                        val cells = (0 until cellsJson.length())
                            .map { cellsJson.optString(it).trim() }
                        if (cells.size < 5) continue
                        val idCell = cells.firstOrNull { it.all { c -> c.isDigit() } && it.length in 3..8 }
                            ?: continue
                        val nameCell = cells.firstOrNull { it.contains("(") && it.contains(")") }
                            ?: continue
                        val code = Regex("\\((\\d+[^)]*)\\)").find(nameCell)
                            ?.groupValues?.get(1)?.trim() ?: ""
                        val name = nameCell.substringBefore("(").trim()
                        if (name.isBlank()) continue
                        val others = cells.filter {
                            it != idCell && it != nameCell && it.isNotBlank()
                        }
                        val term = others.firstOrNull {
                            it.all { c -> c.isDigit() } && it.length == 4
                        } ?: ""
                        val teacher = others.lastOrNull {
                            it != term && !it.all { c -> c.isDigit() } &&
                                !it.contains("علوم") && it.length in 3..40
                        } ?: ""
                        fromTable.add(
                            Course(
                                id = idCell, name = name, kind = "theory",
                                icon = "book", tone = "green",
                                teacher = teacher, code = code, term = term,
                                url = ExtractionPolicy.safeStoredUrl(
                                    row.optString("href")
                                )?.takeIf {
                                    it.startsWith("https://lms.uoz.ac.ir/")
                                } ?: ""
                            )
                        )
                    }
                    if (fromTable.isNotEmpty() &&
                        (dashboardLike || extractedCourses().isEmpty())
                    ) {
                        if (storeExtractedCourses(fromTable, dashboardLike)) {
                            AppLog.i("extract", "table courses=" + fromTable.size)
                            if (!webOpen) renderContent()
                        }
                        return@evaluateJavascript
                    }
                }
                val sectionTitles = mapOf(
                    "کلاس ها" to "classes", "کلاس‌ها" to "classes",
                    "جلسات آنلاین" to "sessions", "تکالیف" to "assignments",
                    "آزمون ها" to "exams", "آزمون‌ها" to "exams",
                    "ارزیابی ها" to "grades", "ارزیابی‌ها" to "grades",
                    "تقویم" to "calendar"
                )
                val allLinks = json.optJSONArray("links")
                if (allLinks != null) {
                    val edit = prefs().edit()
                    val seenPaths = mutableSetOf<String>()
                    for (i in 0 until allLinks.length()) {
                        val item = allLinks.optJSONObject(i) ?: continue
                        val key = sectionTitles[item.optString("t").trim()] ?: continue
                        val href = ExtractionPolicy.safeStoredUrl(
                            item.optString("h")
                        ) ?: continue
                        if (!href.startsWith("https://lms.uoz.ac.ir/")) continue
                        if (!seenPaths.add(ExtractionPolicy.dedupeKey(href))) {
                            continue
                        }
                        edit.putString("section_" + key, href)
                    }
                    edit.apply()
                }
                if (extractedCourses().isEmpty() && !triedClassesSync && !webOpen) {
                    val classes = sectionUrl("classes")
                    if (classes.isNotBlank()) {
                        triedClassesSync = true
                        AppLog.i("extract", "background classes sync")
                        view.loadUrl(classes)
                        return@evaluateJavascript
                    }
                }
                // Fallback: parse the page text itself. Course lines look
                // like "نام درس (1612801)"; teacher/term sit on nearby lines.
                if (extractedCourses().isEmpty()) {
                    val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
                    val fromText = mutableListOf<Course>()
                    val codeRegex = Regex("\\((\\d{6,})\\)")
                    for (i in lines.indices) {
                        val match = codeRegex.find(lines[i]) ?: continue
                        val name = lines[i].substringBefore("(").trim()
                            .ifBlank { lines.getOrElse(i - 1) { "" } }
                        if (name.length !in 3..60) continue
                        val window = lines.subList(
                            maxOf(0, i - 4), minOf(lines.size, i + 5)
                        )
                        val term = window.firstOrNull {
                            it.all { c -> c.isDigit() } && it.length == 4
                        } ?: ""
                        val id = window.firstOrNull {
                            it.all { c -> c.isDigit() } && it.length in 3..8 && it != term
                        } ?: match.groupValues[1]
                        val teacher = window.lastOrNull {
                            it != lines[i] && it != name && it != term && it != id &&
                                !it.all { c -> c.isDigit() } && !it.contains("علوم") &&
                                !it.contains("دانشکده") && it.length in 3..40 &&
                                codeRegex.find(it) == null
                        } ?: ""
                        if (fromText.none { it.code == match.groupValues[1] }) {
                            fromText.add(
                                Course(
                                    id = id, name = name, kind = "theory",
                                    icon = "book", tone = "green",
                                    teacher = teacher,
                                    code = match.groupValues[1], term = term
                                )
                            )
                        }
                    }
                    if (fromText.isNotEmpty() &&
                        (dashboardLike || extractedCourses().isEmpty())
                    ) {
                        if (storeExtractedCourses(fromText, dashboardLike)) {
                            AppLog.i("extract", "text courses=" + fromText.size)
                            if (!webOpen) renderContent()
                        }
                        return@evaluateJavascript
                    }
                }
            } catch (e: Exception) {
                AppLog.e("extract", "failed: " + e.javaClass.simpleName)
            }
        }
    }

    /** Dark-green/gold styling for Railine's own login page. Cosmetic only:
     *  fields and the password are untouched and never read. */
    private fun styleLoginPage(view: WebView) {
        val css = """
            html,body{background:#050807 !important;color:#F3F5F2 !important}
            header,nav,footer,.navbar,[class*=header],[class*=footer],[class*=nav]{
              background:#0B1210 !important;color:#F3F5F2 !important;
              border-color:rgba(255,255,255,.08) !important}
            .card,[class*=card],form,[class*=login],[class*=Login]{
              background:#14231D !important;color:#F3F5F2 !important;
              border:1px solid rgba(255,255,255,.08) !important;border-radius:24px !important}
            input,select,textarea{background:#0B1210 !important;color:#F3F5F2 !important;
              border:1px solid rgba(255,255,255,.16) !important;border-radius:14px !important}
            input::placeholder{color:#9DB3A8 !important;opacity:1 !important}
            .input-group-text,[class*=input-group]>span,[class*=addon]{
              background:#1C3328 !important;color:#F3B83F !important;
              border-color:rgba(255,255,255,.12) !important}
            button[type=submit],input[type=submit],.btn-primary{
              background:#F3B83F !important;color:#2A1D03 !important;
              border:none !important;border-radius:14px !important;font-weight:700 !important}
            .nav-tabs .nav-link,.nav-pills .nav-link,[role=tab]{
              background:#1C3328 !important;color:#F3F5F2 !important;border:none !important}
            a{color:#F3B83F !important}
            label,span,p,h1,h2,h3,h4,small{color:#E7EDE9 !important}
            img{filter:none !important}
        """.trimIndent().replace('\n', ' ')
        val remember = "(function(){var c=document.querySelector(" +
            "'input[type=checkbox][name*=RememberMe i],input[type=checkbox][id*=RememberMe i]');" +
            "if(c&&!c.checked){c.click();}})();"
        view.evaluateJavascript(remember, null)
        val js = "(function(){var s=document.createElement('style');" +
            "s.textContent=" + org.json.JSONObject.quote(css) + ";" +
            "document.head.appendChild(s);})();"
        view.evaluateJavascript(js, null)
    }

    // First run (or after logout): straight to login. Once logged in,
    // open the dashboard directly; if the session expired the server
    // redirects back to login on its own.
    private fun startUrl(): String =
        if (prefs().getBoolean(KEY_LOGGED_IN, false)) {
            // Never the site root: that is the public news home, not
            // the student dashboard (Claude research, 2026-12-14).
            prefs().getString(KEY_DASHBOARD_URL, "")
                ?.takeIf { it.isNotBlank() && ExtractionPolicy.pathOf(it) != "/" }
                ?: DASHBOARD_URL
        } else LOGIN_URL

    private fun showLog() {
        val text = TextView(this).apply {
            text = AppLog.dump().ifEmpty { "(لاگ خالی است)" }
            textSize = 11f
            setPadding(24, 24, 24, 24)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this)
            .setTitle("لاگ برنامه")
            .setView(scroll)
            .setPositiveButton("کپی") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("lms-client log", AppLog.dump()))
                toast("لاگ کپی شد")
            }
            .setNeutralButton("اشتراک‌گذاری") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "lms-client log")
                    putExtra(Intent.EXTRA_TEXT, AppLog.dump())
                }
                startActivity(Intent.createChooser(send, "ارسال لاگ"))
            }
            .setNegativeButton("پاک کن") { _, _ -> AppLog.clear() }
            .show()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** Applies UrlPolicy to a navigation. Returns true when handled here. */
    private fun route(url: String, hasGesture: Boolean): Boolean {
        return when (val decision = UrlPolicy.decide(url)) {
            is UrlPolicy.Decision.LoadInApp -> {
                if (decision.url != url) webView.loadUrl(decision.url)
                decision.url != url
            }
            is UrlPolicy.Decision.OpenExternal -> {
                if (hasGesture) {
                    AlertDialog.Builder(this)
                        .setMessage("این لینک بیرون از سایت دانشگاه است. در مرورگر باز شود؟")
                        .setPositiveButton("باز کن") { _, _ ->
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(decision.url)))
                            } catch (e: Exception) {
                                toast("مرورگری برای باز کردن لینک پیدا نشد")
                            }
                        }
                        .setNegativeButton("نه", null)
                        .show()
                }
                true
            }
            UrlPolicy.Decision.PassThrough -> false
            UrlPolicy.Decision.Block -> {
                toast("این لینک داخل اپ باز نمی‌شود")
                true
            }
        }
    }

    private fun confirmIfInClass(action: () -> Unit) {
        val host = try { Uri.parse(webView.url ?: "").host } catch (e: Exception) { null }
        if (host != null && host != "lms.uoz.ac.ir" && UrlPolicy.isTrustedHost(host)) {
            AlertDialog.Builder(this)
                .setMessage("ممکن است از کلاس بیرون بیفتی. ادامه می‌دهی؟")
                .setPositiveButton("بله") { _, _ -> action() }
                .setNegativeButton("نه", null)
                .show()
        } else {
            action()
        }
    }

    private fun applyAudioOnly() {
        val js = if (audioOnly) {
            """
            (function(){
              var s=document.getElementById('uoz-audio-only');
              if(!s){s=document.createElement('style');s.id='uoz-audio-only';
                s.textContent='video{visibility:hidden !important;height:0 !important;}';
                document.head.appendChild(s);}
            })();
            """.trimIndent()
        } else {
            "(function(){var s=document.getElementById('uoz-audio-only');if(s)s.remove();})();"
        }
        webView.evaluateJavascript(js, null)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                pendingPermission?.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            } else {
                pendingPermission?.deny()
                toast("بدون اجازه میکروفن نمی‌توانی در کلاس صحبت کنی")
            }
            pendingPermission = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE) {
            val uris = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            fileChooserCallback?.onReceiveValue(uris)
            fileChooserCallback = null
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            customView != null -> onHideCustomViewFromBack()
            webOpen && webView.canGoBack() -> confirmIfInClass { webView.goBack() }
            webOpen -> closeWeb()
            currentTab == "course" -> showTab("lessons")
            currentTab != "home" -> showTab("home")
            else -> super.onBackPressed()
        }
    }

    private fun onHideCustomViewFromBack() {
        customView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val LOGIN_URL =
            "https://lms.uoz.ac.ir/Identity/Account/Login?returnUrl=%2FStudent%2FDashboard"
        private const val DASHBOARD_URL = "https://lms.uoz.ac.ir/Student/Dashboard"
        private const val CLASS_URL = "https://lms.uoz.ac.ir/Student/OnlineClass"
        private const val KEY_LOGGED_IN = "loggedInOnce"
        private const val KEY_ACCENT = "accentColor"
        private const val KEY_FONT = "fontScale"
        private const val KEY_LAYOUT = "homeLayout"
        private const val KEY_PUSH = "pushEnabled"
        private const val KEY_NAME = "studentName"
        private const val KEY_COURSES = "extractedCourses"
        private const val KEY_TABLE_SYNCED_AT = "tableSyncedAt"
        private const val KEY_DASHBOARD_URL = "dashboardUrl"
        private const val KEY_REMIND_ASSIGN = "remindAssignment"
        private const val KEY_REMIND_CLASS = "remindClass"
        private const val REQ_MIC = 1001
        private const val REQ_FILE = 1002
    }
}
