package zw.co.wimbrooke.nativeapp

import android.app.PendingIntent

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID

/**
 * Native raw thermal-printer transports.
 * Bluetooth Classic uses the standard Serial Port Profile (SPP).
 * USB uses Android USB Host bulk OUT endpoints.
 * ESC/POS is the initial command dialect; vendor-specific protocols need profiles/drivers.
 */
private val PrinterPage = Color(0xFFEEF3FA)
private val PrinterCard = Color(0xFFFFFFFF)
private val PrinterNavy = Color(0xFF14213D)
private val PrinterMuted = Color(0xFF5A6B82)
private val PrinterCobalt = Color(0xFF1646A7)

internal object NativePrinterSession {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    @Volatile private var bluetoothSocket: BluetoothSocket? = null
    @Volatile private var usbManager: UsbManager? = null
    @Volatile private var usbDevice: UsbDevice? = null
    @Volatile private var usbInterface: android.hardware.usb.UsbInterface? = null
    @Volatile private var usbConnection: android.hardware.usb.UsbDeviceConnection? = null
    @Volatile private var usbOut: android.hardware.usb.UsbEndpoint? = null
    private val sendMutex = kotlinx.coroutines.sync.Mutex()

    @Synchronized fun disconnect() {
        try { bluetoothSocket?.close() } catch (_: Exception) {}
        bluetoothSocket = null
        try {
            val connection = usbConnection
            val iface = usbInterface
            if (connection != null && iface != null) connection.releaseInterface(iface)
            connection?.close()
        } catch (_: Exception) {}
        usbConnection = null
        usbInterface = null
        usbOut = null
        usbDevice = null
        usbManager = null
    }

    fun connectedName(): String? =
        if (bluetoothSocket?.isConnected == true) "Bluetooth printer"
        else if (usbConnection != null && usbOut != null) "USB printer"
        else null

    suspend fun connectBluetooth(context: Context, device: BluetoothDevice) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) throw SecurityException("Allow Nearby devices permission before connecting.")
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: throw IOException("This Android device has no Bluetooth adapter.")
        // This screen connects only to already-paired devices; avoid discovery APIs so BLUETOOTH_SCAN is not required.
        disconnect()
        val socket = device.createRfcommSocketToServiceRecord(sppUuid)
        try {
            socket.connect()
            bluetoothSocket = socket
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
            throw IOException("Could not connect to this printer using Bluetooth Classic SPP. Pair it in Android settings and confirm it supports ESC/POS SPP.", e)
        }
    }

    suspend fun connectUsb(context: Context, device: UsbDevice) = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        if (!manager.hasPermission(device)) throw SecurityException("USB permission has not been granted for this printer.")
        var chosenInterface: android.hardware.usb.UsbInterface? = null
        var outEndpoint: android.hardware.usb.UsbEndpoint? = null
        // Prefer standard USB Printer class (class code 7), then generic ESC/POS bulk OUT.
        for (pass in 0..1) {
            for (i in 0 until device.interfaceCount) {
                val candidate = device.getInterface(i)
                val isPrinterClass = candidate.interfaceClass == 7
                if ((pass == 0 && !isPrinterClass) || (pass == 1 && isPrinterClass)) continue
                for (e in 0 until candidate.endpointCount) {
                    val endpoint = candidate.getEndpoint(e)
                    if (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        endpoint.direction == UsbConstants.USB_DIR_OUT
                    ) {
                        chosenInterface = candidate
                        outEndpoint = endpoint
                        break
                    }
                }
                if (outEndpoint != null) break
            }
            if (outEndpoint != null) break
        }
        val iface = chosenInterface ?: throw IOException("No USB bulk-output interface was found. This device may need a model-specific driver.")
        val endpoint = outEndpoint ?: throw IOException("No USB printer output endpoint was found.")
        disconnect()
        val connection = manager.openDevice(device) ?: throw IOException("Android could not open this USB printer.")
        if (!connection.claimInterface(iface, true)) {
            connection.close()
            throw IOException("Could not claim the USB printer interface.")
        }
        usbManager = manager
        usbDevice = device
        usbInterface = iface
        usbConnection = connection
        usbOut = endpoint
    }

    suspend fun send(bytes: ByteArray) = sendMutex.withLock {
      withContext(Dispatchers.IO) {
        val bt = bluetoothSocket
        if (bt?.isConnected == true) {
            bt.outputStream.useOutput(bytes)
            return@withContext
        }
        val connection = usbConnection
        val endpoint = usbOut
        if (connection != null && endpoint != null) {
            var offset = 0
            while (offset < bytes.size) {
                val count = minOf(4096, bytes.size - offset)
                val chunk = bytes.copyOfRange(offset, offset + count)
                val written = connection.bulkTransfer(endpoint, chunk, chunk.size, 10000)
                if (written <= 0) throw IOException("USB printer stopped accepting data. Sent $offset of ${bytes.size} bytes.")
                offset += written
            }
            return@withContext
        }
        throw IOException("No thermal printer is connected.")
      }
    }

    private fun java.io.OutputStream.useOutput(bytes: ByteArray) {
        write(bytes)
        flush()
    }
}

