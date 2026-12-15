package com.novamonitor.util

import kotlin.math.roundToInt

/** Unidade escolhida: "c" (°C) ou "f" (°F). Os dados sempre trafegam em °C. */
fun Double.toDisplay(unit: String): Int =
    if (unit == "f") (this * 1.8 + 32.0).roundToInt() else roundToInt()

fun unitSymbol(unit: String): String = if (unit == "f") "°F" else "°C"

fun Double.toDisplayText(unit: String): String = "${toDisplay(unit)}${unitSymbol(unit)}"
