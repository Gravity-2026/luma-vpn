package com.luma.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luma.vpn.data.AppState
import com.luma.vpn.data.Subscription
import com.luma.vpn.data.ThemeMode
import com.luma.vpn.data.VpnProfile
import com.luma.vpn.util.formatLastUpdated
import com.luma.vpn.util.trafficFraction
import com.luma.vpn.util.trafficSummary
import com.luma.vpn.vpn.VpnState

@Composable
fun MainScreen(
    state: AppState,
    vpnState: VpnState,
    busy: Boolean,
    refreshingSubs: Set<String>,
    onConnectClick: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenRouting: () -> Unit,
    onRefreshSelected: () -> Unit,
    onQrClick: () -> Unit,
    onClipboardClick: () -> Unit,
    onManualAdd: () -> Unit,
) {
    val palette = LumaTheme.colors
    val profile = state.profile(state.selectedProfileId)
    val subscription = state.subscription(profile?.subscriptionId)
    val isRefreshing = subscription != null && subscription.id in refreshingSubs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            HomeHeader(
                profileCount = state.profiles.size,
                theme = state.theme,
                onThemeChange = onThemeChange,
                onOpenProfiles = onOpenProfiles,
                onOpenRouting = onOpenRouting,
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    StatusPill(vpnState)
                    Spacer(Modifier.height(22.dp))

                    ConnectButton(
                        vpnState = vpnState,
                        onClick = onConnectClick,
                    )

                    if (vpnState is VpnState.Error) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = vpnState.message,
                            color = palette.danger,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }

                    Spacer(Modifier.height(26.dp))
                    ProfileCard(
                        profile = profile,
                        subscription = subscription,
                        isRefreshing = isRefreshing,
                        onOpenProfiles = onOpenProfiles,
                        onRefresh = onRefreshSelected,
                    )

                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TonalActionButton(
                            text = "QR-код",
                            icon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(19.dp)) },
                            enabled = !busy,
                            onClick = onQrClick,
                            modifier = Modifier.weight(1f),
                        )
                        TonalActionButton(
                            text = "Из буфера",
                            icon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(19.dp)) },
                            enabled = !busy,
                            onClick = onClipboardClick,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    TextButton(
                        onClick = onManualAdd,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = palette.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Загружаем…", color = palette.textSecondary, fontSize = 13.sp)
                        } else {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.textSecondary)
                            Spacer(Modifier.width(4.dp))
                            Text("Вставить ссылку вручную", color = palette.textSecondary, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    profileCount: Int,
    theme: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenRouting: () -> Unit,
) {
    val palette = LumaTheme.colors
    var themeMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    if (palette.isCute) {
                        Brush.linearGradient(listOf(palette.gradientStart, palette.gradientEnd))
                    } else {
                        SolidColor(palette.primary)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = palette.onPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Luma VPN",
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
            )
            Text(
                text = if (palette.isCute) "нежная защита соединения" else "VPN для 3x-ui",
                color = palette.textSecondary,
                fontSize = 12.sp,
            )
        }

        Box {
            IconButton(onClick = { themeMenuOpen = true }) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = "Выбрать тему",
                    tint = palette.textPrimary,
                )
            }
            DropdownMenu(
                expanded = themeMenuOpen,
                onDismissRequest = { themeMenuOpen = false },
                containerColor = palette.surface,
            ) {
                ThemeMode.entries.forEach { mode ->
                    val modePalette = paletteFor(mode)
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(modePalette.primary),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = themeLabel(mode),
                                    color = palette.textPrimary,
                                    fontWeight = if (mode == theme) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        },
                        trailingIcon = {
                            if (mode == theme) {
                                Icon(Icons.Rounded.Check, contentDescription = "Выбрано", tint = palette.primary)
                            }
                        },
                        onClick = {
                            themeMenuOpen = false
                            onThemeChange(mode)
                        },
                    )
                }
            }
        }

        IconButton(onClick = onOpenRouting) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = "Маршрутизация приложений",
                tint = palette.textPrimary,
            )
        }

        IconButton(onClick = onOpenProfiles) {
            BadgedBox(
                badge = {
                    if (profileCount > 1) {
                        Badge(containerColor = palette.primary, contentColor = palette.onPrimary) {
                            Text(profileCount.coerceAtMost(99).toString())
                        }
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.List,
                    contentDescription = "Все профили",
                    tint = palette.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun StatusPill(vpnState: VpnState) {
    val palette = LumaTheme.colors
    val text: String
    val dotColor: Color
    when (vpnState) {
        is VpnState.Stopped -> {
            text = "Не подключено"
            dotColor = palette.textSecondary
        }
        is VpnState.Starting -> {
            text = "Подключение…"
            dotColor = palette.secondary
        }
        is VpnState.Connected -> {
            text = "Подключено"
            dotColor = palette.success
        }
        is VpnState.Stopping -> {
            text = "Отключение…"
            dotColor = palette.secondary
        }
        is VpnState.Error -> {
            text = "Ошибка подключения"
            dotColor = palette.danger
        }
    }

    Surface(
        shape = CircleShape,
        color = palette.surfaceAlt,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                color = palette.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            if (palette.isCute && vpnState is VpnState.Connected) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = palette.primary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun ConnectButton(
    vpnState: VpnState,
    onClick: () -> Unit,
) {
    val palette = LumaTheme.colors
    val connected = vpnState is VpnState.Connected
    val busy = vpnState is VpnState.Starting || vpnState is VpnState.Stopping

    val label = when (vpnState) {
        is VpnState.Connected -> "Отключить"
        is VpnState.Starting -> "Подключение…"
        is VpnState.Stopping -> "Отключение…"
        else -> "Подключить"
    }

    val gradient = if (palette.isCute) {
        Brush.linearGradient(listOf(palette.gradientStart, palette.gradientEnd))
    } else if (connected) {
        Brush.linearGradient(listOf(palette.success, palette.success))
    } else {
        Brush.linearGradient(listOf(palette.primary, palette.primary))
    }

    Box(
        modifier = Modifier
            .size(214.dp)
            .clip(CircleShape)
            .background(palette.surfaceAlt),
        contentAlignment = Alignment.Center,
    ) {
        if (palette.isCute) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = palette.secondary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-22).dp, y = 20.dp)
                    .size(22.dp),
            )
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = palette.primary.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = 26.dp, y = (-22).dp)
                    .size(16.dp),
            )
        }

        Box(
            modifier = Modifier
                .size(190.dp)
                .shadow(14.dp, CircleShape)
                .clip(CircleShape)
                .background(gradient)
                .clickable(
                    enabled = !busy,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    tint = palette.onPrimary,
                    modifier = Modifier.size(62.dp),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    color = palette.onPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp,
                )
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: VpnProfile?,
    subscription: Subscription?,
    isRefreshing: Boolean,
    onOpenProfiles: () -> Unit,
    onRefresh: () -> Unit,
) {
    val palette = LumaTheme.colors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.outline),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenProfiles),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ПРОФИЛЬ ПОДКЛЮЧЕНИЯ",
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (profile == null) {
                        Text(
                            text = "Профиль не выбран",
                            color = palette.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Добавьте подписку или ссылку — профиль появится здесь.",
                            color = palette.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    } else {
                        Text(
                            text = profile.name,
                            color = palette.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(7.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = palette.accentSoft,
                            ) {
                                Text(
                                    text = profile.protocolLabel,
                                    color = palette.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${profile.server}:${profile.port}",
                                color = palette.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Открыть список профилей",
                    tint = palette.textSecondary,
                )
            }

            if (profile != null && subscription != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Подписка: ${subscription.name}",
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                if (!subscription.isUnlimited) {
                    LinearProgressIndicator(
                        progress = { trafficFraction(subscription) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape),
                        color = if (subscription.isExpired) palette.danger else palette.primary,
                        trackColor = palette.surfaceAlt,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = trafficSummary(subscription),
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatLastUpdated(subscription.lastUpdated),
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                )
                if (!subscription.lastError.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Ошибка обновления: ${subscription.lastError}",
                        color = palette.danger,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = palette.accentSoft,
                        contentColor = palette.primary,
                    ),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = palette.primary,
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (isRefreshing) "Обновляем подписку…" else "Обновить подписку", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun TonalActionButton(
    text: String,
    icon: @Composable () -> Unit,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LumaTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, palette.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.surface,
            contentColor = palette.textPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        icon()
        Spacer(Modifier.width(7.dp))
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
    }
}
