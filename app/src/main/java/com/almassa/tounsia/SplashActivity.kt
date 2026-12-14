package com.almassa.tounsia

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.animation.LinearInterpolator
import androidx.appcompat.app.AppCompatActivity

/**
 * شاشة بداية تعرض ماسة ثلاثية الأبعاد (بأربعة أوجه بألوان متدرجة) تدور ببطء
 * فوق خلفية بلون العلامة التجارية، ثم تنتقل للشاشة الرئيسية (WebView).
 */
class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val diamond = findViewById<android.widget.ImageView>(R.id.splashDiamond)
        // مسافة الكاميرا أكبر = انحناء أخف وأكثر واقعية أثناء الدوران حول المحور Y
        diamond.cameraDistance = resources.displayMetrics.density * 18000f

        ObjectAnimator.ofFloat(diamond, "rotationY", 0f, 360f).apply {
            duration = 1600
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }

        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }, 1500)
    }
}
