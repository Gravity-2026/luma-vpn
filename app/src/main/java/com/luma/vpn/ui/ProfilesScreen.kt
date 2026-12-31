package com.luma.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luma.vpn.data.AppState
import com.luma.vpn.data.Subscription
import com.luma.vpn.data.VpnProfile
import com.luma.vpn.util.formatLastUpdated
import com.luma.vpn.util.trafficFraction
import com.luma.vpn.util.trafficSummary

private data class PendingDelete(
    val title: String,
    val text: String,
    val subscription: Subscription? = null,
    val profile: VpnProfile? = null,
)

@Composable
fun ProfilesScreen(
    state: AppState,
    refreshingSubs: Set<String>,
    onBack: () -> Unit,
    onAddClick: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onRefreshSubscription: (String) -> Unit,
    onDeleteSubscription: (String) -> Unit,
) {
    val palette = LumaTheme.colors
    var pendingDelete by remember { mutableStateOf<PendingDelete?>(null) }
    val standalone = state.profiles.filter { it.subscriptionId == null }

    BoxBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Назад",
                        tint = palette.textPrimary,
                    )
                }
                Text(
                    text = "Профили",
                    color = palette.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (palette.isCute) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = palette.primary,
                        modifier = Modifier.padding(end = 6.dp).size(18.dp),
                    )
                }
                IconButton(onClick = onAddClick) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Добавить подключение",
                        tint = palette.primary,
                    )
                }
            }

            if (state.profiles.isEmpty() && state.subscriptions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = palette.primary.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Пока нет профилей",
                        color = palette.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Добавьте подписку или ссылку с QR-кода либо из буфера обмена.",
                        color = palette.textSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onAddClick,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onPrimary,
                        ),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Добавить", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 90.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.subscriptions.isNotEmpty()) {
                        item {
                            Text(
                                text = "ПОДПИСКИ",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.2.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                            )
                        }
                    }

                    items(state.subscriptions, key = { it.id }) { sub ->
                        val profiles = state.profilesOf(sub.id)
                        SubscriptionCard(
                            subscription = sub,
                            profiles = profiles,
                            selectedProfileId = state.selectedProfileId,
                            isRefreshing = sub.id in refreshingSubs,
                            onSelectProfile = onSelectProfile,
                            onDeleteProfile = { profile ->
                                pendingDelete = PendingDelete(
                                    title = "Удалить профиль?",
                                    text = "Профиль «${profile.name}» будет удалён.",
                                    profile = profile,
                                )
                            },
                            onRefresh = { onRefreshSubscription(sub.id) },
                            onDelete = {
                                pendingDelete = PendingDelete(
                                    title = "Удалить подписку?",
                                    text = "Подписка «${sub.name}» и все её профили будут удалены с устройства.",
                                    subscription = sub,
                                )
                            },
                        )
                    }

                    if (standalone.isNotEmpty()) {
                        item {
                            Text(
                                text = "БЕЗ ПОДПИСКИ",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.2.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 10.dp),
                            )
                        }
                        items(standalone, key = { it.id }) { profile ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                color = palette.surface,
                                border = BorderStroke(1.dp, palette.outline),
                            ) {
                                ProfileRow(
                                    profile = profile,
                                    selected = state.selectedProfileId == profile.id,
                                    onSelect = { onSelectProfile(profile.id) },
                                    onDelete = {
                                        pendingDelete = PendingDelete(
                                            title = "Удалить профиль?",
                                            text = "Профиль «${profile.name}» будет удалён.",
                                            profile = profile,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text(pending.title, fontWeight = FontWeight.Bold) },
            text = { Text(pending.text, lineHeight = 20.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pending.subscription?.let { onDeleteSubscription(it.id) }
                        pending.profile?.let { onDeleteProfile(it.id) }
                        pendingDelete = null
                    },
                ) {
                    Text("Удалить", color = palette.danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Отмена", color = palette.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun BoxBackground(content: @Composable () -> Unit) {
    val palette = LumaTheme.colors
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        content()
    }
}

@Composable
private fun SubscriptionCard(
    subscription: Subscription,
    profiles: List<VpnProfile>,
    selectedProfileId: String?,
    isRefreshing: Boolean,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (VpnProfile) -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LumaTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.outline),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = subscription.name,
                        color = palette.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatLastUpdated(subscription.lastUpdated),
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                    )
                }
                IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = palette.primary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Обновить подписку",
                            tint = palette.primary,
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Удалить подписку",
                        tint = palette.textSecondary,
                    )
                }
            }

            Spacer(Modifier.height(2.dp))
            if (!subscription.isUnlimited) {
                LinearProgressIndicator(
                    progress = { trafficFraction(subscription) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                    color = if (subscription.isExpired) palette.danger else palette.primary,
                    trackColor = palette.surfaceAlt,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = trafficSummary(subscription),
                color = palette.textSecondary,
                fontSize = 12.sp,
            )

            if (!subscription.lastError.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Ошибка: ${subscription.lastError}",
                    color = palette.danger,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }

            Spacer(Modifier.height(8.dp))
            if (profiles.isEmpty()) {
                Text(
                    text = "Профилей пока нет. Нажмите ⟳, чтобы загрузить подписку.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            } else {
                profiles.forEachIndexed { index, profile ->
                    if (index > 0) {
                        androidx.compose.material3.HorizontalDivider(
                            color = palette.outline.copy(alpha = 0.6f),
                            thickness = 1.dp,
                        )
                    }
                    ProfileRow(
                        profile = profile,
                        selected = selectedProfileId == profile.id,
                        onSelect = { onSelectProfile(profile.id) },
                        onDelete = { onDeleteProfile(profile) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileRow(
    profile: VpnProfile,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LumaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = palette.primary,
                unselectedColor = palette.outline,
            ),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = profile.name,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = palette.accentSoft,
                ) {
                    Text(
                        text = profile.protocolLabel,
                        color = palette.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${profile.server}:${profile.port}",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Удалить профиль",
                tint = palette.textSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
