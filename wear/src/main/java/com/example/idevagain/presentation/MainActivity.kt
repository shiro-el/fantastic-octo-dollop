package com.example.idevagain.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material.*
import com.example.idevagain.health.HealthSensorService
import com.example.idevagain.health.SensorData
import com.example.idevagain.presentation.theme.IdevagainTheme
import com.example.idevagain.repository.WearSensorDataRepository
import com.example.idevagain.repository.WearDataStatistics
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "WearMainActivity"
    }

    private lateinit var healthSensorService: HealthSensorService
    private lateinit var sensorDataRepository: WearSensorDataRepository

    // 권한 요청 런처
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            Log.d(TAG, "All permissions granted")
            startHealthTracking()
        } else {
            Log.e(TAG, "Some permissions were denied")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        setTheme(android.R.style.Theme_DeviceDefault)

        // 서비스 초기화
        healthSensorService = HealthSensorService.getInstance(this)
        sensorDataRepository = WearSensorDataRepository.getInstance(this)

        // 권한 확인 및 요청
        checkAndRequestPermissions()

        setContent {
            WearApp(healthSensorService, sensorDataRepository)
        }
    }

    private fun checkAndRequestPermissions() {
        val requiredPermissions = arrayOf(
            Manifest.permission.BODY_SENSORS,
            "com.samsung.android.providers.context.permission.WRITE_USE_APP_FEATURE_SURVEY",
            "com.samsung.permission.HEALTH_TRACKER"
        )

        val permissionsToRequest = requiredPermissions.filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            startHealthTracking()
        }
    }

    private fun startHealthTracking() {
        Log.d(TAG, "Starting health tracking...")

        lifecycleScope.launch {
            try {
                // 헬스 센서 서비스 연결
                Log.d(TAG, "Connecting to health sensor service...")
                healthSensorService.connect()

                // 센서 데이터 스트림 구독
                Log.d(TAG, "Subscribing to sensor data stream...")
                healthSensorService.sensorDataFlow.collect { sensorData ->
                    // 워치 로컬에 데이터 저장
                    sensorDataRepository.saveSensorData(sensorData)
                    Log.d(TAG, "Sensor data saved locally: $sensorData")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in health tracking", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        healthSensorService.disconnect()
    }
}

@Composable
fun WearApp(
    healthSensorService: HealthSensorService? = null,
    sensorDataRepository: WearSensorDataRepository? = null
) {
    var currentScreen by remember { mutableStateOf("main") }

    when (currentScreen) {
        "main" -> MainScreen(
            healthSensorService = healthSensorService,
            sensorDataRepository = sensorDataRepository,
            onNavigateToData = { currentScreen = "data" },
            onNavigateToStats = { currentScreen = "stats" }
        )
        "data" -> DataScreen(
            sensorDataRepository = sensorDataRepository,
            onBack = { currentScreen = "main" }
        )
        "stats" -> StatsScreen(
            sensorDataRepository = sensorDataRepository,
            onBack = { currentScreen = "main" }
        )
    }
}

@Composable
fun MainScreen(
    healthSensorService: HealthSensorService?,
    sensorDataRepository: WearSensorDataRepository?,
    onNavigateToData: () -> Unit,
    onNavigateToStats: () -> Unit
) {
    var heartRate by remember { mutableStateOf(0) }
    var isTracking by remember { mutableStateOf(false) }
    var totalRecords by remember { mutableStateOf(0) }

    // 센서 데이터 구독
    LaunchedEffect(healthSensorService) {
        healthSensorService?.sensorDataFlow?.collect { sensorData ->
            heartRate = sensorData.heartRate ?: 0
            isTracking = true
        }
    }

    // 통계 업데이트
    LaunchedEffect(sensorDataRepository) {
        sensorDataRepository?.let { repo ->
            val stats = repo.getStatistics()
            totalRecords = stats.totalRecords
        }
    }

    IdevagainTheme {
        val listState = rememberLazyListState()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colors.background)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                TimeText()
            }

            item {
                Text(
                    text = "생체 신호 모니터링",
                    style = MaterialTheme.typography.title3,
                    color = MaterialTheme.colors.primary,
                    textAlign = TextAlign.Center
                )
            }

            item {
                Card(
                    onClick = { },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (heartRate > 0) {
                            Text(
                                text = "심박수",
                                style = MaterialTheme.typography.caption1,
                                color = MaterialTheme.colors.onSurface
                            )
                            Text(
                                text = "$heartRate BPM",
                                style = MaterialTheme.typography.title2,
                                color = Color.Red
                            )
                        } else {
                            Text(
                                text = "심박수 측정 중...",
                                style = MaterialTheme.typography.body1,
                                color = MaterialTheme.colors.onSurface
                            )
                        }

                        Text(
                            text = if (isTracking) "✓ 추적 중" else "● 대기 중",
                            style = MaterialTheme.typography.caption1,
                            color = if (isTracking) Color.Green else Color.Gray
                        )
                    }
                }
            }

            item {
                Text(
                    text = "수집된 데이터: $totalRecords 개",
                    style = MaterialTheme.typography.body2,
                    color = MaterialTheme.colors.onBackground
                )
            }

            item {
                Button(
                    onClick = onNavigateToStats,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("통계 보기")
                }
            }

            item {
                Button(
                    onClick = onNavigateToData,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("데이터 관리")
                }
            }
        }
    }
}

