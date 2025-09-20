package com.example.idevagain.service

import android.content.Intent
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.example.idevagain.data.SensorData
import com.example.idevagain.repository.SensorDataRepository
import com.google.android.gms.wearable.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class WearDataListenerService : WearableListenerService() {

    companion object {
        private const val TAG = "WearDataListenerService"
        const val ACTION_SENSOR_DATA_RECEIVED = "action_sensor_data_received"
        const val EXTRA_SENSOR_DATA = "extra_sensor_data"
        private const val SENSOR_DATA_PATH = "/sensor_data"
        private const val BATCH_SENSOR_DATA_PATH = "/sensor_data_batch"
    }

    private val gson = Gson()
    private lateinit var sensorDataRepository: SensorDataRepository

    override fun onCreate() {
        super.onCreate()
        sensorDataRepository = SensorDataRepository.getInstance(this)
        Log.d(TAG, "WearDataListenerService created")
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        Log.d(TAG, "Data changed received")

        for (event in dataEvents) {
            when (event.type) {
                DataEvent.TYPE_CHANGED -> {
                    val dataItem = event.dataItem
                    when (dataItem.uri.path) {
                        SENSOR_DATA_PATH -> {
                            handleSensorData(dataItem)
                        }
                        BATCH_SENSOR_DATA_PATH -> {
                            handleBatchSensorData(dataItem)
                        }
                    }
                }
                DataEvent.TYPE_DELETED -> {
                    Log.d(TAG, "Data deleted: ${event.dataItem.uri}")
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        Log.d(TAG, "Message received: ${messageEvent.path}")

        when (messageEvent.path) {
            SENSOR_DATA_PATH -> {
                val data = String(messageEvent.data)
                try {
                    val sensorData = gson.fromJson(data, SensorData::class.java)
                    processSensorData(sensorData)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse sensor data from message", e)
                }
            }
        }
    }

    private fun handleSensorData(dataItem: DataItem) {
        try {
            val dataMap = DataMapItem.fromDataItem(dataItem).dataMap
            val sensorDataJson = dataMap.getString("sensor_data")

            if (sensorDataJson != null) {
                val sensorData = gson.fromJson(sensorDataJson, SensorData::class.java)
                processSensorData(sensorData)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process sensor data", e)
        }
    }

    private fun handleBatchSensorData(dataItem: DataItem) {
        try {
            val dataMap = DataMapItem.fromDataItem(dataItem).dataMap
            val batchDataJson = dataMap.getString("batch_sensor_data")
            val dataCount = dataMap.getInt("data_count", 0)

            if (batchDataJson != null) {
                val typeToken = object : TypeToken<List<SensorData>>() {}.type
                val sensorDataList: List<SensorData> = gson.fromJson(batchDataJson, typeToken)

                Log.d(TAG, "Processing batch data: $dataCount items")
                sensorDataList.forEach { sensorData ->
                    processSensorData(sensorData)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process batch sensor data", e)
        }
    }

    private fun processSensorData(sensorData: SensorData) {
        try {
            // 데이터베이스에 저장
            sensorDataRepository.saveSensorData(sensorData)

            // UI 업데이트를 위한 브로드캐스트
            val intent = Intent(ACTION_SENSOR_DATA_RECEIVED).apply {
                putExtra(EXTRA_SENSOR_DATA, gson.toJson(sensorData))
            }
            LocalBroadcastManager.getInstance(this).sendBroadcast(intent)

            Log.d(TAG, "Sensor data processed: $sensorData")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to process sensor data", e)
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        Log.d(TAG, "Capability changed: ${capabilityInfo.name}")
        val connectedNodes = capabilityInfo.nodes
            .filter { it.isNearby }
            .map { "${it.displayName} (${it.id})" }

        Log.d(TAG, "Connected nearby nodes: $connectedNodes")
    }

    override fun onPeerConnected(peer: Node) {
        Log.d(TAG, "Peer connected: ${peer.displayName} (${peer.id})")
    }

    override fun onPeerDisconnected(peer: Node) {
        Log.d(TAG, "Peer disconnected: ${peer.displayName} (${peer.id})")
    }
}