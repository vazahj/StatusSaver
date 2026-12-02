package com.himanshuvaza.statussaver

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.BulletSpan
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.text.HtmlCompat
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import com.himanshuvaza.statussaver.databinding.ActivityAboutBinding
import com.himanshuvaza.statussaver.databinding.ActivityDocumentBinding

// ─────────────────────────────────────────────────────────────────────────────
// About: version, developer details, links to guidelines / privacy / licences
// ─────────────────────────────────────────────────────────────────────────────

class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars(top = true)
        binding.content.padForSystemBars(bottom = true, horizontal = false)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.version.text = getString(R.string.about_version, versionName())

        binding.rowWebsite.setOnClickListener { openWebsite() }
        binding.rowEmail.setOnClickListener { emailDeveloper() }
        binding.rowGuidelines.setOnClickListener { DocumentActivity.open(this, DocumentActivity.Doc.GUIDELINES) }
        binding.rowPrivacy.setOnClickListener { DocumentActivity.open(this, DocumentActivity.Doc.PRIVACY) }
        binding.rowLicences.setOnClickListener { DocumentActivity.open(this, DocumentActivity.Doc.LICENCES) }
    }

    private fun openWebsite() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, getString(R.string.developer_website_url).toUri()))
        } catch (e: ActivityNotFoundException) {
            Snackbar.make(binding.root, R.string.no_browser, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun emailDeveloper() {
        val email = getString(R.string.developer_email)
        val intent = Intent(Intent.ACTION_SENDTO, "mailto:$email".toUri())
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.about_email_subject, versionName()))
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Snackbar.make(binding.root, getString(R.string.no_email_app, email), Snackbar.LENGTH_LONG).show()
        }
    }

    private fun versionName(): String = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        info.versionName.orEmpty()
    } catch (e: PackageManager.NameNotFoundException) {
        ""
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// One simple text document (HTML from res/values/docs.xml), with tappable links
// ─────────────────────────────────────────────────────────────────────────────

class DocumentActivity : AppCompatActivity() {

    enum class Doc(@param:StringRes val title: Int, @param:StringRes val body: Int) {
        GUIDELINES(R.string.doc_guidelines_title, R.string.doc_guidelines_body),
        PRIVACY(R.string.doc_privacy_title, R.string.doc_privacy_body),
        LICENCES(R.string.doc_licences_title, R.string.doc_licences_body),
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val binding = ActivityDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars(top = true)
        binding.body.padForSystemBars(bottom = true, horizontal = false)

        val doc = runCatching { Doc.valueOf(intent.getStringExtra(EXTRA_DOC).orEmpty()) }.getOrDefault(Doc.GUIDELINES)
        binding.toolbar.title = getString(doc.title)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.body.text = withRoomyBullets(
            HtmlCompat.fromHtml(getString(doc.body).trim(), HtmlCompat.FROM_HTML_MODE_LEGACY),
            binding.body.currentTextColor,
        )
        binding.body.movementMethod = LinkMovementMethod.getInstance() // email / web links open the right app
    }

    /** Html's default bullet sits 2 px from the text ("•Text"); give it a readable gap and size. */
    private fun withRoomyBullets(text: Spanned, color: Int): CharSequence {
        val out = SpannableStringBuilder(text)
        val density = resources.displayMetrics.density
        val gap = (12 * density).toInt()
        for (old in out.getSpans(0, out.length, BulletSpan::class.java)) {
            val start = out.getSpanStart(old)
            val end = out.getSpanEnd(old)
            val flags = out.getSpanFlags(old)
            out.removeSpan(old)
            val bullet = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                BulletSpan(gap, color, (2.5f * density).toInt())
            } else {
                BulletSpan(gap)
            }
            out.setSpan(bullet, start, end, flags)
        }
        return out
    }

    companion object {
        private const val EXTRA_DOC = "doc"

        fun open(context: Context, doc: Doc) {
            context.startActivity(Intent(context, DocumentActivity::class.java).putExtra(EXTRA_DOC, doc.name))
        }
    }
}