@Composable
fun StatsScreen(
    sensorDataRepository: WearSensorDataRepository?,
    onBack: () -> Unit
) {
    var statistics by remember { mutableStateOf<WearDataStatistics?>(null) }

    LaunchedEffect(sensorDataRepository) {
        sensorDataRepository?.let { repo ->
            statistics = repo.getStatistics()
        }
    }

    IdevagainTheme {
        val listState = rememberLazyListState()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colors.background)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "통계 정보",
                    style = MaterialTheme.typography.title3,
                    color = MaterialTheme.colors.primary
                )
            }

            statistics?.let { stats ->
                item {
                    Card(
                        onClick = { },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                text = "총 기록: ${stats.totalRecords}개",
                                style = MaterialTheme.typography.body1
                            )

                            stats.averageHeartRate?.let { avg ->
                                Text(
                                    text = "평균 심박수: %.1f BPM".format(avg),
                                    style = MaterialTheme.typography.body1
                                )
                            }

                            stats.minHeartRate?.let { min ->
                                Text(
                                    text = "최소 심박수: $min BPM",
                                    style = MaterialTheme.typography.body1
                                )
                            }

                            stats.maxHeartRate?.let { max ->
                                Text(
                                    text = "최대 심박수: $max BPM",
                                    style = MaterialTheme.typography.body1
                                )
                            }

                            val durationMinutes = stats.recordingDuration / (1000 * 60)
                            Text(
                                text = "측정 시간: ${durationMinutes}분",
                                style = MaterialTheme.typography.body1
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("돌아가기")
                }
            }
        }
    }
}

@Composable
fun DataScreen(
    sensorDataRepository: WearSensorDataRepository?,
    onBack: () -> Unit
) {
    var exportMessage by remember { mutableStateOf("") }
    var isExporting by remember { mutableStateOf(false) }

    IdevagainTheme {
        val listState = rememberLazyListState()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colors.background)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "데이터 관리",
                    style = MaterialTheme.typography.title3,
                    color = MaterialTheme.colors.primary
                )
            }

            if (exportMessage.isNotEmpty()) {
                item {
                    Card(
                        onClick = { },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = exportMessage,
                            style = MaterialTheme.typography.caption1,
                            modifier = Modifier.padding(8.dp),
                            color = if (exportMessage.contains("성공")) Color.Green else Color.Red
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        if (!isExporting) {
                            isExporting = true
                            sensorDataRepository?.let { repo ->
                                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                                    try {
                                        val path = repo.exportToCsv()
                                        exportMessage = "CSV 내보내기 성공!\n$path"
                                    } catch (e: Exception) {
                                        exportMessage = "CSV 내보내기 실패: ${e.message}"
                                    } finally {
                                        isExporting = false
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isExporting
                ) {
                    Text(if (isExporting) "내보내는 중..." else "CSV로 내보내기")
                }
            }

            item {
                Button(
                    onClick = {
                        if (!isExporting) {
                            isExporting = true
                            sensorDataRepository?.let { repo ->
                                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                                    try {
                                        val path = repo.exportToJson()
                                        exportMessage = "JSON 내보내기 성공!\n$path"
                                    } catch (e: Exception) {
                                        exportMessage = "JSON 내보내기 실패: ${e.message}"
                                    } finally {
                                        isExporting = false
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isExporting
                ) {
                    Text(if (isExporting) "내보내는 중..." else "JSON으로 내보내기")
                }
            }

            item {
                Button(
                    onClick = {
                        sensorDataRepository?.let { repo ->
                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                                repo.clearAllData()
                                exportMessage = "모든 데이터가 삭제되었습니다."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = Color.Red
                    )
                ) {
                    Text("모든 데이터 삭제", color = Color.White)
                }
            }

            item {
                Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("돌아가기")
                }
            }
        }
    }
}