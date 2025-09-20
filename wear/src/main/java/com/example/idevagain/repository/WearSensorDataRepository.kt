package com.example.idevagain.repository

import android.content.Context
import android.os.Environment
import android.util.Log
import com.example.idevagain.health.SensorData
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.*

data class WearDataStatistics(
    val totalRecords: Int = 0,
    val averageHeartRate: Double? = null,
    val minHeartRate: Int? = null,
    val maxHeartRate: Int? = null,
    val recordingDuration: Long = 0, // milliseconds
    val lastUpdated: Long = System.currentTimeMillis()
)

class WearSensorDataRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "WearSensorRepository"
        private const val DATA_FILE_NAME = "wear_sensor_data.json"

        @Volatile
        private var INSTANCE: WearSensorDataRepository? = null

        fun getInstance(context: Context): WearSensorDataRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WearSensorDataRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val gson = Gson()
    private val sensorDataList = mutableListOf<SensorData>()
    private val dataFile = File(context.filesDir, DATA_FILE_NAME)

    init {
        loadDataFromFile()
    }

    suspend fun saveSensorData(sensorData: SensorData) = withContext(Dispatchers.IO) {
        try {
            sensorDataList.add(sensorData)
            saveDataToFile()
            Log.d(TAG, "Sensor data saved: $sensorData")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save sensor data", e)
        }
    }

    suspend fun getAllSensorData(): List<SensorData> = withContext(Dispatchers.IO) {
        return@withContext sensorDataList.toList()
    }

    suspend fun getStatistics(): WearDataStatistics = withContext(Dispatchers.IO) {
        if (sensorDataList.isEmpty()) {
            return@withContext WearDataStatistics()
        }

        val heartRates = sensorDataList.mapNotNull { it.heartRate }
        val firstTimestamp = sensorDataList.minOfOrNull { it.timestamp } ?: 0L
        val lastTimestamp = sensorDataList.maxOfOrNull { it.timestamp } ?: 0L

        return@withContext WearDataStatistics(
            totalRecords = sensorDataList.size,
            averageHeartRate = if (heartRates.isNotEmpty()) heartRates.average() else null,
            minHeartRate = heartRates.minOrNull(),
            maxHeartRate = heartRates.maxOrNull(),
            recordingDuration = lastTimestamp - firstTimestamp
        )
    }

    suspend fun exportToCsv(): String = withContext(Dispatchers.IO) {
        try {
            val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val csvFile = File(externalDir, "wear_sensor_data_$timestamp.csv")

            FileWriter(csvFile).use { writer ->
                // CSV 헤더
                writer.append("timestamp,datetime,heartRate,ppgGreen,ppgIr,ppgRed,accelerometerX,accelerometerY,accelerometerZ\n")

                // 데이터 행
                sensorDataList.forEach { data ->
                    val dateTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
                        .format(Date(data.timestamp))

                    writer.append("${data.timestamp},")
                    writer.append("$dateTime,")
                    writer.append("${data.heartRate ?: ""},")
                    writer.append("${data.ppgGreen?.joinToString(";") ?: ""},")
                    writer.append("${data.ppgIr?.joinToString(";") ?: ""},")
                    writer.append("${data.ppgRed?.joinToString(";") ?: ""},")
                    writer.append("${data.accelerometerX ?: ""},")
                    writer.append("${data.accelerometerY ?: ""},")
                    writer.append("${data.accelerometerZ ?: ""}\n")
                }
            }

            Log.d(TAG, "CSV exported to: ${csvFile.absolutePath}")
            return@withContext csvFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export CSV", e)
            throw e
        }
    }

    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        try {
            val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val jsonFile = File(externalDir, "wear_sensor_data_$timestamp.json")

            val exportData = mapOf(
                "exportTime" to System.currentTimeMillis(),
                "totalRecords" to sensorDataList.size,
                "data" to sensorDataList
            )

            FileWriter(jsonFile).use { writer ->
                gson.toJson(exportData, writer)
            }

            Log.d(TAG, "JSON exported to: ${jsonFile.absolutePath}")
            return@withContext jsonFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export JSON", e)
            throw e
        }
    }

    suspend fun clearAllData() = withContext(Dispatchers.IO) {
        try {
            sensorDataList.clear()
            saveDataToFile()
            Log.d(TAG, "All sensor data cleared")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear data", e)
        }
    }

    private fun loadDataFromFile() {
        try {
            if (dataFile.exists()) {
                val jsonString = dataFile.readText()
                if (jsonString.isNotBlank()) {
                    val type = object : TypeToken<List<SensorData>>() {}.type
                    val loadedData: List<SensorData> = gson.fromJson(jsonString, type) ?: emptyList()
                    sensorDataList.clear()
                    sensorDataList.addAll(loadedData)
                    Log.d(TAG, "Loaded ${sensorDataList.size} sensor data records")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load data from file", e)
        }
    }

    private suspend fun saveDataToFile() = withContext(Dispatchers.IO) {
        try {
            val jsonString = gson.toJson(sensorDataList)
            dataFile.writeText(jsonString)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save data to file", e)
        }
    }
}