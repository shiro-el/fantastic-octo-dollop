package com.example.idevagain.repository

import android.content.Context
import android.os.Environment
import android.util.Log
import com.example.idevagain.data.SensorData
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.*
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

class SensorDataRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "SensorDataRepository"
        private const val DATA_FILE_NAME = "sensor_data.json"
        private const val BUFFER_SIZE = 100 // 100개 데이터마다 파일에 저장

        @Volatile
        private var INSTANCE: SensorDataRepository? = null

        fun getInstance(context: Context): SensorDataRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SensorDataRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val dataBuffer = ConcurrentLinkedQueue<SensorData>()
    private val allSensorData = mutableListOf<SensorData>()

    init {
        loadDataFromFile()
        startPeriodicSave()
    }

    fun saveSensorData(sensorData: SensorData) {
        dataBuffer.offer(sensorData)
        synchronized(allSensorData) {
            allSensorData.add(sensorData)
        }

        // 버퍼가 가득 찬 경우 즉시 저장
        if (dataBuffer.size >= BUFFER_SIZE) {
            repositoryScope.launch {
                flushBuffer()
            }
        }
    }

    fun getAllSensorData(): List<SensorData> {
        synchronized(allSensorData) {
            return allSensorData.toList()
        }
    }

    fun getSensorDataInRange(startTime: Long, endTime: Long): List<SensorData> {
        synchronized(allSensorData) {
            return allSensorData.filter { data ->
                data.timestamp in startTime..endTime
            }
        }
    }

    fun getLatestHeartRateData(limit: Int = 100): List<SensorData> {
        synchronized(allSensorData) {
            return allSensorData
                .filter { it.heartRate != null }
                .takeLast(limit)
        }
    }

    fun clearAllData() {
        repositoryScope.launch {
            synchronized(allSensorData) {
                allSensorData.clear()
            }
            dataBuffer.clear()
            saveDataToFile()
        }
    }

    suspend fun exportToCsv(): File? {
        return withContext(Dispatchers.IO) {
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val fileName = "sensor_data_export_$timestamp.csv"

                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = File(downloadsDir, fileName)

                val writer = FileWriter(file)
                writer.use { w ->
                    // CSV 헤더 작성
                    w.append(SensorData.csvHeader())
                    w.append("\n")

                    // 데이터 작성
                    synchronized(allSensorData) {
                        allSensorData.forEach { sensorData ->
                            w.append(sensorData.toCsvRow())
                            w.append("\n")
                        }
                    }
                }

                Log.d(TAG, "Data exported to CSV: ${file.absolutePath}")
                file

            } catch (e: Exception) {
                Log.e(TAG, "Failed to export data to CSV", e)
                null
            }
        }
    }

    suspend fun exportToJson(): File? {
        return withContext(Dispatchers.IO) {
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val fileName = "sensor_data_export_$timestamp.json"

                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = File(downloadsDir, fileName)

                val jsonData = synchronized(allSensorData) {
                    gson.toJson(allSensorData)
                }

                file.writeText(jsonData)

                Log.d(TAG, "Data exported to JSON: ${file.absolutePath}")
                file

            } catch (e: Exception) {
                Log.e(TAG, "Failed to export data to JSON", e)
                null
            }
        }
    }

    fun getDataStatistics(): DataStatistics {
        synchronized(allSensorData) {
            val heartRateData = allSensorData.mapNotNull { it.heartRate }
            val totalDataPoints = allSensorData.size

            return DataStatistics(
                totalDataPoints = totalDataPoints,
                heartRateDataPoints = heartRateData.size,
                averageHeartRate = if (heartRateData.isNotEmpty()) heartRateData.average() else 0.0,
                minHeartRate = heartRateData.minOrNull() ?: 0,
                maxHeartRate = heartRateData.maxOrNull() ?: 0,
                firstTimestamp = allSensorData.minOfOrNull { it.timestamp } ?: 0L,
                lastTimestamp = allSensorData.maxOfOrNull { it.timestamp } ?: 0L
            )
        }
    }

    private fun startPeriodicSave() {
        repositoryScope.launch {
            while (true) {
                delay(30000) // 30초마다 저장
                if (dataBuffer.isNotEmpty()) {
                    flushBuffer()
                }
            }
        }
    }

    private suspend fun flushBuffer() {
        withContext(Dispatchers.IO) {
            if (dataBuffer.isNotEmpty()) {
                saveDataToFile()
                Log.d(TAG, "Buffer flushed: ${dataBuffer.size} items saved")
                dataBuffer.clear()
            }
        }
    }

    private fun loadDataFromFile() {
        repositoryScope.launch {
            try {
                val file = File(context.filesDir, DATA_FILE_NAME)
                if (file.exists()) {
                    val jsonData = file.readText()
                    val typeToken = object : TypeToken<List<SensorData>>() {}.type
                    val loadedData: List<SensorData> = gson.fromJson(jsonData, typeToken) ?: emptyList()

                    synchronized(allSensorData) {
                        allSensorData.clear()
                        allSensorData.addAll(loadedData)
                    }

                    Log.d(TAG, "Loaded ${loadedData.size} sensor data points from file")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load data from file", e)
            }
        }
    }

    private suspend fun saveDataToFile() {
        withContext(Dispatchers.IO) {
            try {
                val file = File(context.filesDir, DATA_FILE_NAME)
                val jsonData = synchronized(allSensorData) {
                    gson.toJson(allSensorData)
                }
                file.writeText(jsonData)

                Log.d(TAG, "Sensor data saved to file: ${allSensorData.size} items")

            } catch (e: Exception) {
                Log.e(TAG, "Failed to save data to file", e)
            }
        }
    }

    fun cleanup() {
        repositoryScope.launch {
            flushBuffer()
        }
        repositoryScope.cancel()
    }
}

data class DataStatistics(
    val totalDataPoints: Int,
    val heartRateDataPoints: Int,
    val averageHeartRate: Double,
    val minHeartRate: Int,
    val maxHeartRate: Int,
    val firstTimestamp: Long,
    val lastTimestamp: Long
) {
    fun getRecordingDurationMs(): Long = lastTimestamp - firstTimestamp
    fun getRecordingDurationHours(): Double = getRecordingDurationMs() / (1000.0 * 60.0 * 60.0)
}