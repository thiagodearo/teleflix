package com.teleflix.core.domain.dlna

data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    val locationUrl: String,
    val avTransportControlUrl: String,
    val renderingControlUrl: String? = null,
)

data class SsdpDiscoveryResult(
    val locationUrl: String,
    val usn: String,
    val searchTarget: String,
    val server: String,
)

data class DlnaTransportPosition(
    val trackDurationSec: Long,
    val relTimeSec: Long,
    val transportState: String,
)
