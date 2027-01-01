package com.luma.vpn.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.luma.vpn.data.AppRoutingMode
import com.luma.vpn.data.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
)

@Composable
fun AppRoutingScreen(
    state: AppState,
    onBack: () -> Unit,
    onModeChange: (AppRoutingMode) -> Unit,
    onPackagesChange: (List<String>) -> Unit,
) {
    val palette = LumaTheme.colors
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { loadInstalledApps(context) }
    }

    val mode = state.appRoutingMode
    val selected = state.appRoutingPackages

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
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
                    text = "Маршрутизация приложений",
                    color = palette.textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Выберите, какие приложения используют VPN.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                )
                ModeRow(
                    title = "Все приложения",
                    subtitle = "Весь трафик идёт через VPN",
                    selected = mode == AppRoutingMode.OFF,
                    onClick = { onModeChange(AppRoutingMode.OFF) },
                )
                ModeRow(
                    title = "Кроме выбранных",
                    subtitle = "Выбранные приложения идут напрямую, остальные — через VPN",
                    selected = mode == AppRoutingMode.EXCLUDE,
                    onClick = { onModeChange(AppRoutingMode.EXCLUDE) },
                )
                ModeRow(
                    title = "Только выбранные",
                    subtitle = "VPN работает только для выбранных приложений",
                    selected = mode == AppRoutingMode.INCLUDE,
                    onClick = { onModeChange(AppRoutingMode.INCLUDE) },
                )
            }

            if (mode == AppRoutingMode.OFF) {
                Spacer(Modifier.height(12.dp))
            } else {
                val selectedSet = selected.toSet()
                val message = when {
                    mode == AppRoutingMode.INCLUDE && selected.isEmpty() ->
                        "Пока ничего не выбрано — VPN работает для всех приложений."
                    mode == AppRoutingMode.EXCLUDE && selected.isEmpty() ->
                        "Пока ничего не выбрано — VPN работает для всех приложений."
                    else -> "Выбрано: ${selected.size}"
                }
                Text(
                    text = message,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    placeholder = { Text("Поиск приложений", color = palette.textSecondary) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textSecondary)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = palette.outline,
                    ),
                )

                val loaded = apps
                if (loaded == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 30.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = palette.primary, strokeWidth = 2.dp)
                    }
                } else {
                    val filtered = remember(loaded, query) {
                        val q = query.trim().lowercase()
                        if (q.isEmpty()) loaded
                        else loaded.filter {
                            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (filtered.isEmpty()) {
                            item {
                                Text(
                                    text = "Приложения не найдены",
                                    color = palette.textSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 16.dp),
                                )
                            }
                        }
                        items(filtered, key = { it.packageName }) { app ->
                            val checked = app.packageName in selectedSet
                            val next = if (checked) selected - app.packageName else selected + app.packageName
                            AppRow(
                                app = app,
                                checked = checked,
                                onClick = { onPackagesChange(next) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LumaTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) palette.accentSoft else palette.surface,
        border = BorderStroke(1.dp, if (selected) palette.primary else palette.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(
                    selectedColor = palette.primary,
                    unselectedColor = palette.textSecondary,
                ),
            )
            Spacer(Modifier.width(4.dp))
            Column {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val palette = LumaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app.icon != null) {
            Image(
                bitmap = app.icon,
                contentDescription = null,
                modifier = Modifier.size(34.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceAlt),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                color = palette.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.packageName,
                color = palette.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = { onClick() },
            colors = CheckboxDefaults.colors(
                checkedColor = palette.primary,
                uncheckedColor = palette.textSecondary,
                checkmarkColor = palette.onPrimary,
            ),
        )
    }
}

private fun loadInstalledApps(context: android.content.Context): List<AppEntry> {
    val pm = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(launcherIntent, 0)
    }
    val ownPackage = context.packageName
    val seen = HashSet<String>()
    val result = ArrayList<AppEntry>()
    for (info in activities) {
        val appInfo: ApplicationInfo = info.activityInfo?.applicationInfo ?: continue
        val pkg = appInfo.packageName
        if (pkg == ownPackage || !seen.add(pkg)) continue
        val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg)
        val icon: ImageBitmap? = runCatching {
            val drawable = appInfo.loadIcon(pm)
            drawable.toBitmap(96, 96, Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
        result += AppEntry(pkg, label, icon)
    }
    return result.sortedBy { it.label.lowercase() }
}