@Composable
internal fun NativePrinterScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val adapter = remember { BluetoothAdapter.getDefaultAdapter() }
    val usbManager = remember { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    var paired by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var usbDevices by remember { mutableStateOf<List<UsbDevice>>(emptyList()) }
    var connected by remember { mutableStateOf(NativePrinterSession.connectedName()) }
    var message by remember { mutableStateOf("Choose a paired Bluetooth printer or connect a USB/OTG printer.") }
    var busy by remember { mutableStateOf(false) }
    var hasBtPermission by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
    }
    // The screen lists paired devices only; it does not perform Bluetooth scanning.
    val btPermissions = remember {
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
        else emptyArray()
    }
    val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasBtPermission = Build.VERSION.SDK_INT < 31 ||
            result[Manifest.permission.BLUETOOTH_CONNECT] == true
        if (hasBtPermission) {
            try { paired = adapter?.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList() }
            catch (e: Exception) { message = e.message ?: "Could not read paired Bluetooth devices." }
        } else message = "Bluetooth permission was not granted."
    }

    fun refreshDevices() {
        usbDevices = usbManager.deviceList.values.toList()
        if (hasBtPermission) {
            try { paired = adapter?.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList() }
            catch (e: Exception) { message = e.message ?: "Bluetooth is unavailable." }
        }
        connected = NativePrinterSession.connectedName()
    }

    DisposableEffect(Unit) {
        refreshDevices()
        onDispose { }
    }

    Column(Modifier.fillMaxSize().background(PrinterPage).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = PrinterCard), border = BorderStroke(1.dp, Color(0xFFE2E8F0)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 12.dp)) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 3.dp), colors = ButtonDefaults.textButtonColors(contentColor = PrinterCobalt)) {
                    Text("‹  WORKSPACE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text("Bluetooth Devices", color = PrinterNavy, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text("Connect and manage receipt printers", color = PrinterMuted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Card(colors = CardDefaults.cardColors(containerColor = PrinterCard)) {
            Column(Modifier.padding(14.dp)) {
                Text(if (connected == null) "NO PRINTER CONNECTED" else "CONNECTED · $connected",
                    color = if (connected == null) Color(0xFFB45309) else Color(0xFF156B3E), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                Text("Initial driver: ESC/POS. Some printers use proprietary commands and require a model-specific profile.",
                    color = PrinterMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            if (!hasBtPermission && btPermissions.isNotEmpty()) permissionLauncher.launch(btPermissions)
            else refreshDevices()
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = PrinterCobalt, contentColor = Color.White), shape = RoundedCornerShape(13.dp)) { Text("REFRESH PRINTERS", fontWeight = FontWeight.Bold) }
        OutlinedButton(onClick = {
            try { context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { message = e.message ?: "Could not open Bluetooth settings." }
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = PrinterCobalt), border = BorderStroke(1.dp, Color(0xFFB8CBE8)), shape = RoundedCornerShape(13.dp)) { Text("PAIR A BLUETOOTH PRINTER", fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(10.dp))
        Text("PAIRED BLUETOOTH PRINTERS", color = PrinterNavy, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        if (paired.isEmpty()) {
            Text("No paired Bluetooth printers found. Pair a printer in Android settings, then refresh.", color = PrinterMuted, style = MaterialTheme.typography.bodySmall)
        }
        paired.forEach { device ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                colors = CardDefaults.cardColors(containerColor = PrinterCard), border = BorderStroke(1.dp, Color(0xFFE2E8F0)), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(device.name ?: "Bluetooth device", color = PrinterNavy)
                        Text(device.address, color = Color(0xFF9EABC2), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            try {
                                NativePrinterSession.connectBluetooth(context, device)
                                connected = device.name ?: device.address
                                message = "Bluetooth connection established. ESC/POS compatibility has not yet been physically tested."
                            } catch (e: Exception) { message = e.message ?: "Bluetooth connection failed." }
                            finally { busy = false }
                        }
                    }) { Text("CONNECT", fontWeight = FontWeight.Bold) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("USB / OTG PRINTERS", color = PrinterNavy, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        if (usbDevices.isEmpty()) {
            Text("No USB devices detected. Connect a printer using a compatible USB/OTG adapter, then refresh.", color = Color(0xFF9EABC2), style = MaterialTheme.typography.bodySmall)
        }
        usbDevices.forEach { device ->
            Card(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF101827))) {
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(device.productName ?: "USB device ${device.deviceId}", color = Color.White)
                        Text("VID ${device.vendorId} · PID ${device.productId}", color = Color(0xFF9EABC2), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = !busy, onClick = {
                        if (usbManager.hasPermission(device)) {
                            scope.launch {
                                busy = true
                                try {
                                    NativePrinterSession.connectUsb(context, device)
                                    connected = device.productName ?: "USB printer"
                                    message = "USB interface connected. ESC/POS compatibility has not yet been physically tested."
                                } catch (e: Exception) { message = e.message ?: "USB connection failed." }
                                finally { busy = false }
                            }
                        } else {
                            val action = context.packageName + ".USB_PRINTER_PERMISSION"
                            val permissionIntent = PendingIntent.getBroadcast(
                                context, device.deviceId,
                                Intent(action).setPackage(context.packageName),
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                            )
                            usbManager.requestPermission(device, permissionIntent)
                            message = "Approve the Android USB permission prompt, then tap CONNECT again."
                        }
                    }) { Text("CONNECT") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("PRINTER TEST SECTION", color = PrinterNavy, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        Text("Test paper only · FX DEVELOPMENT · +263784552452", color = PrinterMuted, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = connected != null, onClick = {
                NativePrinterSession.disconnect()
                connected = null
                message = "Printer disconnected."
            }, modifier = Modifier.weight(1f)) { Text("DISCONNECT") }
            Button(enabled = connected != null && !busy, onClick = {
                scope.launch {
                    busy = true
                    try {
                        NativePrinterSession.send(byteArrayOf(0x1B, 0x40, 0x1B, 0x61, 0x01) +
                            "FX DEVELOPMENT\n+263784552452\nWIMBROOKE INVESTMENTS\nPRINTER TEST ONLY\n\n".toByteArray(Charsets.UTF_8) +
                            byteArrayOf(0x1B, 0x61, 0x00, 0x1D, 0x56, 0x00))
                        message = "Data sent to the printer. This confirms transfer, not physical paper output."
                    } catch (e: Exception) { message = e.message ?: "Printer test failed." }
                    finally { busy = false }
                }
            }, modifier = Modifier.weight(1f)) { Text(if (busy) "SENDING…" else "TEST PRINT") }
        }
        if (message.isNotBlank()) Text(message, color = Color(0xFFB8C2D4), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 10.dp))
    }
}
