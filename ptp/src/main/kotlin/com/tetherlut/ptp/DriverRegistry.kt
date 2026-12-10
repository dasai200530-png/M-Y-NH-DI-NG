package com.tetherlut.ptp

import com.tetherlut.ptp.canon.CanonEosDriver
import com.tetherlut.ptp.nikon.NikonDriver
import com.tetherlut.ptp.sony.SonyDriver

sealed interface DriverLookup {
    data class Supported(val create: (PtpSession, PtpLogger) -> CameraDriver) : DriverLookup
    data class Unsupported(val messageVi: String) : DriverLookup
}

object DriverRegistry {
    const val VENDOR_SONY = 0x054C
    const val VENDOR_CANON = 0x04A9
    const val VENDOR_NIKON = 0x04B0

    fun lookup(vendorId: Int): DriverLookup = when (vendorId) {
        VENDOR_SONY -> DriverLookup.Supported { s, l -> SonyDriver(s, l) }
        VENDOR_CANON -> DriverLookup.Supported { s, l -> CanonEosDriver(s, logger = l) }
        VENDOR_NIKON -> DriverLookup.Supported { s, l -> NikonDriver(s, logger = l) }
        else -> DriverLookup.Unsupported("Thiết bị này không phải máy ảnh được hỗ trợ")
    }
}
