package com.example.idevagain.communication

import android.content.Context
import android.util.Log
import com.example.idevagain.health.SensorData
import com.google.android.gms.wearable.*
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets

class DataTransmissionService private constructor(private val context: Context) {

    companion object {
        private const val TAG = "DataTransmissionService"
        private const val SENSOR_DATA_PATH = "/sensor_data"
        private const val HEART_RATE_CAPABILITY = "heart_rate_receiver"

        @Volatile
        private var INSTANCE: DataTransmissionService? = null

        fun getInstance(context: Context): DataTransmissionService {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: DataTransmissionService(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    // 데이터 클라이언트 초기화
    private val dataClient: DataClient by lazy {
        Wearable.getDataClient(context)
    }

    private val messageClient: MessageClient by lazy {
        Wearable.getMessageClient(context)
    }

    private val capabilityClient: CapabilityClient by lazy {
        Wearable.getCapabilityClient(context)
    }

    // 연결된 노드들
    private var connectedNodes = setOf<Node>()

    fun initialize() {
        serviceScope.launch {
            updateConnectedNodes()
        }
    }

    private suspend fun updateConnectedNodes() {
        try {
            val nodes = capabilityClient.getCapability(
                HEART_RATE_CAPABILITY,
                CapabilityClient.FILTER_REACHABLE
            ).await()

            connectedNodes = nodes.nodes
            Log.d(TAG, "Connected nodes updated: ${connectedNodes.size} nodes found")

            connectedNodes.forEach { node ->
                Log.d(TAG, "Connected node: ${node.displayName} (${node.id})")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update connected nodes", e)
        }
    }

    fun sendSensorData(sensorData: SensorData) {
        serviceScope.launch {
            try {
                // JSON으로 센서 데이터 직렬화
                val jsonData = gson.toJson(sensorData)

                // 모든 연결된 노드에 데이터 전송
                connectedNodes.forEach { node ->
                    sendDataToNode(node.id, jsonData)
                }

                // 연결된 노드가 없으면 노드 목록 업데이트 후 재시도
                if (connectedNodes.isEmpty()) {
                    updateConnectedNodes()
                    if (connectedNodes.isNotEmpty()) {
                        connectedNodes.forEach { node ->
                            sendDataToNode(node.id, jsonData)
                        }
                    }
                }

            } catch (e: Exception) {
                Log.e(TAG, "Failed to send sensor data", e)
            }
        }
    }

    private suspend fun sendDataToNode(nodeId: String, jsonData: String) {
        try {
            // DataClient를 사용한 데이터 전송
            val dataItem = PutDataMapRequest.create(SENSOR_DATA_PATH).apply {
                dataMap.putString("sensor_data", jsonData)
                dataMap.putLong("timestamp", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()

            dataClient.putDataItem(dataItem).await()
            Log.d(TAG, "Data sent to node $nodeId successfully")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to send data to node $nodeId", e)

            // DataClient 실패 시 MessageClient로 재시도
            try {
                messageClient.sendMessage(
                    nodeId,
                    SENSOR_DATA_PATH,
                    jsonData.toByteArray(StandardCharsets.UTF_8)
                ).await()
                Log.d(TAG, "Data sent via message to node $nodeId successfully")
            } catch (messageException: Exception) {
                Log.e(TAG, "Failed to send message to node $nodeId", messageException)
            }
        }
    }

    fun sendBatchData(sensorDataList: List<SensorData>) {
        serviceScope.launch {
            try {
                val jsonData = gson.toJson(sensorDataList)

                connectedNodes.forEach { node ->
                    sendBatchDataToNode(node.id, jsonData)
                }

                if (connectedNodes.isEmpty()) {
                    updateConnectedNodes()
                    if (connectedNodes.isNotEmpty()) {
                        connectedNodes.forEach { node ->
                            sendBatchDataToNode(node.id, jsonData)
                        }
                    }
                }

            } catch (e: Exception) {
                Log.e(TAG, "Failed to send batch sensor data", e)
            }
        }
    }

    private suspend fun sendBatchDataToNode(nodeId: String, jsonData: String) {
        try {
            val dataItem = PutDataMapRequest.create("${SENSOR_DATA_PATH}_batch").apply {
                dataMap.putString("batch_sensor_data", jsonData)
                dataMap.putLong("timestamp", System.currentTimeMillis())
                dataMap.putInt("data_count", gson.fromJson(jsonData, Array<SensorData>::class.java).size)
            }.asPutDataRequest().setUrgent()

            dataClient.putDataItem(dataItem).await()
            Log.d(TAG, "Batch data sent to node $nodeId successfully")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to send batch data to node $nodeId", e)
        }
    }

    fun checkConnectedDevices(): Int {
        serviceScope.launch {
            updateConnectedNodes()
        }
        return connectedNodes.size
    }

    fun isConnectedToPhone(): Boolean {
        return connectedNodes.isNotEmpty()
    }

    fun cleanup() {
        serviceScope.cancel()
    }
}