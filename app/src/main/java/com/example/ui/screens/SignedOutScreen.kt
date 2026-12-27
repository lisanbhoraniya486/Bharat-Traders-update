package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.ui.components.BrandLogo
import com.example.ui.components.GoogleSignInButton
import com.example.ui.theme.Forest900
import com.example.ui.theme.Forest950
import com.example.ui.theme.Gold300
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.PlayfairDisplayFamily

@Composable
fun SignedOutScreen(
    lang: AppLanguage,
    isDark: Boolean,
    isSigningIn: Boolean,
    notice: String?,
    onSignIn: () -> Unit,
    onToggleTheme: () -> Unit,
    onChangeLang: (AppLanguage) -> Unit
) {
    val palette = LocalBrandPalette.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        val isWide = maxWidth >= 840.dp
        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                HeroPanel(
                    lang = lang,
                    isDark = isDark,
                    onToggleTheme = onToggleTheme,
                    onChangeLang = onChangeLang,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(32.dp)
                ) {
                    SignInCardContent(
                        lang = lang,
                        isSigningIn = isSigningIn,
                        notice = notice,
                        onSignIn = onSignIn,
                        modifier = Modifier.widthIn(max = 440.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                HeroPanel(
                    lang = lang,
                    isDark = isDark,
                    onToggleTheme = onToggleTheme,
                    onChangeLang = onChangeLang,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(330.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 24.dp, vertical = 26.dp)
                ) {
                    SignInCardContent(
                        lang = lang,
                        isSigningIn = isSigningIn,
                        notice = notice,
                        onSignIn = onSignIn
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPanel(
    lang: AppLanguage,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    onChangeLang: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.background(Forest900)) {
        Image(
            painter = painterResource(id = R.drawable.bharat_traders_login_bg_1798389693607),
            contentDescription = "Bharat Traders heritage accounting desk with forest green ledgers and antique brass pen",
            contentScale = ContentScale.Crop,
            alpha = 0.6f,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Forest900.copy(alpha = 0.48f),
                            Forest900.copy(alpha = 0.72f),
                            Forest950.copy(alpha = 0.94f)
                        )
                    )
                )
        )
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 22.dp, vertical = 18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                BrandLogo(inverted = true, compact = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        onClick = {
                            val next = when (lang) {
                                AppLanguage.EN -> AppLanguage.GU
                                AppLanguage.GU -> AppLanguage.HI
                                AppLanguage.HI -> AppLanguage.EN
                            }
                            onChangeLang(next)
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.testTag("login_lang_toggle")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(lang.shortLabel, style = MaterialTheme.typography.labelMedium, color = Gold300)
                        }
                    }
                    IconButton(onClick = onToggleTheme, modifier = Modifier.testTag("login_theme_toggle")) {
                        Icon(
                            imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme",
                            tint = LightCanvas
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(bottom = 6.dp)) {
                Text(
                    text = tr(lang, "heroEyebrow").uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
                    color = Gold300
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = tr(lang, "heroTitle"),
                    fontFamily = PlayfairDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 27.sp,
                    lineHeight = 33.sp,
                    color = LightCanvas
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = tr(lang, "heroDesc"),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFD3DFD8),
                    maxLines = 3
                )
            }
        }
    }
}

@Composable
private fun SignInCardContent(
    lang: AppLanguage,
    isSigningIn: Boolean,
    notice: String?,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalBrandPalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = tr(lang, "ownerSignIn"),
            fontFamily = PlayfairDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 25.sp,
            color = palette.ink
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = tr(lang, "ownerSignInDesc"),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )

        if (!notice.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                color = palette.dangerBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.danger,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))
        GoogleSignInButton(
            text = if (isSigningIn) tr(lang, "connectingGoogle") else tr(lang, "signInWithGoogle"),
            isLoading = isSigningIn,
            onClick = onSignIn
        )

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider(color = palette.border)
        Spacer(modifier = Modifier.height(18.dp))

        val bullets = listOf(
            Icons.Rounded.VerifiedUser to tr(lang, "secBullet1"),
            Icons.Rounded.Book to tr(lang, "secBullet2"),
            Icons.Rounded.Description to tr(lang, "secBullet3"),
            Icons.Rounded.Cloud to tr(lang, "secBullet4")
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            bullets.forEach { (icon, text) ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (palette.isDark) Gold300 else palette.forestPrimary,
                        modifier = Modifier.size(18.dp).padding(top = 1.dp)
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
            }
        }
    }
}
