package com.almassa.tounsia

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.Toast
import android.animation.ValueAnimator
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.drawerlayout.widget.DrawerLayout
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.navigation.NavigationView
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var navView: NavigationView
    private lateinit var toolbar: Toolbar
    private lateinit var offlineView: android.widget.LinearLayout

    // نافذة منبثقة لفتح روابط window.open() (مواقع الإعلانات) دون إغلاق صفحة المهمة الأصلية
    private lateinit var popupContainer: android.widget.FrameLayout
    private var popupWebView: WebView? = null
    private lateinit var popupProgressBar: ProgressBar
    private lateinit var popupCloseButton: android.widget.Button
    private var popupCountdownTimer: android.os.CountDownTimer? = null
    private val popupCloseDefaultText = "✕  إغلاق هذه النافذة والعودة للمهمة"

    private val startUrl = "https://almassa.free.nf/"

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageUri: Uri? = null
    private var backPressedOnce = false

    // --- أذونات الكاميرا (لازمة عند رفع صورة إثبات المهمة عبر الكاميرا مباشرة) ---
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) openFileChooser() else {
                Toast.makeText(this, getString(R.string.permission_needed), Toast.LENGTH_SHORT).show()
                filePathCallback?.onReceiveValue(null)
                filePathCallback = null
            }
        }

    // --- نتيجة اختيار الملف (كاميرا أو معرض) ---
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            var results: Array<Uri>? = null
            if (result.resultCode == RESULT_OK) {
                val data = result.data
                if (data?.dataString != null) {
                    results = arrayOf(Uri.parse(data.dataString))
                } else if (data?.clipData != null) {
                    val clip = data.clipData!!
                    results = Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                } else if (cameraImageUri != null) {
                    results = arrayOf(cameraImageUri!!)
                }
            } else if (cameraImageUri != null) {
                // ألغيت الكاميرا لكن ربما كانت هناك صورة محفوظة مسبقاً؛ لا شيء هنا
            }
            filePathCallback?.onReceiveValue(results)
            filePathCallback = null
            cameraImageUri = null
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        progressBar = findViewById(R.id.progressBar)
        offlineView = findViewById(R.id.offlineView)
        drawerLayout = findViewById(R.id.drawerLayout)
        navView = findViewById(R.id.navView)
        toolbar = findViewById(R.id.toolbar)
        popupContainer = findViewById(R.id.popupContainer)
        popupProgressBar = findViewById(R.id.popupProgressBar)
        popupCloseButton = findViewById(R.id.popupCloseButton)
        popupCloseButton.setOnClickListener { closePopup() }

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(true)
        title = getString(R.string.app_name)

        val drawerToggle = ActionBarDrawerToggle(
            this, drawerLayout, toolbar,
            R.string.app_name, R.string.app_name
        )
        drawerLayout.addDrawerListener(drawerToggle)
        drawerToggle.syncState()

        navView.setNavigationItemSelectedListener { item -> onNavItemSelected(item) }
        showAppVersionInNavHeader()

        findViewById<android.widget.Button>(R.id.retryButton).setOnClickListener {
            offlineView.visibility = android.view.View.GONE
            webView.visibility = android.view.View.VISIBLE
            webView.reload()
        }

        setupWebView()
        setupEdgeSwipeBack()
        askNotificationPermissionIfNeeded()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            val openPage = intent.getStringExtra("open_page")
            webView.loadUrl(if (!openPage.isNullOrBlank()) "https://almassa.free.nf/?page=$openPage" else startUrl)
        }

        onBackPressedDispatcher.addCallback(this) {
            if (popupContainer.visibility == android.view.View.VISIBLE) {
                if (popupWebView?.canGoBack() == true) popupWebView?.goBack() else closePopup()
            } else if (drawerLayout.isDrawerOpen(androidx.core.view.GravityCompat.START)) {
                drawerLayout.closeDrawer(androidx.core.view.GravityCompat.START)
            } else if (webView.canGoBack()) {
                webView.goBack()
            } else if (!backPressedOnce) {
                backPressedOnce = true
                Toast.makeText(this@MainActivity, getString(R.string.exit_confirm), Toast.LENGTH_SHORT).show()
                webView.postDelayed({ backPressedOnce = false }, 2000)
            } else {
                finish()
            }
        }
    }

    /** يعرض رقم إصدار التطبيق الحالي في رأس القائمة الجانبية، لمعرفة أي نسخة مثبّتة فعلياً */
    private fun showAppVersionInNavHeader() {
        try {
            val versionName = packageManager.getPackageInfo(packageName, 0).versionName
            navView.getHeaderView(0)?.findViewById<android.widget.TextView>(R.id.navAppVersion)?.text =
                "الإصدار $versionName"
        } catch (e: Exception) {
            // لا شيء
        }
    }

    /** يحوّل كل عنصر في القائمة الجانبية إلى الصفحة المقابلة له على الموقع */
    private fun onNavItemSelected(item: MenuItem): Boolean {
        val slug = when (item.itemId) {
            R.id.nav_home -> "home"
            R.id.nav_login -> "login"
            R.id.nav_register -> "register"
            R.id.nav_dashboard -> "dashboard"
            R.id.nav_tasks -> "tasks"
            R.id.nav_orders -> "orders"
            R.id.nav_wallet -> "wallet"
            R.id.nav_accounts -> "accounts"
            R.id.nav_profile -> "profile"
            R.id.nav_my_tasks -> "my_tasks"
            R.id.nav_review -> "review"
            R.id.nav_messages -> "messages"
            R.id.nav_tickets -> "tickets"
            R.id.nav_referral -> "referral"
            R.id.nav_admin -> "admin"
            R.id.nav_services -> "services"
            R.id.nav_payouts -> "payouts"
            R.id.nav_news -> "news"
            R.id.nav_faq -> "faq"
            R.id.nav_logout -> "logout"
            else -> null
        }
        if (slug != null) {
            webView.loadUrl("https://almassa.free.nf/?page=$slug")
        }
        drawerLayout.closeDrawer(androidx.core.view.GravityCompat.START)
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val s: WebSettings = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.setSupportZoom(false)
        s.builtInZoomControls = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.mediaPlaybackRequiresUserGesture = false
        s.userAgentString = s.userAgentString + " AlmassaApp/1.0"
        // لدعم روابط window.open() (مثل مواقع الإعلانات التي يجب أن تفتح في نافذة منفصلة
        // بينما تبقى صفحة المهمة الأصلية ومعها العداد تعمل في الخلفية)
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        // تشديد أمني: لا حاجة للوصول لملفات الجهاز من داخل الصفحات المعروضة
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.allowFileAccessFromFileURLs = false
        s.allowUniversalAccessFromFileURLs = false

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        // جسر JS↔Kotlin: تُخبرنا صفحة الموقع بمدة عدّاد مهمة الزيارة لحظة فتح النافذة
        // المنبثقة، فنعرض عداداً تنازلياً حياً على شريط الإغلاق نفسه
        webView.addJavascriptInterface(object {
            @android.webkit.JavascriptInterface
            fun startTimer(seconds: Int) {
                // تشديد أمني: نتجاهل أي استدعاء لا يأتي من نطاق الموقع الرسمي نفسه،
                // تحسباً لأي صفحة خارجية (إعلان مثلاً) تحاول استدعاء هذا الجسر
                val host = try { android.net.Uri.parse(webView.url).host } catch (e: Exception) { null }
                if (host != "almassa.free.nf") return
                runOnUiThread { startPopupCountdown(seconds) }
            }
        }, "AlmassaPopup")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: ""
                if (scheme == "http" || scheme == "https") {
                    // نبقي كل حركة المتصفح داخل التطبيق (حتى بوابات الدفع الخارجية)
                    // لأنها تحتاج العودة لنفس الجلسة/الكوكيز بعد إتمام الدفع
                    return false
                }
                // روابط خارجية (واتساب، تيليجرام، بريد، اتصال...) تُفتح بتطبيق خارجي
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (e: Exception) {
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                // تلاشٍ خفيف عند بدء تحميل صفحة جديدة لإحساس انتقال سلس بين الصفحات
                view.animate().alpha(0.4f).setDuration(110).start()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                progressBar.visibility = android.view.View.GONE
                swipeRefresh.isRefreshing = false
                hideWebsiteHeaderNav(view)
                forceAdLinksThroughPopup(view)
                view.animate().alpha(1f).setDuration(220).start()
                registerFcmTokenWithServer()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    offlineView.visibility = android.view.View.VISIBLE
                    webView.visibility = android.view.View.GONE
                    swipeRefresh.isRefreshing = false
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) android.view.View.VISIBLE else android.view.View.GONE
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    // نسمح بالمتابعة بدون كاميرا (رفع من المعرض فقط) إن رُفض الإذن
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    openFileChooser()
                }
                return true
            }

            // يُستدعى عند window.open() في صفحة الموقع (مثل روابط مواقع الإعلانات التي
            // يجب أن تفتح في نافذة منفصلة حتى تبقى صفحة المهمة الأصلية ومعها العداد تعمل)
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean {
                val popup = createPopupWebView()
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                closePopup()
            }
        }

        webView.setDownloadListener { url, _, _, mimeType, _ ->
            try {
                val request = DownloadManager.Request(Uri.parse(url))
                request.setMimeType(mimeType)
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, Uri.parse(url).lastPathSegment)
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(request)
                Toast.makeText(this, "جاري التنزيل...", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "تعذر بدء التنزيل", Toast.LENGTH_SHORT).show()
            }
        }

        swipeRefresh.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }
        swipeRefresh.setOnRefreshListener { webView.reload() }
    }

    /**
     * ننشئ WebView جديداً للنافذة المنبثقة (popup) ونعرضها فوق صفحة المهمة الأصلية،
     * حتى تبقى صفحة المهمة (ومعها أي عداد زمني) تعمل في الخلفية بدون انقطاع.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun createPopupWebView(): WebView {
        closePopup() // أغلقي أي نافذة منبثقة سابقة أولاً
        val popup = WebView(this)
        val s = popup.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.userAgentString = webView.settings.userAgentString

        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme ?: ""
                if (scheme == "http" || scheme == "https") return false
                return try { startActivity(Intent(Intent.ACTION_VIEW, request.url)); true } catch (e: Exception) { true }
            }
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                popupProgressBar.visibility = android.view.View.GONE
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                popupProgressBar.progress = newProgress
                popupProgressBar.visibility = if (newProgress in 1..99) android.view.View.VISIBLE else android.view.View.GONE
            }
            override fun onCloseWindow(window: WebView) {
                closePopup()
            }
        }

        popupWebView = popup
        // نضيفها في المؤخرة (index 0) حتى تبقى فوقها شريط الإغلاق وشريط التحميل ظاهرين دائماً
        // (الإضافة العادية addView تضعها كآخر طبقة فتُخفي عناصر التحكم خلف محتوى الإعلان)
        popupContainer.addView(
            popup,
            0,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            ).apply { topMargin = resources.getDimensionPixelSize(R.dimen.popup_top_margin) }
        )
        popupProgressBar.bringToFront()
        popupCloseButton.bringToFront()
        popupContainer.visibility = android.view.View.VISIBLE
        return popup
    }

    private fun closePopup() {
        popupCountdownTimer?.cancel()
        popupCountdownTimer = null
        popupCloseButton.text = popupCloseDefaultText
        popupWebView?.let { pw ->
            pw.stopLoading()
            popupContainer.removeView(pw)
            pw.destroy()
        }
        popupWebView = null
        popupContainer.visibility = android.view.View.GONE
        // نُخبر صفحة الموقع أن النافذة المنبثقة أُغلقت حتى يُحتسب الوقت الذي قضاه
        // المستخدم فيها (كأنه عاد من تبويب آخر) ضمن عدّاد المهمة الأصلي
        webView.evaluateJavascript("if (window.__setAlmassaHidden) window.__setAlmassaHidden(false);", null)
    }

    /** يعرض عداداً تنازلياً حياً فوق شريط إغلاق النافذة المنبثقة، بالتزامن مع مدة مهمة الزيارة */
    private fun startPopupCountdown(totalSeconds: Int) {
        popupCountdownTimer?.cancel()
        popupCloseButton.text = "$popupCloseDefaultText — متبقي $totalSeconds ثانية"
        popupCountdownTimer = object : android.os.CountDownTimer(totalSeconds * 1000L, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val left = (millisUntilFinished / 1000L) + 1
                popupCloseButton.text = "$popupCloseDefaultText — متبقي $left ثانية"
            }
            override fun onFinish() {
                popupCloseButton.text = "✕  انتهى الوقت — أغلقي واضغطي «تحقق»"
            }
        }.start()
    }

    /**
     * نخفي رأس الموقع وشريط التنقل الأصلي داخل التطبيق فقط (عبر حقن CSS)،
     * لأن التطبيق أصبح له قائمته الجانبية الخاصة التي تغني عنه وتفتح بشكل أوضح.
     * لا يغيّر هذا أي شيء في الموقع نفسه عند فتحه من متصفح عادي.
     */
    private fun hideWebsiteHeaderNav(view: WebView) {
        // نخفي الشعار الكبير والإحصائيات وشريط الأقسام الأفقي (القائمة الجانبية تغني عنه)،
        // لكن نُبقي صف الأزرار الصغيرة (اللغة 🌐 / الوضع الليلي 🌙 / الإشعارات 🔔 / الدخول-الخروج)
        // ظاهراً ومرتباً تحت الشريط العلوي لأنه لا بديل أصلي له داخل التطبيق بعد.
        val js = """
            (function(){
                try {
                    var css = ''
                        + 'header{background:transparent !important;box-shadow:none !important;padding:0 !important}'
                        + '.header-top{flex-direction:row-reverse !important;flex-wrap:wrap !important;padding:10px 12px !important;gap:8px !important;justify-content:center !important}'
                        + '.header-top .logo{display:none !important}'
                        + '.header-stats{display:none !important}'
                        + '.header-actions{display:flex !important;flex-wrap:wrap !important;gap:8px !important;width:100% !important;justify-content:center !important}'
                        + 'body > nav{display:none !important}'
                        + '.announcement{display:none !important}'
                        + '.main-container{padding-top:10px !important}';
                    var style = document.getElementById('almassa-app-style');
                    if(!style){ style = document.createElement('style'); style.id = 'almassa-app-style'; document.head.appendChild(style); }
                    style.innerHTML = css;
                } catch(e) {}
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    /**
     * روابط "افتح 🔗" لمهام زيارة المواقع تحمل target="_blank" مع rel="noopener"،
     * وهذا المزيج تحديداً يمنع WebView من استدعاء onCreateWindow() (أي أن النافذة
     * المنبثقة لا تُفتح أبداً ويتم بدلاً من ذلك تحميل رابط الإعلان داخل نفس صفحة
     * التطبيق فيختفي العداد والمهمة). نعترض نقرة هذه الروابط تحديداً في الصفحة
     * ونستبدلها باستدعاء window.open() صريح من JavaScript، وهذا يعمل بشكل صحيح
     * مع onCreateWindow() لأنه لا يحمل خاصية rel=noopener.
     */
    private fun forceAdLinksThroughPopup(view: WebView) {
        val js = """
            (function(){
                try {
                    if (window.__almassaAdPopupBound) return;
                    window.__almassaAdPopupBound = true;

                    // نخدع صفحة الموقع لتظن أنها أصبحت غير ظاهرة (كأن المستخدم فتح تبويباً
                    // آخر)، حتى يستمر عدّاد "المتبقي" الخاص بها في الحساب بشكل صحيح وهو
                    // خلف النافذة المنبثقة التي نعرضها داخل نفس التطبيق.
                    var fakeHidden = false;
                    try {
                        Object.defineProperty(document, 'hidden', { get: function(){ return fakeHidden; }, configurable: true });
                        Object.defineProperty(document, 'visibilityState', { get: function(){ return fakeHidden ? 'hidden' : 'visible'; }, configurable: true });
                    } catch(e) {}
                    window.__setAlmassaHidden = function(v){
                        fakeHidden = !!v;
                        try { document.dispatchEvent(new Event('visibilitychange')); } catch(e) {}
                    };

                    document.addEventListener('click', function(e){
                        var a = e.target && e.target.closest ? e.target.closest('a.vk-open') : null;
                        if (!a) return;
                        var href = a.getAttribute('href');
                        if (!href) return;
                        e.preventDefault();
                        var item = a.closest('.vk-item');
                        var dur = item ? (parseInt(item.getAttribute('data-dur'), 10) || 0) : 0;
                        window.__setAlmassaHidden(true);
                        if (typeof AlmassaPopup !== 'undefined' && dur > 0) { try { AlmassaPopup.startTimer(dur); } catch(e) {} }
                        window.open(href, '_blank');
                    }, true);
                } catch(e) {}
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    /**
     * إيماءة "اسحب من الحافة للرجوع للخلف" كما في تطبيقات آيفون:
     * شريطان شفافان رفيعان عند حافتي الشاشة، السحب منهما نحو المنتصف
     * يحرّك الصفحة مع الإصبع، وإن تجاوز السحب مسافة كافية يرجع للصفحة السابقة.
     */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* لا شيء إضافي مطلوب */ }

    private fun askNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    /**
     * نأخذ توكن إشعارات Firebase الخاص بهذا الجهاز ونرسله لموقعك (عبر fetch داخل نفس
     * صفحة الموقع المفتوحة، حتى تُستخدم تلقائياً جلسة تسجيل الدخول الحالية/الكوكيز)
     * ليربطه الموقع بحسابك، فيصلك إشعار عند حدث يخصّك.
     */
    private fun registerFcmTokenWithServer() {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) return@addOnCompleteListener
            val token = task.result ?: return@addOnCompleteListener
            sendFcmTokenToServer(token)
        }
    }

    private fun sendFcmTokenToServer(token: String) {
        val payload = JSONObject().put("token", token).put("platform", "android").toString()
        val js = """
            (function(){
                try {
                    fetch('/fcm_register.php', {
                        method: 'POST',
                        credentials: 'same-origin',
                        headers: {'Content-Type': 'application/json'},
                        body: ${JSONObject.quote(payload)}
                    });
                } catch(e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun setupEdgeSwipeBack() {
        attachEdgeSwipe(findViewById(R.id.edgeSwipeLeft), fromLeftEdge = true)
        attachEdgeSwipe(findViewById(R.id.edgeSwipeRight), fromLeftEdge = false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachEdgeSwipe(edgeView: View, fromLeftEdge: Boolean) {
        var startX = 0f
        var dragging = false

        edgeView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!webView.canGoBack()) return@setOnTouchListener false
                    startX = event.rawX
                    dragging = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return@setOnTouchListener false
                    val dx = event.rawX - startX
                    // الاتجاه الصحيح: من الحافة اليسرى نحو اليمين، أو من اليمنى نحو اليسار
                    val progress = if (fromLeftEdge) dx else -dx
                    if (progress > 0) {
                        val maxW = webView.width.toFloat().coerceAtLeast(1f)
                        val clamped = progress.coerceIn(0f, maxW)
                        webView.translationX = if (fromLeftEdge) clamped else -clamped
                        webView.alpha = (1f - (clamped / maxW) * 0.35f)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    val dx = event.rawX - startX
                    val progress = if (fromLeftEdge) dx else -dx
                    val threshold = resources.displayMetrics.widthPixels * 0.22f
                    if (progress > threshold && webView.canGoBack()) {
                        val exitTo = if (fromLeftEdge) webView.width.toFloat() else -webView.width.toFloat()
                        animateWebViewX(webView.translationX, exitTo) {
                            webView.goBack()
                            webView.translationX = if (fromLeftEdge) -webView.width.toFloat() / 4 else webView.width.toFloat() / 4
                            webView.alpha = 1f
                            animateWebViewX(webView.translationX, 0f, null)
                        }
                    } else {
                        animateWebViewX(webView.translationX, 0f) { webView.alpha = 1f }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun animateWebViewX(from: Float, to: Float, onEnd: (() -> Unit)?) {
        val animator = ValueAnimator.ofFloat(from, to)
        animator.duration = 180
        animator.addUpdateListener { webView.translationX = it.animatedValue as Float }
        if (onEnd != null) {
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    onEnd()
                }
            })
        }
        animator.start()
    }

    private fun openFileChooser() {
        val intents = mutableListOf<Intent>()

        // التقاط صورة مباشرة بالكاميرا
        try {
            val photoFile = File.createTempFile("almassa_", ".jpg", cacheDir)
            cameraImageUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
            val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, cameraImageUri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            if (captureIntent.resolveActivity(packageManager) != null) {
                intents.add(captureIntent)
            }
        } catch (e: Exception) {
            cameraImageUri = null
        }

        val galleryIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        }

        val chooser = Intent.createChooser(galleryIntent, "اختر صورة الإثبات")
        if (intents.isNotEmpty()) {
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, intents.toTypedArray())
        }
        fileChooserLauncher.launch(chooser)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        popupCountdownTimer?.cancel()
        closePopup()
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}
