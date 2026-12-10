package com.tetherlut.app.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.tetherlut.ptp.PtpLogger
import com.tetherlut.ptp.PtpTransport

/**
 * Tìm máy ảnh PTP đang cắm (hoặc vừa cắm), xin quyền USB, mở kết nối và giao [PtpTransport] cho [onReady].
 * Mọi hàm public gọi trên main thread.
 */
class UsbCameraConnector(
    context: Context,
    private val onReady: (PtpTransport, vendorId: Int) -> Unit,
    private val onProblem: (String) -> Unit,
    private val onDetached: () -> Unit = {},
    private val logger: PtpLogger = PtpLogger {},
) {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager

    private var registered = false
    private var connectedDeviceName: String? = null
    private var pendingPermissionDeviceName: String? = null
    private var deniedDeviceName: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = deviceExtra(intent)
                    logger.log("USB: DETACHED ${device?.deviceName} vid=${device?.vendorId?.hex()}")
                    // Cũng dừng khi controller đã báo lỗi (connectedDeviceName đã bị release) để UI về "Ngắt kết nối".
                    if (device != null && (device.deviceName == connectedDeviceName || findPtpInterface(device) != null)) {
                        connectedDeviceName = null
                        onDetached()
                    }
                    if (device?.deviceName == pendingPermissionDeviceName) pendingPermissionDeviceName = null
                    if (device?.deviceName == deniedDeviceName) deniedDeviceName = null
                }
                ACTION_USB_PERMISSION -> {
                    val device = deviceExtra(intent)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    logger.log("USB: kết quả xin quyền ${device?.deviceName} granted=$granted")
                    pendingPermissionDeviceName = null
                    if (device == null) return
                    if (granted) open(device)
                    else {
                        deniedDeviceName = device.deviceName
                        onProblem(DENIED_VI)
                    }
                }
            }
        }
    }

    /** Đăng ký receiver và quét thiết bị đang cắm. */
    fun start() {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                addAction(ACTION_USB_PERMISSION)
            }
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        scan()
    }

    fun stop() {
        if (registered) {
            try {
                appContext.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
            registered = false
        }
    }

    /** Quét `deviceList` tìm thiết bị PTP chưa được kết nối. */
    fun scan() {
        val devices = usbManager.deviceList.values
        logger.log("USB: quét ${devices.size} thiết bị")
        for (device in devices) describe(device)
        val candidate = devices.firstOrNull { findPtpInterface(device = it) != null && it.deviceName != deniedDeviceName }
        if (candidate == null) {
            val onlyDenied = deniedDeviceName != null && devices.any { it.deviceName == deniedDeviceName }
            if (connectedDeviceName == null && pendingPermissionDeviceName == null && !onlyDenied) onProblem(NOT_FOUND_VI)
            return
        }
        connect(candidate)
    }

    /** Gọi từ `onCreate`/`onNewIntent` của activity khi nhận `USB_DEVICE_ATTACHED`. */
    fun handleIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = deviceExtra(intent) ?: return
        logger.log("USB: ATTACHED ${device.deviceName} vid=${device.vendorId.hex()} pid=${device.productId.hex()}")
        describe(device)
        deniedDeviceName = null
        if (findPtpInterface(device) != null) connect(device)
    }

    /** Cho phép kết nối lại cùng thiết bị (sau khi controller báo lỗi). */
    fun release() {
        connectedDeviceName = null
    }

    private fun connect(device: UsbDevice) {
        if (device.deviceName == connectedDeviceName) return
        if (usbManager.hasPermission(device)) {
            open(device)
            return
        }
        if (device.deviceName == pendingPermissionDeviceName) return
        pendingPermissionDeviceName = device.deviceName
        logger.log("USB: xin quyền cho ${device.deviceName}")
        onProblem(PENDING_VI)
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName)
        val pi = PendingIntent.getBroadcast(appContext, 0, intent, PendingIntent.FLAG_MUTABLE)
        usbManager.requestPermission(device, pi)
    }

    private fun open(device: UsbDevice) {
        if (device.deviceName == connectedDeviceName) return
        val iface = findPtpInterface(device)
        if (iface == null) {
            onProblem(NOT_FOUND_VI)
            return
        }
        val connection = usbManager.openDevice(device)
        if (connection == null) {
            logger.log("USB: openDevice trả về null")
            onProblem("Không mở được thiết bị USB. Rút cáp và cắm lại.")
            return
        }
        if (!connection.claimInterface(iface, true)) {
            logger.log("USB: claimInterface thất bại")
            connection.close()
            onProblem("Không chiếm được cổng USB của máy ảnh. Rút cáp và cắm lại.")
            return
        }
        val transport = try {
            UsbPtpTransport(connection, iface, logger)
        } catch (e: Exception) {
            logger.log("USB: tạo transport lỗi: $e")
            connection.releaseInterface(iface)
            connection.close()
            onProblem("Giao diện USB của máy ảnh không đúng chuẩn PTP.")
            return
        }
        logger.log(
            "USB: mở ${device.deviceName} vid=${device.vendorId.hex()} iface=${iface.id} " +
                "bulkIn=0x%02X bulkOut=0x%02X intIn=%s".format(
                    transport.bulkIn.address,
                    transport.bulkOut.address,
                    transport.interruptIn?.address?.let { "0x%02X".format(it) } ?: "không có",
                ),
        )
        connectedDeviceName = device.deviceName
        onReady(transport, device.vendorId)
    }

    private fun describe(device: UsbDevice) {
        logger.log(
            "USB: thiết bị ${device.deviceName} vid=${device.vendorId.hex()} pid=${device.productId.hex()} " +
                "interfaces=${device.interfaceCount}",
        )
        for (i in 0 until device.interfaceCount) {
            val f = device.getInterface(i)
            val eps = (0 until f.endpointCount).joinToString(" ") {
                val e = f.getEndpoint(it)
                "0x%02X(type=%d)".format(e.address, e.type)
            }
            logger.log("USB:   iface ${f.id} class=${f.interfaceClass}/${f.interfaceSubclass}/${f.interfaceProtocol} ep=[$eps]")
        }
    }

    private fun findPtpInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val f = device.getInterface(i)
            if (f.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE &&
                f.interfaceSubclass == 1 && f.interfaceProtocol == 1
            ) return f
        }
        return null
    }

    private fun deviceExtra(intent: Intent): UsbDevice? =
        IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)

    private fun Int.hex() = "0x%04X".format(this)

    companion object {
        const val PENDING_VI = "Đang chờ cấp quyền USB…"
        const val DENIED_VI = "Chưa được cấp quyền USB. Rút cáp và cắm lại để được hỏi lại, rồi bấm Cho phép."
        const val ACTION_USB_PERMISSION = "com.tetherlut.USB_PERMISSION"
        const val NOT_FOUND_VI = "Không thấy máy ảnh. Kiểm tra: cáp OTG, bật Kết nối OTG trong Cài đặt " +
            "(ColorOS tự tắt sau 10 phút), máy ảnh đặt USB Connection = PC Remote"
    }
}
