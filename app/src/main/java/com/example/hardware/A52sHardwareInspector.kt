package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.CamcorderProfile
import android.os.Build
import android.util.Range
import android.util.Size
import com.example.isp.NativeIspBridge
import java.io.File

data class CameraSensorReport(
    val cameraId: String,
    val lensFacing: String,
    val hardwareLevel: String,
    val isLevel3: Boolean,
    val supportsRawDng: Boolean,
    val supportsHdr10Plus: Boolean,
    val supports4k60: Boolean,
    val maxStillSize: String,
    val focalLengthMm: Float,
    val aperture: Float,
    val isoRange: String,
    val supportsOis: Boolean,
    val maxFpsRange: Int
)

data class DeviceHardwareReport(
    val model: String,
    val deviceCode: String,
    val socHardware: String,
    val isSamsungA52sMatch: Boolean,
    val isSnapdragon778g: Boolean,
    val androidVersion: String,
    val romDisplayId: String,
    val rootBinaryDetected: Boolean,
    val cpuCores: Int,
    val totalRamGb: String,
    val openGlEsVersion: String,
    val supportsGles31Compute: Boolean,
    val ispEngineSummary: String,
    val nativeCppActive: Boolean,
    val sensors: List<CameraSensorReport>
)

object A52sHardwareInspector {

    fun inspect(context: Context): DeviceHardwareReport {
        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val board = Build.BOARD.orEmpty()
        val hardware = Build.HARDWARE.orEmpty()
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else hardware

        val isA52s = listOf(model, device, Build.PRODUCT.orEmpty()).any {
            it.contains("A528", ignoreCase = true) || it.contains("a52s", ignoreCase = true)
        }
        val is778g = listOf(socModel, hardware, board).any {
            it.contains("SM7325", ignoreCase = true) || it.contains("lahaina", ignoreCase = true) || it.contains("778", ignoreCase = true)
        }

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val ramGb = String.format("%.1f GB", memInfo.totalMem / (1024.0 * 1024.0 * 1024.0))
        val glEsVersion = am.deviceConfigurationInfo.glEsVersion ?: "3.0"
        val glMajorMinor = glEsVersion.toFloatOrNull() ?: 3.0f

        val rootDetected = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/app/Superuser.apk",
            "/data/adb/magisk",
            "/data/adb/ksu"
        ).any { path ->
            try {
                File(path).exists()
            } catch (_: SecurityException) {
                false
            }
        }

        val sensors = inspectCameraSensors(context)

        return DeviceHardwareReport(
            model = "$model (${Build.MANUFACTURER})",
            deviceCode = device.ifBlank { "unknown" },
            socHardware = if (socModel.isNotBlank()) "$socModel ($board)" else "$hardware ($board)",
            isSamsungA52sMatch = isA52s,
            isSnapdragon778g = is778g,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            romDisplayId = Build.DISPLAY.orEmpty().ifBlank { "Custom Build" },
            rootBinaryDetected = rootDetected,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            totalRamGb = ramGb,
            openGlEsVersion = "OpenGL ES $glEsVersion",
            supportsGles31Compute = glMajorMinor >= 3.1f,
            ispEngineSummary = NativeIspBridge.engineSummary(),
            nativeCppActive = NativeIspBridge.isNativeCppLoaded,
            sensors = sensors
        )
    }

    private fun inspectCameraSensors(context: Context): List<CameraSensorReport> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = try {
            manager.cameraIdList
        } catch (_: Exception) {
            return emptyList()
        }

        return ids.mapNotNull { id ->
            try {
                val c = manager.getCameraCharacteristics(id)
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Rear"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                    else -> "Sensor"
                }
                val levelInt = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) ?: -1
                val levelText = when (levelInt) {
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    else -> "UNKNOWN"
                }
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                val has10Bit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val profiles = c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                    profiles?.supportedProfiles?.any {
                        it == DynamicRangeProfiles.HDR10_PLUS || it == DynamicRangeProfiles.HDR10 || it == DynamicRangeProfiles.HLG10
                    } == true
                } else {
                    false
                }

                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG).orEmpty()
                val maxStill: Size? = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
                val highSpeedFps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                    ?.maxOfOrNull { it.upper } ?: 30
                val supports4k60 = try {
                    val intId = id.toIntOrNull()
                    val has4k = map?.getOutputSizes(android.media.MediaRecorder::class.java)?.any {
                        it.width >= 3840 && it.height >= 2160
                    } == true
                    val camProf = if (intId != null) {
                        @Suppress("DEPRECATION")
                        CamcorderProfile.hasProfile(intId, CamcorderProfile.QUALITY_2160P)
                    } else false
                    (has4k || camProf) && highSpeedFps >= 60
                } catch (_: Exception) {
                    false
                }

                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                val aperture = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f
                val isoRange: Range<Int>? = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
                val hasOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)

                CameraSensorReport(
                    cameraId = id,
                    lensFacing = facing,
                    hardwareLevel = levelText,
                    isLevel3 = levelInt == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3,
                    supportsRawDng = hasRaw,
                    supportsHdr10Plus = has10Bit,
                    supports4k60 = supports4k60,
                    maxStillSize = maxStill?.let { "${it.width}×${it.height}" } ?: "N/A",
                    focalLengthMm = focal,
                    aperture = aperture,
                    isoRange = isoRange?.let { "${it.lower}–${it.upper}" } ?: "Auto",
                    supportsOis = hasOis,
                    maxFpsRange = highSpeedFps
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
