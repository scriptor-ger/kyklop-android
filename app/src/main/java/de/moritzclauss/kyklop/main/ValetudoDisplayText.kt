// Localized display texts for raw values reported by the Valetudo API. Unknown values are formatted readably.
// iOS counterpart: Main/ValetudoDisplayText.swift.

package de.moritzclauss.kyklop.main

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import de.moritzclauss.kyklop.R
import java.util.Locale

/**
 * The kind of Valetudo value to translate; the same raw value can mean different things depending on context.
 */
enum class ValetudoValueCategory {
    RobotStatus,
    BatteryStatus,
    DockStatus,
    DockComponentType,
    DockComponentValue,
    OperationMode,
    FanSpeed,
    WaterGrade,
    ConsumableType,
    ConsumableSubtype,
    QuirkOption,
    CarpetSensorMode,
    MapEntityType,
}

/**
 * Maps Valetudo values to localized texts. Unknown values are turned into readable title case, so new values
 * from newer Valetudo versions still display sensibly.
 */
object ValetudoDisplayText {
    /** Localized title of a Valetudo statistic (total or current). */
    fun statisticTitle(resources: Resources, type: String): String = when (type) {
        "count" -> resources.getString(R.string.robotInfo_statistics_cleanups)
        "time" -> resources.getString(R.string.robotInfo_statistics_time)
        "area" -> resources.getString(R.string.robotInfo_statistics_area)
        else -> type.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    /** Formatted value of a statistic; Valetudo reports time in seconds and area in square centimeters. */
    fun statisticValue(statistic: RobotStatistic): String {
        val locale = Locale.getDefault()
        return when (statistic.type) {
            "count" -> NumberFormat.getIntegerInstance(locale).format(statistic.value)
            "time" -> {
                // At most two abbreviated units out of days, hours and minutes.
                val totalMinutes = (statistic.value / 60).toLong()
                val parts = listOf(
                    totalMinutes / 1_440 to MeasureUnit.DAY,
                    totalMinutes % 1_440 / 60 to MeasureUnit.HOUR,
                    totalMinutes % 60 to MeasureUnit.MINUTE,
                ).dropWhile { it.first == 0L }.take(2).filter { it.first > 0 }
                    .ifEmpty { listOf(0L to MeasureUnit.MINUTE) }
                MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
                    .formatMeasures(*parts.map { Measure(it.first, it.second) }.toTypedArray())
            }
            "area" -> {
                // Whole square meters, as in iOS.
                val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 0 }
                MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, number)
                    .format(Measure(statistic.value / 10_000, MeasureUnit.SQUARE_METER))
            }
            else -> NumberFormat.getNumberInstance(locale).format(statistic.value)
        }
    }

    /** Hours as an abbreviated duration, e.g. "3 hr" or "3 Std.", for drying times such as `3h`. */
    fun hours(hours: Int): String =
        MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT).format(Measure(hours, MeasureUnit.HOUR))

    /** Localized text for a raw value of the given category. */
    fun text(resources: Resources, rawValue: String, category: ValetudoValueCategory): String {
        val value = normalized(rawValue)
        val id = when (category) {
            ValetudoValueCategory.RobotStatus -> robotStatus(value)
            ValetudoValueCategory.BatteryStatus -> batteryStatus(value)
            ValetudoValueCategory.DockStatus -> dockStatus(value)
            ValetudoValueCategory.DockComponentType -> dockComponentType(value)
            ValetudoValueCategory.DockComponentValue -> dockComponentValue(value)
            ValetudoValueCategory.OperationMode -> operationMode(value)
            ValetudoValueCategory.FanSpeed, ValetudoValueCategory.WaterGrade -> level(value)
            ValetudoValueCategory.ConsumableType -> consumableType(value)
            ValetudoValueCategory.ConsumableSubtype -> consumableSubtype(value)
            ValetudoValueCategory.QuirkOption, ValetudoValueCategory.MapEntityType -> commonValue(value)
            ValetudoValueCategory.CarpetSensorMode -> carpetSensorMode(value)
        }
        return id?.let(resources::getString) ?: fallback(value)
    }

    /**
     * Name of a consumable. Common type/subtype pairs have their own text; other pairs are combined from type
     * and subtype, and the subtypes `none` and `all` are omitted.
     */
    fun consumableTitle(resources: Resources, type: String, subtype: String?): String {
        val normalizedType = normalized(type)
        val normalizedSubtype = subtype?.let(::normalized)

        val known = when (normalizedType to normalizedSubtype) {
            "brush" to "main" -> R.string.valetudo_consumable_mainBrush
            "brush" to "side" -> R.string.valetudo_consumable_sideBrush
            "brush" to "secondary" -> R.string.valetudo_consumable_secondaryBrush
            "brush" to "side_left", "brush" to "left" -> R.string.valetudo_consumable_leftBrush
            "brush" to "side_right", "brush" to "right" -> R.string.valetudo_consumable_rightBrush
            "filter" to "main" -> R.string.valetudo_consumable_mainFilter
            "cleaning" to "sensor" -> R.string.valetudo_consumable_sensorCleaning
            else -> null
        }
        if (known != null) return resources.getString(known)

        val typeText = text(resources, normalizedType, ValetudoValueCategory.ConsumableType)
        if (normalizedSubtype == null || normalizedSubtype in listOf("none", "all")) return typeText

        val subtypeText = text(resources, normalizedSubtype, ValetudoValueCategory.ConsumableSubtype)
        return resources.getString(R.string.valetudo_consumable_typeAndSubtype, typeText, subtypeText)
    }

    /** Note for parts that manufacturers schedule for replacement; `null` for cleaning reminders and refills. */
    fun consumableReplacementNote(resources: Resources, type: String): String? = when (normalized(type)) {
        "brush", "filter", "mop" -> resources.getString(R.string.valetudo_consumable_replacementNote)
        else -> null
    }

    /**
     * General explanation of a consumable and where it is typically found on the robot or dock; `null` for
     * types without a description.
     */
    fun consumableDescription(resources: Resources, type: String, subtype: String?): String? {
        val normalizedType = normalized(type)
        val normalizedSubtype = subtype?.let(::normalized)
        val id = when {
            normalizedType == "brush" && normalizedSubtype == "main" -> R.string.valetudo_consumable_mainBrush_description
            // Model-specific part (e.g. the roller mop fluffer of MOVA robots); no generic description fits.
            normalizedType == "brush" && normalizedSubtype == "secondary" -> return null
            normalizedType == "brush" -> R.string.valetudo_consumable_sideBrush_description
            normalizedType == "filter" -> R.string.valetudo_consumable_filter_description
            normalizedType == "mop" -> R.string.valetudo_consumable_mop_description
            normalizedType == "cleaning" && normalizedSubtype == "sensor" -> R.string.valetudo_consumable_sensorCleaning_description
            normalizedType == "cleaning" && normalizedSubtype == "wheel" -> R.string.valetudo_consumable_wheelCleaning_description
            normalizedType == "detergent" -> R.string.valetudo_consumable_detergent_description
            else -> return null
        }
        return resources.getString(id)
    }

    private fun robotStatus(value: String) = when (value) {
        "error" -> R.string.valetudo_robotStatus_error
        "docked" -> R.string.valetudo_robotStatus_docked
        "idle" -> R.string.valetudo_robotStatus_idle
        "returning" -> R.string.valetudo_robotStatus_returning
        "cleaning" -> R.string.valetudo_robotStatus_cleaning
        "paused" -> R.string.valetudo_robotStatus_paused
        "manual_control" -> R.string.valetudo_robotStatus_manualControl
        "moving" -> R.string.valetudo_robotStatus_moving
        "segment_cleaning" -> R.string.valetudo_robotStatus_segmentCleaning
        "zone_cleaning" -> R.string.valetudo_robotStatus_zoneCleaning
        "spot_cleaning" -> R.string.valetudo_robotStatus_spotCleaning
        "unknown" -> R.string.valetudo_common_unknown
        else -> null
    }

    private fun batteryStatus(value: String) = when (value) {
        "charging" -> R.string.valetudo_batteryStatus_charging
        "discharging" -> R.string.valetudo_batteryStatus_discharging
        "charged" -> R.string.valetudo_batteryStatus_charged
        "none" -> R.string.valetudo_common_none
        else -> null
    }

    private fun dockStatus(value: String) = when (value) {
        "error" -> R.string.valetudo_dockStatus_error
        "idle" -> R.string.valetudo_dockStatus_idle
        "pause", "paused" -> R.string.valetudo_dockStatus_paused
        "emptying" -> R.string.valetudo_dockStatus_emptying
        "cleaning" -> R.string.valetudo_dockStatus_cleaning
        "drying" -> R.string.valetudo_dockStatus_drying
        else -> null
    }

    private fun dockComponentType(value: String) = when (value) {
        "dust_bag", "dustbag" -> R.string.valetudo_dockComponent_dustBag
        "detergent" -> R.string.valetudo_consumable_detergent
        "water_tank_clean" -> R.string.valetudo_dockComponent_cleanWaterTank
        "water_tank_dirty" -> R.string.valetudo_dockComponent_wastewaterTank
        "mop_cleaning" -> R.string.valetudo_dockComponent_mopCleaning
        else -> null
    }

    private fun dockComponentValue(value: String) = when (value) {
        "ok" -> R.string.valetudo_componentState_ok
        "missing" -> R.string.valetudo_componentState_missing
        "empty" -> R.string.valetudo_componentState_empty
        "full" -> R.string.valetudo_componentState_full
        "unknown" -> R.string.valetudo_common_unknown
        else -> null
    }

    private fun operationMode(value: String) = when (value) {
        "vacuum" -> R.string.valetudo_operationMode_vacuum
        "mop" -> R.string.valetudo_operationMode_mop
        "vacuum_and_mop" -> R.string.valetudo_operationMode_vacuumAndMop
        "vacuum_then_mop" -> R.string.valetudo_operationMode_vacuumThenMop
        else -> null
    }

    /** Shared level texts for fan speed and water grade. */
    private fun level(value: String) = when (value) {
        "off" -> R.string.valetudo_level_off
        "min" -> R.string.valetudo_level_minimum
        "low" -> R.string.valetudo_level_low
        "medium" -> R.string.valetudo_level_medium
        "high" -> R.string.valetudo_level_high
        "turbo" -> R.string.valetudo_level_turbo
        "max" -> R.string.valetudo_level_maximum
        else -> null
    }

    private fun consumableType(value: String) = when (value) {
        "brush" -> R.string.valetudo_consumable_brush
        "filter" -> R.string.valetudo_consumable_filter
        "mop" -> R.string.valetudo_consumable_mop
        "cleaning" -> R.string.valetudo_consumable_cleaning
        "sensor" -> R.string.valetudo_consumable_sensor
        "detergent" -> R.string.valetudo_consumable_detergent
        else -> null
    }

    private fun consumableSubtype(value: String) = when (value) {
        "main" -> R.string.valetudo_consumableSubtype_main
        "side" -> R.string.valetudo_consumableSubtype_side
        "secondary" -> R.string.valetudo_consumableSubtype_secondary
        "side_left" -> R.string.valetudo_consumableSubtype_left
        "side_right" -> R.string.valetudo_consumableSubtype_right
        else -> null
    }

    /** Values shared by several categories, such as on/off and `select_to_trigger`. */
    private fun commonValue(value: String) = when (value) {
        "true", "enabled", "on" -> R.string.valetudo_common_enabled
        "false", "disabled", "off" -> R.string.valetudo_common_disabled
        "select_to_trigger" -> R.string.valetudo_common_run
        "none" -> R.string.valetudo_common_none
        else -> null
    }

    private fun carpetSensorMode(value: String) = when (value) {
        "lift" -> R.string.valetudo_carpetSensorMode_lift
        "avoid" -> R.string.valetudo_carpetSensorMode_avoid
        "detach" -> R.string.valetudo_carpetSensorMode_detach
        "off" -> R.string.valetudo_carpetSensorMode_off
        else -> null
    }

    /** Raw values are compared trimmed and in lowercase. */
    private fun normalized(value: String) = value.trim().lowercase()

    /** Turns an unknown raw value such as `vacuum_and_mop` into `Vacuum & Mop`. */
    internal fun fallback(value: String): String = value
        .replace("_and_", " & ")
        .replace("_", " ")
        .replace("-", " ")
        .split(" ")
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word ->
            val lowercased = word.lowercase()
            if (lowercased == "&") "&" else lowercased.replaceFirstChar { it.uppercase() }
        }
}
