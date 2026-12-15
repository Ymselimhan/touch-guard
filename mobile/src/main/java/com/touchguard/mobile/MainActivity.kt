package com.touchguard.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.wearable.Wearable

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFF59E0B),
                    background = Color(0xFF090D16),
                    surface = Color(0xFF131B2E)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PhoneGuardScreen()
                }
            }
        }
    }
}

@Composable
private fun PhoneGuardScreen() {
    val context = LocalContext.current
    val guardState by TouchGuardAccessibilityService.state.collectAsState()
    val bleWatchName by TouchGuardBleServer.connectedWatchName.collectAsState()
    val bleAdvertising by TouchGuardBleServer.advertising.collectAsState()
    var watchName by remember { mutableStateOf<String?>(null) }
    var hasBlePerm by remember { mutableStateOf(TouchGuardBleServer.hasBlePermissions(context)) }
    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var ignoringBatteryOpt by remember {
        mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName))
    }

    val blePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasBlePerm = TouchGuardBleServer.hasBlePermissions(context)
        if (hasBlePerm) {
            TouchGuardBleServer.start(context)
        }
    }

    fun refreshWatchNodes() {
        ignoringBatteryOpt = powerManager.isIgnoringBatteryOptimizations(context.packageName)
        hasBlePerm = TouchGuardBleServer.hasBlePermissions(context)
        if (hasBlePerm) {
            TouchGuardBleServer.start(context)
        }
        Wearable.getNodeClient(context).connectedNodes
            .addOnSuccessListener { nodes ->
                watchName = nodes.firstOrNull()?.displayName
                TouchGuardAccessibilityService.broadcastStateToWatch(context)
            }
            .addOnFailureListener {
                watchName = null
            }
    }

    LaunchedEffect(Unit) {
        if (!hasBlePerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blePermLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            )
        }
        refreshWatchNodes()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = Color(0xFFF59E0B)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "TouchGuard",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Saatten Dokunmatik & Ekran Kilidi",
                        fontSize = 13.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
            IconButton(onClick = { refreshWatchNodes() }) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Yenile",
                    tint = Color(0xFF94A3B8)
                )
            }
        }

        // Saat Bağlantı Kartı
        val activeWatchName = watchName ?: bleWatchName
        val connectionSubtitle = when {
            watchName != null -> "Wear DataLayer + BLE aktif (Wi-Fi gerekmez)"
            bleWatchName != null -> "BLE Doğrudan Bağlantı (Tablet Modu)"
            bleAdvertising -> "BLE Yayın Açık — Saatten TABLET sekmesiyle bağlan"
            !hasBlePerm -> "Tablet bağlantısı için Bluetooth izni gerekli"
            else -> "Bluetooth / BLE (Wi-Fi gerekmez)"
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131B2E))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Watch,
                    contentDescription = null,
                    tint = when {
                        activeWatchName != null -> Color(0xFF22C55E)
                        bleAdvertising -> Color(0xFFF59E0B)
                        else -> Color(0xFFEF4444)
                    }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = if (activeWatchName != null) "Saat Bağlı: $activeWatchName" else "Bağlı Saat Bulunamadı",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = connectionSubtitle,
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Erişilebilirlik İzin Kartı
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (guardState.serviceEnabled) Color(0xFF0F291E) else Color(0xFF2B1717)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (guardState.serviceEnabled) {
                        "Erişilebilirlik Servisi: AKTİF"
                    } else {
                        "Erişilebilirlik Servisi: KAPALI"
                    },
                    color = if (guardState.serviceEnabled) Color(0xFF4ADE80) else Color(0xFFF87171),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                if (!guardState.serviceEnabled) {
                    Text(
                        text = "1) Aşağıdaki butondan Erişilebilirlik → Yüklü uygulamalar → TouchGuard Dokunmatik Kilidi'ni aç.\n" +
                            "2) Samsung One UI 'Kısıtlı ayar' uyarısı verirse: Ayarlar → Uygulamalar → TouchGuard → Sağ üst ⋮ → Kısıtlı ayarlara izin ver.",
                        color = Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    Button(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                    ) {
                        Text("Erişilebilirlik Ayarlarını Aç", color = Color(0xFF090D16), fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        text = "Hazır! Artık Galaxy Watch 7'den tek dokunuşla telefonu dondurabilir, siyah perde açabilir veya ekranı kilitleyebilirsin.",
                        color = Color(0xFFD1FAE5),
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Pil Optimizasyonu (Samsung Freecess Koruması)
        if (!ignoringBatteryOpt) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2111))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Pil Optimizasyonu: KISITLI",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Samsung arka plan dondurucusu (Freecess) servisi uyutabilir. Kesintisiz kilit için 'Kısıtlanmamış' izni ver.",
                        color = Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    Button(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                    ) {
                        Text("Pil Kısıtlamasını Kaldır", color = Color(0xFF090D16), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Acil Çıkış Hatırlatması
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF131B2E))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Telefon Tuş Kısayolları",
                    color = Color(0xFFF59E0B),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "• 1. Basış (Dondur): Ses Artırma + Ses Kısma tuşlarına aynı anda bas.\n" +
                        "• 2. Basış (Siyah Perde): Dondurulduktan sonra Ses Artırma + Ses Kısma'ya bir kez daha bas.\n" +
                        "• Gizli Acil Açma: Saat yanında değilse Ses Kısma tuşuna 2.5 saniye içinde art arda 5 kez bas.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }
        }

        // Yerel Test Butonları
        if (guardState.serviceEnabled) {
            Text(
                text = "Telefondan Hızlı Test",
                color = Color(0xFF94A3B8),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        TouchGuardAccessibilityService.instance?.setMode(GuardMode.FREEZE)
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFF090D16))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dondur", color = Color(0xFF090D16), fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        TouchGuardAccessibilityService.instance?.setMode(GuardMode.BLACKOUT)
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155))
                ) {
                    Icon(Icons.Default.DarkMode, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Siyah Perde", color = Color.White)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        TouchGuardAccessibilityService.instance?.lockScreenNow()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PhonelinkLock, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Ekranı Kilitle")
                }

                if (guardState.mode != GuardMode.NONE) {
                    OutlinedButton(
                        onClick = {
                            TouchGuardAccessibilityService.instance?.setMode(GuardMode.NONE)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Kilidi Aç")
                    }
                }
            }
        }
    }
}
