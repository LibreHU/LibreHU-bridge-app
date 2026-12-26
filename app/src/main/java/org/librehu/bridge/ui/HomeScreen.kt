package org.librehu.bridge.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.DriveEta
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import org.librehu.bridge.R
import org.librehu.bridge.data.AutoVisibility
import org.librehu.bridge.data.BridgeClient
import org.librehu.bridge.data.HeadUnit
import org.librehu.bridge.data.LinkState
import org.librehu.bridge.data.Pairing
import org.librehu.bridge.data.PairingCode
import org.librehu.bridge.data.UnitData
import org.librehu.bridge.data.Units
import org.librehu.bridge.data.explain

/** Bluetooth devices paired with the phone, or why they cannot be listed. */
private sealed class Devices {
    data class Paired(
        val list: List<BluetoothDevice>,
    ) : Devices()

    data object Off : Devices()

    data object Denied : Devices()
}

/** The paired head units, pairing another one (QR code or Bluetooth), Android Auto and the app itself. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeScreen(open: (Place) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = BridgeClient.get(context)
    val units by Units.get(context).units.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val pairing by Pairing.state.collectAsStateWithLifecycle()
    var devices by remember { mutableStateOf<Devices?>(null) }
    var forget by rememberSaveable { mutableStateOf<String?>(null) }
    var notLibreHu by rememberSaveable { mutableStateOf(false) }
    val scan =
        rememberLauncherForActivityResult(ScanContract()) { r ->
            val text = r.contents ?: return@rememberLauncherForActivityResult
            val code = PairingCode.parse(text)
            notLibreHu = code == null
            if (code != null) Pairing.start(code.name, confirm = false) { client.pair(code) }
        }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> devices = if (ok) pairedDevices(context) else Devices.Denied }
    val prompt = stringResource(R.string.scan_prompt)

    fun scanQr() {
        Pairing.clear()
        scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false))
    }

    fun pickBluetooth() {
        notLibreHu = false
        Pairing.clear()
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            devices = pairedDevices(context)
        }
    }
    val busy = pairing.name != null
    PageList {
        pairing.name?.let { name ->
            item(key = "pairing") {
                StatusCard(stringResource(R.string.connecting, name), Tone.BUSY, detail = if (pairing.confirm) stringResource(R.string.pair_bt_confirm) else null) {
                    ActionButton(stringResource(android.R.string.cancel), Pairing::clear, emphasis = Emphasis.TEXT)
                }
            }
        }
        val failed = pairing.failed?.explain(context) ?: if (notLibreHu) stringRes(context, R.string.qr_not_librehu) else null
        if (failed != null) {
            item(key = "failed") {
                StatusCard(failed, Tone.ERROR, onClose = {
                    notLibreHu = false
                    Pairing.clear()
                })
            }
        }
        if (units.isEmpty()) {
            item(key = "welcome") { Welcome(!busy, ::scanQr, ::pickBluetooth) }
        } else {
            item(key = "units") { SectionTitle(stringResource(R.string.your_units)) }
            items(units.size, key = { "u/${units[it].fingerprint}" }) { i ->
                val u = units[i]
                UnitLine(u, i, units.size, (state as? LinkState.Connected)?.takeIf { it.unit.fingerprint == u.fingerprint }, { open(Place(Kind.UNIT, u.fingerprint)) }) { forget = u.fingerprint }
            }
            item(key = "pair") { SectionTitle(stringResource(R.string.pair_another)) }
            item(key = "qr") { Line(stringResource(R.string.pair_qr), 0, 2, text = stringResource(R.string.pair_qr_sub), icon = Icons.Default.QrCodeScanner, enabled = !busy, onClick = ::scanQr) }
            item(key = "bt") { Line(stringResource(R.string.pair_bt), 1, 2, text = stringResource(R.string.pair_bt_sub), icon = Icons.Default.Bluetooth, enabled = !busy, onClick = ::pickBluetooth) }
        }
        item(key = "app") { SectionTitle(stringResource(R.string.home_app)) }
        item(key = "auto") {
            Line(
                stringResource(R.string.aa_title),
                0,
                2,
                text = stringResource(if (remember { AutoVisibility.visible(context) }) R.string.aa_on else R.string.aa_off),
                icon = Icons.Outlined.DriveEta,
                trailing = { Arrow() },
            ) { open(Place(Kind.AUTO)) }
        }
        item(key = "info") { Line(stringResource(R.string.info_title), 1, 2, text = stringResource(R.string.home_info), icon = Icons.Outlined.Info, trailing = { Arrow() }) { open(Place(Kind.INFO)) } }
    }
    devices?.let { d ->
        DevicesDialog(d, { devices = null }) { device, name ->
            devices = null
            Pairing.start(name, confirm = true) { client.pair(device) }
        }
    }
    units.firstOrNull { it.fingerprint == forget }?.let { u ->
        ConfirmDialog(stringResource(R.string.forget_title, u.name), stringResource(R.string.forget_text), stringResource(R.string.forget), { forget = null }, danger = true) {
            forget = null
            scope.launch {
                client.forget(u)
                UnitData.forget(u.fingerprint)
            }
        }
    }
}

private fun stringRes(
    context: Context,
    id: Int,
) = context.getString(id)

@SuppressLint("MissingPermission")
private fun pairedDevices(context: Context): Devices {
    val a = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return Devices.Off
    return runCatching { if (a.isEnabled) Devices.Paired(a.bondedDevices.orEmpty().toList()) else Devices.Off }.getOrDefault(Devices.Denied)
}

/** First start: the head unit side, then the two ways to pair. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Welcome(
    enabled: Boolean,
    scanQr: () -> Unit,
    pickBluetooth: () -> Unit,
) = Panel {
    Badge(Icons.Default.DirectionsCar, MaterialShapes.Cookie9Sided.toShape(), 72.dp)
    Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMediumEmphasized)
    listOf(R.string.step_1, R.string.step_2, R.string.step_3).forEachIndexed { i, step ->
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
            Text("${i + 1}", Modifier.widthIn(min = 20.dp), style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(step), style = MaterialTheme.typography.bodyLarge)
        }
    }
    ActionButton(stringResource(R.string.pair_scan), scanQr, Modifier.fillMaxWidth(), Icons.Default.QrCodeScanner, Emphasis.FILLED, MEDIUM, enabled)
    ActionButton(stringResource(R.string.pair_by_bt), pickBluetooth, Modifier.fillMaxWidth(), Icons.Default.Bluetooth, Emphasis.TONAL, MEDIUM, enabled)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnitLine(
    u: HeadUnit,
    index: Int,
    count: Int,
    link: LinkState.Connected?,
    open: () -> Unit,
    forget: () -> Unit,
) = SegmentedListItem(
    onClick = open,
    shapes = ListItemDefaults.segmentedShapes(index, count),
    modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
    leadingContent = { Badge(Icons.Default.DirectionsCar, MaterialShapes.Cookie9Sided.toShape()) },
    trailingContent = { IconKey(Icons.Default.Delete, stringResource(R.string.forget), forget) },
    supportingContent = { Text(if (link == null) stringResource(R.string.unit_open) else stringResource(R.string.connected_via, if (link.address == null) "Bluetooth" else "Wi-Fi")) },
    verticalAlignment = Alignment.CenterVertically,
    colors = lineColors(),
) { Text(u.name, style = MaterialTheme.typography.titleMediumEmphasized) }

@SuppressLint("MissingPermission")
@Composable
private fun DevicesDialog(
    d: Devices,
    onDismiss: () -> Unit,
    onPick: (BluetoothDevice, String) -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pair_by_bt)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(LINE_GAP)) {
                when (d) {
                    is Devices.Paired -> {
                        item { Text(stringResource(if (d.list.isEmpty()) R.string.pair_bt_none else R.string.pair_bt_hint), Modifier.padding(bottom = 12.dp)) }
                        items(d.list.size, key = { d.list[it].address }) { i ->
                            val name = d.list[i].name ?: d.list[i].address
                            Line(name, i, d.list.size, icon = Icons.Default.Bluetooth) { onPick(d.list[i], name) }
                        }
                    }
                    Devices.Off -> item { Text(stringResource(R.string.err_bluetooth_off)) }
                    Devices.Denied -> item { Text(stringResource(R.string.pair_bt_denied)) }
                }
            }
        },
        confirmButton = {
            val settings =
                when {
                    d is Devices.Denied -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    d is Devices.Off || d is Devices.Paired && d.list.isEmpty() -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    else -> null
                }
            if (settings != null) {
                ActionButton(stringResource(R.string.open_settings), {
                    onDismiss()
                    runCatching { context.startActivity(settings) }
                }, emphasis = Emphasis.FILLED)
            }
        },
        dismissButton = { ActionButton(stringResource(android.R.string.cancel), onDismiss, emphasis = Emphasis.TEXT) },
    )
}
