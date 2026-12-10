package com.pocketsamp.ui.screen

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketsamp.R
import com.pocketsamp.data.model.ProcessState
import com.pocketsamp.data.model.RunnerUiState
import com.pocketsamp.ui.theme.DarkBackground
import com.pocketsamp.ui.theme.DarkSurface
import com.pocketsamp.ui.theme.DarkSurfaceVariant
import com.pocketsamp.ui.theme.PrimaryBlue
import com.pocketsamp.ui.theme.Separator
import com.pocketsamp.ui.theme.StatusGreen
import com.pocketsamp.ui.theme.StatusOrange
import com.pocketsamp.ui.theme.StatusRed
import com.pocketsamp.ui.theme.TerminalBackground
import com.pocketsamp.ui.theme.TerminalGreen
import com.pocketsamp.ui.theme.TextPrimary
import com.pocketsamp.ui.theme.TextSecondary
import com.pocketsamp.ui.theme.TextTertiary

// Desain iOS AMOLED: hitam pekat, kartu abu gelap iOS, aksen biru sistem.
// Tanpa gradien, tanpa glow, tanpa bayangan — bersih seperti aplikasi iOS bawaan.

private val CardShape = RoundedCornerShape(16.dp)
private val ButtonShape = RoundedCornerShape(12.dp)
private val InnerShape = RoundedCornerShape(10.dp)

