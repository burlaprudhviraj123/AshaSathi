package org.arogyasathi.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.arogyasathi.app.data.GovernmentHealthRecord
import org.arogyasathi.app.data.GovernmentRecordStore
import org.arogyasathi.app.sync.GovernmentMcpClient

@Composable
fun GovernmentMcpCard(currentLanguage: AppLanguage) {
    val context = LocalContext.current
    val isTe = currentLanguage == AppLanguage.TELUGU
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { context.getSharedPreferences("arogyasathi_mcp", Context.MODE_PRIVATE) }
    val store = remember(context) { GovernmentRecordStore(context) }

    var serverUrl by remember {
        val saved = prefs.getString("mcp_base_url", GovernmentMcpClient.DEFAULT_BASE_URL)
        val initial = if (saved.isNullOrBlank() || saved == "http://127.0.0.1:8000") {
            GovernmentMcpClient.DEFAULT_BASE_URL
        } else {
            saved
        }
        mutableStateOf(initial)
    }
    var connected by remember { mutableStateOf(prefs.getBoolean("mcp_connected", false)) }
    var syncing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf(store.load(500)) }
    var recordCount by remember { mutableIntStateOf(store.count()) }
    var showAllDialog by remember { mutableStateOf(false) }

    val client = remember {
        GovernmentMcpClient(baseUrl = { serverUrl.trim().ifBlank { GovernmentMcpClient.DEFAULT_BASE_URL } })
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, BorderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = PrimaryTeal.copy(alpha = 0.12f),
                ) {
                    Icon(
                        Icons.Rounded.AccountBalance,
                        contentDescription = "Government MCP",
                        tint = PrimaryTeal,
                        modifier = Modifier.padding(9.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (isTe) "ప్రభుత్వ ఆరోగ్య డేటా (MCP)" else "Government Health Data (MCP)",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Text(
                        "MoSPI e-Sankhyiki · NSS71H",
                        fontSize = 11.sp,
                        color = TextSecondary,
                    )
                }
                Icon(
                    if (connected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                    contentDescription = "MCP connection status",
                    tint = if (connected) PrimaryTeal else TextSecondary,
                )
            }

            OutlinedTextField(
                value = serverUrl,
                onValueChange = {
                    serverUrl = it
                    prefs.edit().putString("mcp_base_url", it.trim()).apply()
                },
                label = { Text(if (isTe) "MCP సర్వర్ URL" else "MCP Server URL", fontSize = 12.sp) },
                placeholder = { Text(GovernmentMcpClient.DEFAULT_BASE_URL, fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )

            Text(
                statusText ?: (
                    if (isTe)
                        "కనెక్ట్ చేసి, MoSPI పబ్లిక్ సర్వే డేటాను ఈ ఫోన్‌లో స్థానికంగా సింక్ చేయండి."
                    else
                        "Connect to the MoSPI MCP server, then sync public survey records offline."
                ),
                fontSize = 12.sp,
                color = TextSecondary,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            syncing = true
                            statusText = if (isTe) "MoSPI e-Sankhyiki కి కనెక్ట్ అవుతోంది…" else "Connecting to MoSPI e-Sankhyiki…"
                            try {
                                val st = client.connect()
                                connected = st.connected
                                prefs.edit().putBoolean("mcp_connected", true).apply()
                                statusText = "${st.source} · ${st.availableIndicators} indicators available"
                                Toast.makeText(context, "Government MCP connected", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                connected = false
                                prefs.edit().putBoolean("mcp_connected", false).apply()
                                statusText = "Connection failed: ${e.message ?: "server unavailable"}"
                            } finally {
                                syncing = false
                            }
                        }
                    },
                    enabled = !syncing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Text(
                        if (connected) (if (isTe) "కనెక్ట్ అయింది" else "Connected")
                        else (if (isTe) "కనెక్ట్ చేయండి" else "Connect"),
                        fontSize = 13.sp,
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            syncing = true
                            statusText = if (isTe) "ప్రభుత్వ రికార్డులు సింక్ అవుతున్నాయి…" else "Syncing government records locally…"
                            try {
                                val res = client.syncSnapshot { page, total, loaded ->
                                    statusText = if (isTe) {
                                        "పేజీ $page / $total సింక్ అవుతోంది ($loaded రికార్డులు)…"
                                    } else {
                                        "Syncing page $page / $total ($loaded records)…"
                                    }
                                }
                                store.replaceAll(res.records)
                                records = store.load(500)
                                recordCount = store.count()
                                statusText = "${res.source} · ${res.recordCount} records saved locally"
                                prefs.edit().putLong("mcp_last_sync_ms", System.currentTimeMillis()).apply()
                                Toast.makeText(context, "Synced ${res.recordCount} local records", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                statusText = "Sync failed: ${e.message ?: "server unavailable"}"
                            } finally {
                                syncing = false
                            }
                        }
                    },
                    enabled = connected && !syncing,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Text(
                        if (syncing) (if (isTe) "సింక్ అవుతోంది…" else "Syncing…")
                        else (if (isTe) "డేటా సింక్" else "Sync Data"),
                        fontSize = 13.sp,
                    )
                }
            }

            if (recordCount > 0) {
                Text(
                    if (isTe) "స్థానికంగా సేవ్ చేసిన రికార్డులు: $recordCount"
                    else "Stored locally on this phone: $recordCount records",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PrimaryTeal,
                )
                records.take(3).forEach { record ->
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(record.indicator, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            "${record.value}${if (record.unit.isBlank()) "" else " ${record.unit}"} · ${record.geography}",
                            fontSize = 11.sp,
                            color = PrimaryTeal,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showAllDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                ) {
                    Text(
                        if (isTe) "అన్ని రికార్డులు చూడండి ($recordCount)" else "View All Local Records ($recordCount)",
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }

    if (showAllDialog) {
        Dialog(
            onDismissRequest = { showAllDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            LocalGovernmentDataDialogContent(
                records = records,
                recordCount = recordCount,
                isTe = isTe,
                onBack = { showAllDialog = false },
            )
        }
    }
}

@Composable
private fun LocalGovernmentDataDialogContent(
    records: List<GovernmentHealthRecord>,
    recordCount: Int,
    isTe: Boolean,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = if (isTe) "వెనక్కి" else "Back",
                    tint = TextPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Column {
                Text(
                    if (isTe) "స్థానిక MCP ప్రభుత్వ డేటా" else "Local MCP Government Data",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Text(
                    if (isTe) "$recordCount రికార్డులు" else "$recordCount records stored offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(records, key = { it.id }) { record ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, BorderSubtle),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(record.indicator, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                        Text(
                            "${record.value}${if (record.unit.isBlank()) "" else " ${record.unit}"}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = PrimaryTeal,
                        )
                        HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                        McpDetailRow(if (isTe) "ప్రాంతం" else "Geography", record.geography)
                        McpDetailRow(if (isTe) "స్థాయి" else "Level", record.geographicLevel)
                        McpDetailRow(if (isTe) "నివేదిక కాలం" else "Period", record.reportingPeriod.ifBlank { "Not provided" })
                        McpDetailRow(if (isTe) "మూలం" else "Source", record.source)
                    }
                }
            }
        }
    }
}

@Composable
private fun McpDetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, modifier = Modifier.weight(0.34f), fontSize = 12.sp, color = TextSecondary)
        Text(value, modifier = Modifier.weight(0.66f), fontSize = 12.sp, color = TextPrimary)
    }
}
