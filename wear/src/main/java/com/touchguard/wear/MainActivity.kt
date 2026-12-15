package com.touchguard.wear

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchGuardClient.loadTarget(this)
        setContent {
            MaterialTheme {
                WatchGuardScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WatchGuardClient.refreshConnectionAndStatus(this)
        WatchBatteryRelay.sendAndSchedule(this)
    }

    override fun onStop() {
        super.onStop()
        WatchBleGuardClient.disconnect()
    }
}

@Composable
private fun WatchGuardScreen() {
    val context = LocalContext.current
    val state by WatchGuardClient.uiState.collectAsState()

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        WatchGuardClient.refreshConnectionAndStatus(context)
    }

    fun requestBlePermsIfNeeded() {
        if (!WatchBleGuardClient.hasBlePermissions(context)) {
            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            blePermLauncher.launch(perms)
        }
    }

    LaunchedEffect(state.target) {
        if (state.target == GuardTarget.TABLET) {
            requestBlePermsIfNeeded()
        }
        WatchGuardClient.refreshConnectionAndStatus(context)
    }

    val isLocked = state.mode != GuardMode.NONE
    val statusDotColor = when {
        !state.phoneConnected -> Color(0xFFEF4444)
        !state.serviceEnabled -> Color(0xFFF59E0B)
        isLocked -> Color(0xFFEF4444)
        else -> Color(0xFF22C55E)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B12))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Üst hedef seçici (TEL / TAB) + durum
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF131B2E))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TargetChip(
                        label = "TEL",
                        selected = state.target == GuardTarget.PHONE,
                        onClick = { WatchGuardClient.selectTarget(context, GuardTarget.PHONE) }
                    )
                    TargetChip(
                        label = "TAB",
                        selected = state.target == GuardTarget.TABLET,
                        onClick = {
                            requestBlePermsIfNeeded()
                            WatchGuardClient.selectTarget(context, GuardTarget.TABLET)
                        }
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (state.target == GuardTarget.TABLET) requestBlePermsIfNeeded()
                            WatchGuardClient.refreshConnectionAndStatus(context)
                        }
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (state.phoneConnected) {
                                state.phoneName.ifBlank {
                                    if (state.target == GuardTarget.TABLET) "Tablet" else "Telefon"
                                }
                            } else {
                                "Bağlantı Yok"
                            },
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = state.statusMessage,
                        color = if (isLocked) Color(0xFFFCA5A5) else Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Ana Büyük Dondur / Aç Butonu
            val primaryBg = when (state.mode) {
                GuardMode.NONE -> Color(0xFFF59E0B)
                GuardMode.FREEZE, GuardMode.BLACKOUT -> Color(0xFFDC2626)
            }
            val primaryFg = if (state.mode == GuardMode.NONE) Color(0xFF090D16) else Color.White
            val primaryIcon = if (isLocked) Icons.Default.LockOpen else Icons.Default.Lock
            val primaryLabel = if (isLocked) "KİLİDİ AÇ" else "DONDUR"

            Box(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .height(50.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(primaryBg)
                    .clickable {
                        WatchGuardClient.sendCommand(context, WatchGuardClient.PATH_CMD_FREEZE, "toggle")
                    },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = primaryIcon,
                        contentDescription = primaryLabel,
                        tint = primaryFg,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = primaryLabel,
                        color = primaryFg,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Alt İkili Hızlı Butonlar: Siyah Perde + Ekranı Kilitle
            Row(
                modifier = Modifier.fillMaxWidth(0.92f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SecondaryWatchButton(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.DarkMode,
                    label = if (state.mode == GuardMode.BLACKOUT) "Perdeyi Aç" else "Siyah",
                    bg = if (state.mode == GuardMode.BLACKOUT) Color(0xFF7C3AED) else Color(0xFF1E293B),
                    onClick = {
                        WatchGuardClient.sendCommand(context, WatchGuardClient.PATH_CMD_BLACKOUT, "toggle")
                    }
                )

                SecondaryWatchButton(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.PhonelinkLock,
                    label = "Kilitle",
                    bg = Color(0xFF1E293B),
                    onClick = {
                        WatchGuardClient.sendCommand(context, WatchGuardClient.PATH_CMD_LOCK_SCREEN, "now")
                    }
                )
            }
        }
    }
}

@Composable
private fun TargetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFFF59E0B) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF090D16) else Color(0xFF94A3B8),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun SecondaryWatchButton(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    bg: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            color = Color(0xFFE2E8F0),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
