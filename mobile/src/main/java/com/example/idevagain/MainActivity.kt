package com.example.idevagain

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.example.idevagain.data.SensorData
import com.example.idevagain.repository.DataStatistics
import com.example.idevagain.repository.SensorDataRepository
import com.example.idevagain.service.WearDataListenerService
import com.google.android.gms.wearable.*
import com.google.gson.Gson
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MobileMainActivity"
    }

    private lateinit var sensorDataRepository: SensorDataRepository
    private val gson = Gson()

    // Wearable API 클라이언트
    private lateinit var nodeClient: NodeClient
    private lateinit var capabilityClient: CapabilityClient

    // UI Elements
    private lateinit var heartRateText: TextView
    private lateinit var connectionStatusText: TextView
    private lateinit var dataCountText: TextView
    private lateinit var exportCsvButton: Button
    private lateinit var exportJsonButton: Button
    private lateinit var clearDataButton: Button
    private lateinit var statisticsText: TextView
    private lateinit var lastDataText: TextView

    private var currentHeartRate = 0
    private var dataCount = 0
    private var isConnected = false

    // 권한 요청 런처
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            Log.d(TAG, "All permissions granted")
        } else {
            Log.e(TAG, "Some permissions were denied")
            Toast.makeText(this, "권한이 필요합니다", Toast.LENGTH_SHORT).show()
        }
    }

    // 데이터 수신 브로드캐스트 리시버
    private val dataReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WearDataListenerService.ACTION_SENSOR_DATA_RECEIVED) {
                val sensorDataJson = intent.getStringExtra(WearDataListenerService.EXTRA_SENSOR_DATA)
                if (sensorDataJson != null) {
                    try {
                        val sensorData = gson.fromJson(sensorDataJson, SensorData::class.java)
                        updateUI(sensorData)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse sensor data", e)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "=== onCreate started ===")
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        Log.d(TAG, "=== setContentView completed ===")

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        Log.d(TAG, "=== Starting initialization ===")
        initializeViews()
        Log.d(TAG, "=== Views initialized ===")
        initializeServices()
        Log.d(TAG, "=== Services initialized ===")
        checkAndRequestPermissions()
        Log.d(TAG, "=== Permissions checked ===")
        setupClickListeners()
        Log.d(TAG, "=== Click listeners setup ===")
        updateStatistics()
        Log.d(TAG, "=== Statistics updated ===")
    }

    private fun initializeViews() {
        heartRateText = findViewById(R.id.heartRateText)
        connectionStatusText = findViewById(R.id.connectionStatusText)
        dataCountText = findViewById(R.id.dataCountText)
        exportCsvButton = findViewById(R.id.exportCsvButton)
        exportJsonButton = findViewById(R.id.exportJsonButton)
        clearDataButton = findViewById(R.id.clearDataButton)
        statisticsText = findViewById(R.id.statisticsText)
        lastDataText = findViewById(R.id.lastDataText)

        // 초기 UI 상태 설정
        updateConnectionStatus(false)
        updateDataCount(0)
    }

    private fun initializeServices() {
        sensorDataRepository = SensorDataRepository.getInstance(this)

        // Wearable API 클라이언트 초기화
        nodeClient = Wearable.getNodeClient(this)
        capabilityClient = Wearable.getCapabilityClient(this)

        // 워치 연결 상태 확인
        checkWearableConnection()
    }

    private fun checkAndRequestPermissions() {
        val requiredPermissions = mutableListOf<String>()

        // Android 13+ 에서는 새로운 미디어 권한 사용
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requiredPermissions.addAll(arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            ))
        } else {
            requiredPermissions.addAll(arrayOf(
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ))
        }

        val permissionsToRequest = requiredPermissions.filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            Log.d(TAG, "All permissions already granted")
        }
    }

    private fun setupClickListeners() {
        exportCsvButton.setOnClickListener {
            exportDataToCsv()
        }

        exportJsonButton.setOnClickListener {
            exportDataToJson()
        }

        clearDataButton.setOnClickListener {
            clearAllData()
        }
    }

    private fun updateUI(sensorData: SensorData) {
        runOnUiThread {
            // 심박수 업데이트
            sensorData.heartRate?.let { heartRate ->
                currentHeartRate = heartRate
                heartRateText.text = "심박수: $heartRate BPM"
            }

            // 연결 상태 업데이트
            updateConnectionStatus(true)

            // 데이터 개수 업데이트
            val currentCount = sensorDataRepository.getAllSensorData().size
            updateDataCount(currentCount)

            // 마지막 데이터 정보 업데이트
            val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(sensorData.timestamp))
            lastDataText.text = "마지막 데이터: $timestamp"

            // 통계 업데이트
            updateStatistics()
        }
    }

    private fun updateConnectionStatus(connected: Boolean) {
        isConnected = connected
        connectionStatusText.text = if (connected) "갤럭시 워치 연결됨" else "갤럭시 워치 연결 안됨"
        connectionStatusText.setTextColor(
            ContextCompat.getColor(
                this,
                if (connected) android.R.color.holo_green_dark else android.R.color.holo_red_dark
            )
        )
    }

    private fun updateDataCount(count: Int) {
        dataCount = count
        dataCountText.text = "수집된 데이터: $count 개"
    }

    private fun updateStatistics() {
        lifecycleScope.launch {
            try {
                val statistics = sensorDataRepository.getDataStatistics()
                updateStatisticsUI(statistics)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update statistics", e)
            }
        }
    }

    private fun updateStatisticsUI(statistics: DataStatistics) {
        runOnUiThread {
            val statisticsInfo = buildString {
                append("전체 데이터 포인트: ${statistics.totalDataPoints}\n")
                append("심박수 데이터 포인트: ${statistics.heartRateDataPoints}\n")
                if (statistics.heartRateDataPoints > 0) {
                    append("평균 심박수: %.1f BPM\n".format(statistics.averageHeartRate))
                    append("최소 심박수: ${statistics.minHeartRate} BPM\n")
                    append("최대 심박수: ${statistics.maxHeartRate} BPM\n")
                }
                if (statistics.getRecordingDurationMs() > 0) {
                    append("녹음 시간: %.1f분".format(statistics.getRecordingDurationMs() / (1000.0 * 60.0)))
                }
            }
            statisticsText.text = statisticsInfo
        }
    }

    private fun exportDataToCsv() {
        lifecycleScope.launch {
            try {
                val file = sensorDataRepository.exportToCsv()
                runOnUiThread {
                    if (file != null) {
                        Toast.makeText(this@MainActivity, "CSV 파일로 내보내기 완료: ${file.name}", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@MainActivity, "CSV 내보내기 실패", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export CSV", e)
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "CSV 내보내기 오류: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun exportDataToJson() {
        lifecycleScope.launch {
            try {
                val file = sensorDataRepository.exportToJson()
                runOnUiThread {
                    if (file != null) {
                        Toast.makeText(this@MainActivity, "JSON 파일로 내보내기 완료: ${file.name}", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@MainActivity, "JSON 내보내기 실패", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export JSON", e)
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "JSON 내보내기 오류: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun clearAllData() {
        sensorDataRepository.clearAllData()
        updateDataCount(0)
        heartRateText.text = "심박수: -- BPM"
        lastDataText.text = "마지막 데이터: --"
        statisticsText.text = "통계 정보가 없습니다"
        Toast.makeText(this, "모든 데이터가 삭제되었습니다", Toast.LENGTH_SHORT).show()
    }

    private fun checkWearableConnection() {
        lifecycleScope.launch {
            try {
                // 연결된 노드 확인
                val nodes = nodeClient.connectedNodes.await()
                Log.d(TAG, "Connected nodes: ${nodes.size}")

                if (nodes.isNotEmpty()) {
                    val nodeNames = nodes.map { "${it.displayName} (${it.id})" }
                    Log.d(TAG, "Connected devices: $nodeNames")

                    runOnUiThread {
                        connectionStatusText.text = "워치 연결됨: ${nodes.size}개 기기"
                        connectionStatusText.setTextColor(
                            ContextCompat.getColor(this@MainActivity, android.R.color.holo_green_dark)
                        )
                    }
                } else {
                    Log.w(TAG, "No connected wearable devices found")
                    runOnUiThread {
                        connectionStatusText.text = "워치 연결 안됨 - 워치 앱을 실행해주세요"
                        connectionStatusText.setTextColor(
                            ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark)
                        )
                    }
                }

                // 지원되는 기능 확인
                val capability = capabilityClient.getCapability(
                    "heart_rate_receiver",
                    CapabilityClient.FILTER_REACHABLE
                ).await()

                Log.d(TAG, "Devices with heart_rate_receiver capability: ${capability.nodes.size}")

            } catch (e: Exception) {
                Log.e(TAG, "Failed to check wearable connection", e)
                runOnUiThread {
                    connectionStatusText.text = "연결 확인 실패"
                    connectionStatusText.setTextColor(
                        ContextCompat.getColor(this@MainActivity, android.R.color.holo_red_dark)
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 브로드캐스트 리시버 등록
        LocalBroadcastManager.getInstance(this).registerReceiver(
            dataReceiver,
            IntentFilter(WearDataListenerService.ACTION_SENSOR_DATA_RECEIVED)
        )
        updateStatistics()
        checkWearableConnection() // 앱이 포그라운드로 올때마다 연결 상태 확인
    }

    override fun onPause() {
        super.onPause()
        // 브로드캐스트 리시버 해제
        LocalBroadcastManager.getInstance(this).unregisterReceiver(dataReceiver)
    }

    override fun onDestroy() {
        super.onDestroy()
        sensorDataRepository.cleanup()
    }
}