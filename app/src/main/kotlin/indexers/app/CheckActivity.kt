package indexers.app

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.webkit.WebView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** A site as its owner sees it, for the check before it: closes itself once the site's own page is shown. */
class CheckActivity : Activity() {
    private var view: WebView? = null
    private var opening: Opening? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(URL) ?: return finish()
        val web = WebView(this).also { view = it }
        val bar =
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                val side = (16 * resources.displayMetrics.density).toInt()
                setPadding(side, 0, 0, 0)
                addView(
                    TextView(context).apply {
                        text = Uri.parse(url).host
                        textSize = 16f
                        setTextColor(Color.WHITE)
                    },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
                )
                addView(
                    Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                        text = getString(R.string.close)
                        setTextColor(Color.WHITE)
                        setOnClickListener { finish() }
                    },
                )
            }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.rgb(16, 18, 20))
                setOnApplyWindowInsetsListener { of: View, insets ->
                    val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    of.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                    WindowInsets.CONSUMED
                }
                addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            },
        )
        opening =
            web.opensSites {
                passed?.invoke()
                finish()
            }
        web.loadUrl(url)
    }

    override fun onDestroy() {
        opening?.end()
        view?.destroy()
        view = null
        super.onDestroy()
    }

    internal companion object {
        const val URL = "url"

        /** Told once the check is passed. */
        @Volatile
        var passed: (() -> Unit)? = null
    }
}
