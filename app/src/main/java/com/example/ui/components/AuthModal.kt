package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.AuthState
import com.example.network.XboxAuthRepository
import com.example.ui.theme.BentoBorder
import com.example.ui.theme.BentoCardSurface
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.EmeraldSubtleFill
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBase
import com.example.ui.theme.RedDanger
import com.example.ui.theme.RedSubtleFill
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun XalDeviceCodeAuthModal(
    authState: AuthState,
    onCheckNow: () -> Unit,
    onRetry: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val authRepo = remember(context) { XboxAuthRepository(context.applicationContext) }

    var useBrowserCodeFallback by remember { mutableStateOf(false) }
    var inAppWebViewReloadKey by remember { mutableIntStateOf(0) }
    var isWebLoading by remember { mutableStateOf(true) }
    var isExchangingToken by remember { mutableStateOf(false) }
    var inAppError by remember { mutableStateOf<String?>(null) }
    var inAppAuthDone by remember { mutableStateOf(false) }

    LaunchedEffect(inAppAuthDone, authState) {
        if (inAppAuthDone) {
            when (authState) {
                is AuthState.AwaitingUserCode -> onCheckNow()
                is AuthState.Error -> onRetry()
                is AuthState.SignedIn -> inAppAuthDone = false
                AuthState.SignedOut -> Unit
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(BentoCardSurface)
                .border(1.dp, BentoBorder, RoundedCornerShape(14.dp))
                .padding(18.dp)
                .testTag("xal_auth_modal")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmeraldSubtleFill),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = EmeraldPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Xbox Live Sign-In",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (authState is AuthState.SignedIn) {
                            "Account active & encrypted on device"
                        } else if (useBrowserCodeFallback) {
                            "Browser code login via microsoft.com/link"
                        } else {
                            "Fast in-app Microsoft account login"
                        },
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close sign-in modal",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (authState is AuthState.SignedIn) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EmeraldSubtleFill)
                        .padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = EmeraldPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = authState.gamertag,
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (authState.gamerscore.isNotBlank()) {
                                "${authState.gamerscore}G • Consoles & games synced"
                            } else {
                                "Account encrypted & saved on device"
                            },
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSignOut,
                        border = BorderStroke(1.dp, RedDanger.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Sign Out", color = RedDanger)
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = ObsidianBase
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Done", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (!useBrowserCodeFallback) {
                if (inAppError != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(RedSubtleFill)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = inAppError.orEmpty(),
                            color = RedDanger,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            inAppError = null
                            isExchangingToken = false
                            isWebLoading = true
                            inAppWebViewReloadKey++
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = ObsidianBase
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("in_app_auth_retry_button")
                    ) {
                        Text("Retry In-App Sign-In", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBase)
                            .border(1.dp, BentoBorder, RoundedCornerShape(10.dp))
                            .testTag("in_app_auth_webview_container")
                    ) {
                        InAppMicrosoftWebView(
                            reloadKey = inAppWebViewReloadKey,
                            onLoadingChanged = { loading -> isWebLoading = loading },
                            onRedirectCaptured = { redirectResult ->
                                when (redirectResult) {
                                    is XboxAuthRepository.InAppRedirectResult.Error -> {
                                        isExchangingToken = false
                                        inAppError = redirectResult.message
                                    }
                                    is XboxAuthRepository.InAppRedirectResult.AuthCode -> {
                                        isExchangingToken = true
                                        inAppError = null
                                        scope.launch {
                                            authRepo.completeInAppSignIn(code = redirectResult.code)
                                                .onSuccess {
                                                    inAppAuthDone = true
                                                    if (authState is AuthState.AwaitingUserCode) {
                                                        onCheckNow()
                                                    } else if (authState is AuthState.Error) {
                                                        onRetry()
                                                    }
                                                }
                                                .onFailure { err ->
                                                    isExchangingToken = false
                                                    inAppError = err.message ?: "Xbox Live token exchange failed"
                                                }
                                        }
                                    }
                                    is XboxAuthRepository.InAppRedirectResult.AccessToken -> {
                                        isExchangingToken = true
                                        inAppError = null
                                        scope.launch {
                                            authRepo.completeInAppSignIn(
                                                accessToken = redirectResult.accessToken,
                                                refreshToken = redirectResult.refreshToken
                                            )
                                                .onSuccess {
                                                    inAppAuthDone = true
                                                    if (authState is AuthState.AwaitingUserCode) {
                                                        onCheckNow()
                                                    } else if (authState is AuthState.Error) {
                                                        onRetry()
                                                    }
                                                }
                                                .onFailure { err ->
                                                    isExchangingToken = false
                                                    inAppError = err.message ?: "Xbox Live token exchange failed"
                                                }
                                        }
                                    }
                                }
                            }
                        )

                        if (isWebLoading || isExchangingToken) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(ObsidianBase.copy(alpha = if (isExchangingToken) 0.92f else 0.55f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = EmeraldPrimary,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = if (isExchangingToken) {
                                            "Completing Xbox Live sign-in..."
                                        } else {
                                            "Loading Microsoft sign-in..."
                                        },
                                        color = TextPrimary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                TextButton(
                    onClick = {
                        useBrowserCodeFallback = true
                        if (authState is AuthState.Error) {
                            onRetry()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("use_browser_code_fallback_button")
                ) {
                    Text(
                        text = "Use Browser Code (microsoft.com/link)",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            } else {
                when (authState) {
                    is AuthState.AwaitingUserCode -> {
                        val session = authState.session
                        var remainingSec by remember(session.deviceCode) {
                            mutableIntStateOf(session.expiresInSec)
                        }
                        LaunchedEffect(session.deviceCode) {
                            while (remainingSec > 0) {
                                delay(1000L)
                                remainingSec -= 1
                            }
                        }
                        val mins = remainingSec / 60
                        val secs = remainingSec % 60

                        Text(
                            text = "Open the Microsoft link below and enter this code to link your Xbox account:",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBase)
                                .border(1.dp, EmeraldPrimary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .padding(vertical = 14.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = session.userCode,
                                color = EmeraldPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                                letterSpacing = 4.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = session.verificationUri,
                                color = TextSecondary,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "%02d:%02d".format(mins, secs),
                                color = EmeraldPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(session.userCode)) },
                                border = BorderStroke(1.dp, BentoBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Code", color = TextPrimary)
                            }
                            Button(
                                onClick = { runCatching { uriHandler.openUri(session.verificationUri) } },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPrimary,
                                    contentColor = ObsidianBase
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open Link", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = onCheckNow,
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("auth_check_now_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("I've Signed In — Check Now", color = EmeraldPrimary, fontWeight = FontWeight.SemiBold)
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = EmeraldPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Waiting for Xbox Live authorization...",
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    is AuthState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(RedSubtleFill)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = authState.message,
                                color = RedDanger,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = ObsidianBase
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Retry Sign-In", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    AuthState.SignedOut -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = EmeraldPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Connecting to login.live.com...",
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    is AuthState.SignedIn -> Unit
                }

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = {
                        inAppError = null
                        isExchangingToken = false
                        isWebLoading = true
                        useBrowserCodeFallback = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("use_in_app_signin_button")
                ) {
                    Text(
                        text = "Use In-App Sign-In",
                        color = EmeraldPrimary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun InAppMicrosoftWebView(
    reloadKey: Int,
    onLoadingChanged: (Boolean) -> Unit,
    onRedirectCaptured: (XboxAuthRepository.InAppRedirectResult) -> Unit
) {
    val latestOnLoading by androidx.compose.runtime.rememberUpdatedState(onLoadingChanged)
    val latestOnRedirect by androidx.compose.runtime.rememberUpdatedState(onRedirectCaptured)

    androidx.compose.runtime.key(reloadKey) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                var redirectHandled = false

                fun tryHandleRedirect(view: WebView?, rawUrl: String?): Boolean {
                    val url = rawUrl ?: return false
                    val parsed = XboxAuthRepository.parseInAppRedirectUrl(url) ?: return false
                    if (!redirectHandled) {
                        redirectHandled = true
                        view?.stopLoading()
                        latestOnLoading(false)
                        latestOnRedirect(parsed)
                    }
                    return true
                }

                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.removeAllCookies(null)
                cookieManager.flush()

                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_UP) {
                            if (!v.hasFocus()) v.requestFocus()
                        }
                        false
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadsImagesAutomatically = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val url = request?.url?.toString()
                            return tryHandleRedirect(view, url)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                            return tryHandleRedirect(view, url)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (tryHandleRedirect(view, url)) return
                            latestOnLoading(true)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (tryHandleRedirect(view, url)) return
                            latestOnLoading(false)
                        }
                    }
                    loadUrl(XboxAuthRepository.IN_APP_AUTHORIZE_URL)
                }
            },
            onRelease = { webView ->
                runCatching {
                    webView.stopLoading()
                    webView.destroy()
                }
            }
        )
    }
}