@Composable
fun DashboardScreen(
    uiState: RunnerUiState,
    onToggleDatabase: () -> Unit,
    onToggleServer: () -> Unit,
    onSelectFolder: () -> Unit,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val fullscreenListState = rememberLazyListState()
    var logExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.logs.size) {
        if (uiState.logs.isNotEmpty()) {
            listState.animateScrollToItem(uiState.logs.size - 1)
        }
    }

    LaunchedEffect(uiState.logs.size, logExpanded) {
        if (logExpanded && uiState.logs.isNotEmpty()) {
            fullscreenListState.animateScrollToItem(uiState.logs.size - 1)
        }
    }

    Scaffold(containerColor = DarkBackground) { innerPadding ->
        if (logExpanded) {
            // Log fullscreen: enak dibaca & di-screenshot, tap Perkecil untuk kembali.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.card_log_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onClearLogs) {
                            Text(
                                text = stringResource(R.string.btn_clear_log),
                                color = PrimaryBlue,
                                fontSize = 15.sp
                            )
                        }
                        TextButton(onClick = { logExpanded = false }) {
                            Text(
                                text = stringResource(R.string.btn_collapse_log),
                                color = PrimaryBlue,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(TerminalBackground)
                        .border(0.5.dp, Separator, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    if (uiState.logs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.log_empty),
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    } else {
                        LazyColumn(
                            state = fullscreenListState,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(uiState.logs) { log ->
                                Text(
                                    text = log,
                                    color = TerminalGreen,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }
            }
        } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Judul besar ala iOS Large Title
            item {
                Column(modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                    Text(
                        text = "PocketSAMP",
                        style = MaterialTheme.typography.displaySmall
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Server SA-MP di HP kamu",
                        fontSize = 15.sp,
                        color = TextSecondary
                    )
                }
            }

            // Banner error (kalau ada)
            if (uiState.errorMessage != null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .background(StatusRed.copy(alpha = 0.15f))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            color = StatusRed,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            // Progres instalasi (muncul saat ekstraksi aset berjalan)
            if (uiState.installProgress.isInstalling) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .background(DarkSurface)
                            .padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Menginstal PocketSAMP",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "${(uiState.installProgress.fraction * 100).toInt()}%",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = TextPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { uiState.installProgress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = PrimaryBlue,
                            trackColor = DarkSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Langkah ${uiState.installProgress.currentStep}/${uiState.installProgress.totalSteps} · ${uiState.installProgress.stepLabel}",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Jangan tutup aplikasi selama instalasi.",
                            fontSize = 13.sp,
                            color = TextTertiary
                        )
                    }
                }
            }

            // 1. Status sistem (IP, suhu, RAM) — kartu ringkas ala iOS
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(DarkSurface)
                        .padding(16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.card_system_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatCell(
                            label = stringResource(R.string.label_ip_address),
                            value = uiState.hardwareStats.ipAddress,
                            valueColor = TextPrimary,
                            modifier = Modifier.weight(1.4f)
                        )
                        StatCell(
                            label = stringResource(R.string.label_battery_temp),
                            value = "${uiState.hardwareStats.batteryTemp} °C",
                            valueColor = run {
                                val t = uiState.hardwareStats.batteryTemp
                                if (t < 38f) StatusGreen else if (t < 43f) StatusOrange else StatusRed
                            },
                            modifier = Modifier.weight(1f)
                        )
                        StatCell(
                            label = stringResource(R.string.label_ram_usage),
                            value = "${uiState.hardwareStats.ramUsedMb} / ${uiState.hardwareStats.ramTotalMb} MB",
                            valueColor = TextPrimary,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }
            }

            // 2. Database & phpMyAdmin
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(DarkSurface)
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.card_database_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        StatusPill(state = uiState.databaseState)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.desc_database),
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosButton(
                            text = if (uiState.databaseState == ProcessState.RUNNING)
                                stringResource(R.string.btn_stop_db)
                            else
                                stringResource(R.string.btn_start_db),
                            onClick = onToggleDatabase,
                            containerColor = if (uiState.databaseState == ProcessState.RUNNING) StatusRed else PrimaryBlue,
                            modifier = Modifier.weight(1f)
                        )
                        IosButton(
                            text = stringResource(R.string.btn_open_pma),
                            onClick = {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("http://127.0.0.1:8080/phpmyadmin")
                                )
                                context.startActivity(intent)
                            },
                            enabled = uiState.databaseState == ProcessState.RUNNING,
                            containerColor = DarkSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Server SA-MP
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(DarkSurface)
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.card_server_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        StatusPill(state = uiState.serverState)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.desc_server),
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    // Folder server — sel ala iOS dengan chevron
                    Text(
                        text = stringResource(R.string.label_server_folder),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(InnerShape)
                            .background(DarkSurfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = uiState.serverDirectory
                                ?: stringResource(R.string.folder_not_selected),
                            color = if (uiState.serverDirectory != null) TextPrimary else TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Alamat koneksi (muncul saat server jalan)
                    if (uiState.serverState == ProcessState.RUNNING) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(InnerShape)
                                .background(StatusGreen.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(StatusGreen, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Konek dari SA-MP: ${uiState.hardwareStats.ipAddress}:7777",
                                color = StatusGreen,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosButton(
                            text = stringResource(R.string.btn_select_folder),
                            onClick = onSelectFolder,
                            enabled = uiState.serverState == ProcessState.STOPPED,
                            containerColor = DarkSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IosButton(
                            text = if (uiState.serverState == ProcessState.RUNNING)
                                stringResource(R.string.btn_stop_server)
                            else
                                stringResource(R.string.btn_start_server),
                            onClick = onToggleServer,
                            enabled = uiState.serverDirectory != null,
                            containerColor = if (uiState.serverState == ProcessState.RUNNING) StatusRed else StatusGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 4. Log realtime
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(DarkSurface)
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.card_log_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { logExpanded = true }) {
                                Text(
                                    text = stringResource(R.string.btn_expand_log),
                                    color = PrimaryBlue,
                                    fontSize = 14.sp
                                )
                            }
                            TextButton(onClick = onClearLogs) {
                                Text(
                                    text = stringResource(R.string.btn_clear_log),
                                    color = PrimaryBlue,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(TerminalBackground)
                            .border(0.5.dp, Separator, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        if (uiState.logs.isEmpty()) {
                            Text(
                                text = stringResource(R.string.log_empty),
                                color = TextSecondary,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(uiState.logs) { log ->
                                    Text(
                                        text = log,
                                        color = TerminalGreen,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Jarak bawah biar kartu terakhir tidak nempel tepi layar
            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
        }
    }
}

/** Tombol ala iOS: isi penuh, sudut membulat, tanpa outline. */
@Composable
private fun IosButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color.White,
            disabledContainerColor = DarkSurfaceVariant.copy(alpha = 0.5f),
            disabledContentColor = TextTertiary
        )
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Sel statistik kecil (label abu + nilai putih). */
@Composable
private fun StatCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(text = label, fontSize = 12.sp, color = TextSecondary)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}

/** Pil status ala iOS: titik + teks, latar warna status yang redup. */
@Composable
fun StatusPill(state: ProcessState) {
    val (color, textRes) = when (state) {
        ProcessState.STOPPED -> StatusRed to R.string.status_stopped
        ProcessState.STARTING -> StatusOrange to R.string.status_starting
        ProcessState.RUNNING -> StatusGreen to R.string.status_running
        ProcessState.ERROR -> StatusRed to R.string.status_error
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(textRes),
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun StatusIndicator(state: ProcessState) {
    StatusPill(state)
}
