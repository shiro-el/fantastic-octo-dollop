package com.example.idevagain.data

data class SensorData(
    val timestamp: Long,
    val heartRate: Int? = null,
    val ppgGreen: List<Int>? = null,
    val ppgIr: List<Int>? = null,
    val ppgRed: List<Int>? = null,
    val accelerometerX: Float? = null,
    val accelerometerY: Float? = null,
    val accelerometerZ: Float? = null
) {
    fun toCsvRow(): String {
        return "${timestamp}," +
                "${heartRate ?: ""}," +
                "${ppgGreen?.joinToString(";") ?: ""}," +
                "${ppgIr?.joinToString(";") ?: ""}," +
                "${ppgRed?.joinToString(";") ?: ""}," +
                "${accelerometerX ?: ""}," +
                "${accelerometerY ?: ""}," +
                "${accelerometerZ ?: ""}"
    }

    companion object {
        fun csvHeader(): String {
            return "timestamp,heartRate,ppgGreen,ppgIr,ppgRed,accelerometerX,accelerometerY,accelerometerZ"
        }
    }
}