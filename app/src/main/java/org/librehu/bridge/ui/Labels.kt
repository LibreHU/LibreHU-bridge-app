package org.librehu.bridge.ui

import android.content.Context
import android.text.format.Formatter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import org.librehu.bridge.R
import java.util.Locale

/** Names and units of the values the head unit sends (LibreHU-service's OBD names). */
object Labels {
    private val OBD =
        mapOf(
            "SPEED" to R.string.obd_speed,
            "RPM" to R.string.obd_rpm,
            "COOLANT_TEMP" to R.string.obd_coolant,
            "OIL_TEMP" to R.string.obd_oil,
            "INTAKE_TEMP" to R.string.obd_intake,
            "AMBIENT_TEMP" to R.string.obd_ambient,
            "ENGINE_LOAD" to R.string.obd_load,
            "THROTTLE" to R.string.obd_throttle,
            "FUEL_LEVEL" to R.string.obd_fuel,
            "FUEL_RATE" to R.string.obd_fuel_rate,
            "BATTERY" to R.string.obd_battery,
        )
    private val UNITS =
        mapOf(
            "SPEED" to "km/h", "COOLANT_TEMP" to "°C", "OIL_TEMP" to "°C", "INTAKE_TEMP" to "°C", "AMBIENT_TEMP" to "°C",
            "ENGINE_LOAD" to "%", "THROTTLE" to "%", "FUEL_LEVEL" to "%", "FUEL_RATE" to "L/h", "BATTERY" to "V",
            "MODULE_VOLTAGE" to "V", "MAF" to "g/s",
        )

    fun obd(
        context: Context,
        key: String,
    ): String = OBD[key]?.let { context.getString(it) } ?: key.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun unit(
        context: Context,
        key: String,
    ): String = if (key == "RPM") context.getString(R.string.obd_rpm_unit) else UNITS[key].orEmpty()

    /** The number alone, "—" without one. */
    fun number(
        key: String,
        value: String?,
    ): String {
        val v = value?.toDoubleOrNull() ?: return "—"
        val decimals = if (key == "BATTERY" || key == "MODULE_VOLTAGE" || key == "FUEL_RATE") 1 else 0
        return String.format(Locale.getDefault(), "%.${decimals}f", v)
    }

    fun format(
        context: Context,
        key: String,
        value: String?,
    ): String = listOf(number(key, value), if (value?.toDoubleOrNull() == null) "" else unit(context, key)).filter { it.isNotEmpty() }.joinToString(" ")

    fun battery(
        context: Context,
        b: JsonObject,
        percent: Boolean = true,
    ): String {
        val v = (b["voltage"] as? JsonPrimitive)?.doubleOrNull ?: return "—"
        val p = (b["percent"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
        val status =
            when ((b["status"] as? JsonPrimitive)?.contentOrNull) {
                "CHARGING" -> context.getString(R.string.bat_charging)
                "NOT_CHARGING" -> context.getString(R.string.bat_not_charging)
                "OVERVOLTAGE" -> context.getString(R.string.bat_over)
                else -> p?.takeIf { percent }?.let { "$it %" } ?: ""
            }
        return String.format(Locale.getDefault(), "%.1f V", v) + if (status.isNotEmpty()) " · $status" else ""
    }

    /** Readable name of a thermal zone (`mtktscpu`: CPU, `battery`…); the zone's own name otherwise. */
    fun thermal(
        context: Context,
        type: String,
    ): String {
        val t = type.lowercase()
        return when {
            "cpu" in t || "soc" in t -> "CPU"
            "gpu" in t -> "GPU"
            "pmic" in t -> "PMIC"
            "bat" in t -> context.getString(R.string.obd_battery)
            "ap" == t || "tsap" in t -> "AP"
            "pa" in t && "pad" !in t -> "PA"
            "board" in t || "pcb" in t -> context.getString(R.string.temp_board)
            else -> type.removePrefix("mtkts").removePrefix("mtk")
        }
    }

    /** Size in B, KB, MB, GB (powers of 1024). */
    fun bytes(
        context: Context,
        n: Long,
    ): String = Formatter.formatShortFileSize(context, n)
}

internal fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
