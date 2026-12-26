package org.librehu.bridge.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.TireRepair
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.ui.graphics.vector.ImageVector

/** Icon of a page from the name the head unit gives. */
internal fun pageIcon(name: String): ImageVector =
    when (name) {
        "settings" -> Icons.Default.Settings
        "volume" -> Icons.AutoMirrored.Filled.VolumeUp
        "light" -> Icons.Default.Lightbulb
        "car" -> Icons.Default.DirectionsCar
        "weather" -> Icons.Default.WbSunny
        "phone" -> Icons.Outlined.Phone
        "camera" -> Icons.Default.Videocam
        "video" -> Icons.Default.Tv
        "bluetooth" -> Icons.Default.Bluetooth
        "gps" -> Icons.Default.GpsFixed
        "speed" -> Icons.Default.Speed
        "palette" -> Icons.Default.Palette
        "image" -> Icons.Default.Image
        "home" -> Icons.Default.Home
        "apps" -> Icons.Default.Apps
        "clock" -> Icons.Default.AccessTime
        "lock" -> Icons.Default.Lock
        "sos" -> Icons.Default.Sos
        "tire" -> Icons.Default.TireRepair
        "radio" -> Icons.Default.Radio
        "widgets" -> Icons.Default.Widgets
        "keys" -> Icons.Default.Keyboard
        "disc" -> Icons.Default.Album
        "download" -> Icons.Default.Download
        "source" -> Icons.Default.SwapHoriz
        "report" -> Icons.Default.Assessment
        "equalizer" -> Icons.Default.Equalizer
        "carplay" -> Icons.Default.PhoneIphone
        "wifi" -> Icons.Default.Wifi
        else -> Icons.Default.Tune
    }

/** Icon of an OBD value. */
internal fun iconFor(key: String): ImageVector =
    when {
        key == "SPEED" || key == "RPM" -> Icons.Default.Speed
        key.endsWith("_TEMP") -> Icons.Default.Thermostat
        key.startsWith("FUEL") -> Icons.Outlined.LocalGasStation
        else -> Icons.Default.Tune
    }
