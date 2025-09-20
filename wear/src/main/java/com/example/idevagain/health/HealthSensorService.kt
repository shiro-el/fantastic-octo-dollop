package com.example.idevagain.health

import android.content.Context
import android.util.Log
import com.samsung.android.service.health.tracking.*
import com.samsung.android.service.health.tracking.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

data class SensorData(
    val timestamp: Long,
    val heartRate: Int? = null,
    val ppgGreen: List<Int>? = null,
    val ppgIr: List<Int>? = null,
    val ppgRed: List<Int>? = null,
    val accelerometerX: Float? = null,
    val accelerometerY: Float? = null,
    val accelerometerZ: Float? = null
)

class HealthSensorService private constructor(private val context: Context) {

    companion object {
        private const val TAG = "HealthSensorService"
        @Volatile
        private var INSTANCE: HealthSensorService? = null

        fun getInstance(context: Context): HealthSensorService {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: HealthSensorService(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var healthTrackingService: HealthTrackingService? = null
    private var isConnected = false

    // 센서 데이터 스트림
    private val _sensorDataFlow = MutableSharedFlow<SensorData>()
    val sensorDataFlow: SharedFlow<SensorData> = _sensorDataFlow.asSharedFlow()

    // 활성화된 트래커들
    private val activeTrackers = mutableMapOf<HealthTrackerType, HealthTracker>()

    // 연결 상태 콜백
    private val connectionListener = object : ConnectionListener {
        override fun onConnectionSuccess() {
            Log.d(TAG, "Health Tracking Service connected successfully")
            isConnected = true
            initializeTrackers()
        }

        override fun onConnectionEnded() {
            Log.d(TAG, "Health Tracking Service connection ended")
            isConnected = false
        }

        override fun onConnectionFailed(ex: HealthTrackerException) {
            Log.e(TAG, "Health Tracking Service connection failed", ex)
            isConnected = false
        }
    }

    // 데이터 리스너
    private val updateListener = object : HealthTracker.TrackerEventListener {
        override fun onDataReceived(dataPoints: MutableList<DataPoint>) {
            for (dataPoint in dataPoints) {
                serviceScope.launch {
                    processSensorDataPoint(dataPoint)
                }
            }
        }

        override fun onFlushCompleted() {
            Log.d(TAG, "Data flush completed")
        }

        override fun onError(trackerError: HealthTracker.TrackerError) {
            Log.e(TAG, "Tracker error: ${trackerError.name}")
        }
    }

    fun connect() {
        try {
            healthTrackingService = HealthTrackingService(connectionListener, context)
            healthTrackingService?.connectService()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect to health tracking service", e)
        }
    }

    fun disconnect() {
        try {
            stopAllTrackers()
            healthTrackingService?.disconnectService()
            isConnected = false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to disconnect from health tracking service", e)
        }
    }

    private fun initializeTrackers() {
        Log.d(TAG, "=== initializeTrackers started ===")

        val capability = healthTrackingService?.trackingCapability
        Log.d(TAG, "Tracking capability: $capability")

        val availableTrackers = capability?.supportHealthTrackerTypes
        Log.d(TAG, "Available trackers: $availableTrackers")

        if (availableTrackers == null) {
            Log.e(TAG, "No tracking capability available!")
            return
        }

        if (availableTrackers.isEmpty()) {
            Log.e(TAG, "No supported tracker types!")
            return
        }

        Log.d(TAG, "Supported tracker types: ${availableTrackers.joinToString()}")

        // 지원되는 센서들 시작
        if (HealthTrackerType.HEART_RATE in availableTrackers) {
            Log.d(TAG, "Heart rate tracker is supported, starting...")
            startHeartRateTracking()
        } else {
            Log.e(TAG, "Heart rate tracker is NOT supported!")
        }

        // 테스트용으로 PPG도 시도
        if (HealthTrackerType.PPG_GREEN in availableTrackers) {
            Log.d(TAG, "PPG Green tracker is supported, starting...")
            startPpgGreenTracking()
        }
    }

    private fun startHeartRateTracking() {
        try {
            val tracker = healthTrackingService?.getHealthTracker(HealthTrackerType.HEART_RATE)
            tracker?.let {
                Log.d(TAG, "Setting up heart rate tracker...")
                it.setEventListener(updateListener)
                activeTrackers[HealthTrackerType.HEART_RATE] = it
                Log.d(TAG, "Heart rate tracking setup completed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start heart rate tracking", e)
        }
    }

    private fun startPpgGreenTracking() {
        try {
            val tracker = healthTrackingService?.getHealthTracker(HealthTrackerType.PPG_GREEN)
            tracker?.let {
                it.setEventListener(updateListener)
                activeTrackers[HealthTrackerType.PPG_GREEN] = it
                Log.d(TAG, "PPG Green tracking setup completed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start PPG Green tracking", e)
        }
    }

    private fun startPpgIrTracking() {
        try {
            val tracker = healthTrackingService?.getHealthTracker(HealthTrackerType.PPG_IR)
            tracker?.let {
                it.setEventListener(updateListener)
                activeTrackers[HealthTrackerType.PPG_IR] = it
                Log.d(TAG, "PPG IR tracking setup completed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start PPG IR tracking", e)
        }
    }

    private fun startPpgRedTracking() {
        try {
            val tracker = healthTrackingService?.getHealthTracker(HealthTrackerType.PPG_RED)
            tracker?.let {
                it.setEventListener(updateListener)
                activeTrackers[HealthTrackerType.PPG_RED] = it
                Log.d(TAG, "PPG Red tracking setup completed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start PPG Red tracking", e)
        }
    }

    private fun startAccelerometerTracking() {
        try {
            val tracker = healthTrackingService?.getHealthTracker(HealthTrackerType.ACCELEROMETER)
            tracker?.let {
                it.setEventListener(updateListener)
                activeTrackers[HealthTrackerType.ACCELEROMETER] = it
                Log.d(TAG, "Accelerometer tracking setup completed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start accelerometer tracking", e)
        }
    }


    private fun stopAllTrackers() {
        activeTrackers.values.forEach { tracker ->
            try {
                tracker.unsetEventListener()  // 리스너 해제
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stop tracker", e)
            }
        }
        activeTrackers.clear()
    }

    private suspend fun processSensorDataPoint(dataPoint: DataPoint) {
        val timestamp = System.currentTimeMillis()

        try {
            // DataPoint에서 값을 추출하여 센서 타입 구분
            when {
                dataPoint.getValue(ValueKey.HeartRateSet.HEART_RATE) != null -> {
                    val heartRate = dataPoint.getValue(ValueKey.HeartRateSet.HEART_RATE) as? Int
                    if (heartRate != null) {
                        _sensorDataFlow.emit(SensorData(timestamp = timestamp, heartRate = heartRate))
                    }
                }

                dataPoint.getValue(ValueKey.PpgGreenSet.PPG_GREEN) != null -> {
                    val ppgValues = dataPoint.getValue(ValueKey.PpgGreenSet.PPG_GREEN) as? IntArray
                    if (ppgValues != null) {
                        _sensorDataFlow.emit(
                            SensorData(timestamp = timestamp, ppgGreen = ppgValues.toList())
                        )
                    }
                }

                dataPoint.getValue(ValueKey.PpgIrSet.PPG_IR) != null -> {
                    val ppgValues = dataPoint.getValue(ValueKey.PpgIrSet.PPG_IR) as? IntArray
                    if (ppgValues != null) {
                        _sensorDataFlow.emit(
                            SensorData(timestamp = timestamp, ppgIr = ppgValues.toList())
                        )
                    }
                }

                dataPoint.getValue(ValueKey.PpgRedSet.PPG_RED) != null -> {
                    val ppgValues = dataPoint.getValue(ValueKey.PpgRedSet.PPG_RED) as? IntArray
                    if (ppgValues != null) {
                        _sensorDataFlow.emit(
                            SensorData(timestamp = timestamp, ppgRed = ppgValues.toList())
                        )
                    }
                }

                dataPoint.getValue(ValueKey.AccelerometerSet.ACCELEROMETER_X) != null -> {
                    val x = dataPoint.getValue(ValueKey.AccelerometerSet.ACCELEROMETER_X) as? Float
                    val y = dataPoint.getValue(ValueKey.AccelerometerSet.ACCELEROMETER_Y) as? Float
                    val z = dataPoint.getValue(ValueKey.AccelerometerSet.ACCELEROMETER_Z) as? Float

                    if (x != null && y != null && z != null) {
                        _sensorDataFlow.emit(
                            SensorData(
                                timestamp = timestamp,
                                accelerometerX = x,
                                accelerometerY = y,
                                accelerometerZ = z
                            )
                        )
                    }
                }

                else -> {
                    Log.d(TAG, "Unknown sensor data type")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process sensor data point", e)
        }
    }
}