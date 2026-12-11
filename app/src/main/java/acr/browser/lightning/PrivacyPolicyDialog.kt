package acr.browser.lightning

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

object PrivacyPolicyDialog {

    private const val PREFS_NAME = "app_privacy_prefs"
    private const val KEY_ACCEPTED = "privacy_policy_accepted"

    private const val PRIVACY_POLICY_TEXT = """
Privacy Policy for Mobile Download Manager

Effective Date: December 8, 2026
Developer: Hussein Deyaa
Package Name: com.husseindeyaa.user.mdm
Contact Email: husseindeyaa7609@gmail.com

1. Introduction
This Privacy Policy explains how Mobile Download Manager ("the App", "we", "our", or "us") handles information when you use our mobile application. By using the App, you agree to the practices described in this Privacy Policy.

2. Information Stored Locally on Your Device
Mobile Download Manager is designed so that your personal browsing and download data remain under your control on your device:
- Browsing history, bookmarks, shortcuts, offline saved pages, download tasks, and app preferences are stored locally on your device.
- Passwords saved via the optional local password manager feature are stored locally on your device only.
- Incognito Mode: Tabs opened in Incognito Mode do not save browsing history or session tabs after they are closed.
- The developer does not collect, access, or upload your browsing history, bookmarks, downloaded files, or saved passwords to any developer-owned server.

3. Third-Party Services & Advertising (Unity Ads)
The App uses Unity Ads (provided by Unity Technologies) to display banner, interstitial, and rewarded video advertisements.
To deliver and measure advertisements, support app functionality, prevent fraud, and improve ad relevance, Unity Ads may automatically collect and share certain data, including:
- Device or other identifiers (such as Google Advertising ID) and personal/ad identifiers.
- IP address and approximate (non-precise) location derived from IP.
- Purchase history (if applicable for ad attribution and reporting).
- App activity (such as ad impressions, views, taps inside ads, and app usage time).
- App info and performance diagnostics.

All data transmitted by Unity Ads is encrypted in transit. You can manage or reset your Advertising ID or opt out of personalized advertising through your Android device settings (Settings > Google > Ads or Settings > Privacy > Ads).
For more details on how Unity processes data, please review Unity's Privacy Policy:
https://unity.com/legal/privacy-policy

4. App Permissions and How They Are Used
The App requests only the permissions required to provide its core features:
- Internet & Network State (INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE): Required to browse websites, download files, and load advertisements.
- Foreground Service & Wake Lock (FOREGROUND_SERVICE, FOREGROUND_SERVICE_DATA_SYNC, WAKE_LOCK): Used to keep user-initiated file downloads running reliably in the background while displaying an ongoing progress notification.
- Notifications & Vibration (POST_NOTIFICATIONS, VIBRATE - Optional): Used on Android 13+ to display download progress and completion alerts, and to provide subtle haptic feedback when enabled.
- Storage (Android 9 and below: WRITE_EXTERNAL_STORAGE, READ_EXTERNAL_STORAGE): Used to save user-initiated downloads into your device's Downloads folder. On Android 10 and above, downloads are saved safely via Android MediaStore without broad storage access.
- Boot & Shortcut Helpers (RECEIVE_BOOT_COMPLETED, INSTALL_SHORTCUT): Used to support download resumption preferences and user-created shortcuts.

Permissions Not Requested:
To protect your privacy, the App does NOT request Camera, Microphone, Precise Location, or Display Over Other Apps (overlay) permissions. Any website requests for camera, microphone, or geolocation inside the browser are automatically denied.

5. Data Retention and Deletion
- Because your browsing history, bookmarks, downloaded files, and settings are stored locally on your device, you can delete them at any time using the "Clear Browsing Data" option inside the App, by clearing app storage in Android settings, or by uninstalling the App.
- Data collected by Unity Ads is retained according to Unity Technologies' data retention policies.
- To request deletion of data or ask privacy-related questions, you may contact us at husseindeyaa7609@gmail.com.

6. Children's Privacy
Mobile Download Manager is not directed to children under the age of 13 (or the minimum age required by law in your country). We do not knowingly collect personal information from children. If you believe a child has provided personal data through a third-party service in the App, please contact us so we can take appropriate action.

7. User Responsibility & Third-Party Content
Mobile Download Manager is a web browser, download manager, and local/stream media player utility. The App does not host, provide, or distribute any media files, IPTV playlists, or copyrighted content. Users are solely responsible for the URLs, files, and websites they access or download, and must comply with applicable copyright laws and website terms of service.

8. Security
We value your trust and rely on standard Android security mechanisms and encrypted network transport (HTTPS) where supported. However, no method of electronic storage or transmission over the internet is 100% secure.

9. Changes to This Privacy Policy
We may update this Privacy Policy from time to time. Any changes will be posted on this page with an updated "Effective Date."

10. Contact Us
If you have any questions or requests regarding this Privacy Policy, please contact us at:
Email: husseindeyaa7609@gmail.com
    """

    fun isAccepted(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ACCEPTED, false)
    }

    fun showIfNeeded(context: Context, onAccepted: () -> Unit = {}) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ACCEPTED, false)) {
            onAccepted()
            return
        }

        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 0f
            }
        }

        val titleView = TextView(context).apply {
            text = "Privacy Policy"
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        }
        rootLayout.addView(titleView)

        val scrollContainer = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(250)
            )
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            setPadding(dp(12), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#8E8E8E"))
                cornerRadius = 0f
            }
        }

        val policyTextView = TextView(context).apply {
            text = PRIVACY_POLICY_TEXT.trimIndent()
            setTextColor(Color.parseColor("#1A1A1A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.SANS_SERIF, Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1.05f)
        }
        scrollContainer.addView(policyTextView)
        rootLayout.addView(scrollContainer)

        val checkBox = CheckBox(context).apply {
            text = "I have read and accept the Privacy Policy"
            setTextColor(Color.parseColor("#222222"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(6), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(14)
            }
        }
        rootLayout.addView(checkBox)

        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val continueButton = Button(context).apply {
            text = "CONTINUE"
            isAllCaps = true
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            elevation = dp(3).toFloat()
            setPadding(dp(22), dp(10), dp(22), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FAFAFA"))
                setStroke(dp(1), Color.parseColor("#DCDCDC"))
                cornerRadius = dp(6).toFloat()
            }
        }
        buttonRow.addView(continueButton)
        rootLayout.addView(buttonRow)

        val dialog = AlertDialog.Builder(context)
            .setView(rootLayout)
            .setCancelable(false)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        continueButton.setOnClickListener {
            if (checkBox.isChecked) {
                prefs.edit().putBoolean(KEY_ACCEPTED, true).apply()
                dialog.dismiss()
                onAccepted()
            } else {
                Toast.makeText(
                    context,
                    "يرجى الموافقة على سياسة الخصوصية أولاً",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        dialog.show()
    }
}