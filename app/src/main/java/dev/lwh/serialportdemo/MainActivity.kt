package dev.lwh.serialportdemo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.SettingsInputComponent
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lwh.serialportdemo.ui.theme.SerialportDemoTheme
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: SerialViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SerialportDemoTheme {
                SerialScreen(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SerialScreen(viewModel: SerialViewModel) {
    var inputText by remember { mutableStateOf("55AA010203") }
    // 下拉菜单展开状态
    var pathExpanded by remember { mutableStateOf(false) }
    var baudExpanded by remember { mutableStateOf(false) }
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val cpuUsage by viewModel.cpuUsage.collectAsStateWithLifecycle()
    val memUsage by viewModel.memUsage.collectAsStateWithLifecycle()
    val appMemUsage by viewModel.appMemUsage.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("串口调试助手", style = MaterialTheme.typography.titleMedium) },
                actions = {
                    // 系统状态展示区域
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        UsageIndicator(label = "CPU", value = cpuUsage)
                        Spacer(modifier = Modifier.width(8.dp))
                        UsageIndicator(label = "MEM", value = memUsage, tip = appMemUsage.toString())
                    }
                }
            )
        },
        bottomBar = {
            // 底部发送区域：更宽大的发送按钮
            Surface(tonalElevation = 8.dp, shadowElevation = 8.dp) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .navigationBarsPadding()
                        .imePadding(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("输入Hex指令") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = { viewModel.sendHexData(inputText) },
                        enabled = viewModel.isConnected,
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp)
                    ) {
                        Text("发送数据", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            // 操作栏：连接状态、连接按钮、清空按钮紧凑排列
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(start = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 串口选择
                DropdownSelector(
                    label = viewModel.selectedPath.removePrefix("/dev/"),
                    expanded = pathExpanded,
                    onExpandChange = { pathExpanded = it },
                    enabled = !viewModel.isConnected,
                    icon = Icons.Default.SettingsInputComponent
                ) {
                    viewModel.availablePorts.forEach { path ->
                        DropdownMenuItem(
                            text = { Text(path) },
                            onClick = {
                                viewModel.selectedPath = path
                                pathExpanded = false
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(20.dp))

                // 波特率选择
                DropdownSelector(
                    label = viewModel.selectedBaudRate.toString(),
                    expanded = baudExpanded,
                    onExpandChange = { baudExpanded = it },
                    enabled = !viewModel.isConnected,
                    icon = null
                ) {
                    viewModel.baudRateOptions.forEach { rate ->
                        DropdownMenuItem(
                            text = { Text(rate.toString()) },
                            onClick = {
                                viewModel.selectedBaudRate = rate
                                baudExpanded = false
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))


                // 状态指示
                Surface(
                    color = (if (viewModel.isConnected) Color(0xFF4CAF50) else Color.Gray).copy(alpha = 0.1f),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = if (viewModel.isConnected) "● 已连接" else "○ 未连接",
                        color = if (viewModel.isConnected) Color(0xFF4CAF50) else Color.Gray,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // 连接按钮
                Button(
                    onClick = { viewModel.toggleConnection() },
                    modifier = Modifier
                        .height(56.dp)
                        .width(100.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (viewModel.isConnected)
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Text(
                        text = if (viewModel.isConnected) "断 开" else "连 接",
                        fontSize = 18.sp, // 字体变大
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(16.dp)) // 间距拉开到 16dp，防误触

                // 清空按钮
                OutlinedButton(
                    onClick = { viewModel.clearLogs() },
                    modifier = Modifier
                        .height(56.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    Text(
                        text = "清空日志",
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 日志区域
            LogRegion(
                logs = logs,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
@Composable
fun UsageIndicator(label: String, value: Int, tip: String = "") {
    val color = when {
        value > 80 -> Color.Red
        value > 50 -> Color(0xFFFFA500) // 橙色
        else -> MaterialTheme.colorScheme.primary
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label: ",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 20.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = if (tip == "") "$value%" else "$value% ($tip MB)",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 18.sp),
            color = color
        )
    }
}

/**
 * 提取通用的下拉选择组件，保持界面统一
 */
@Composable
fun DropdownSelector(
    label: String,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    content: @Composable ColumnScope.() -> Unit
) {
    Box {
        OutlinedCard(
            onClick = { onExpandChange(true) },
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.5.dp, if (enabled) MaterialTheme.colorScheme.outline else Color.Gray.copy(alpha = 0.3f)),
            modifier = Modifier.height(56.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(
                        icon, null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium
                    ),
                )
                Icon(
                    Icons.Default.ArrowDropDown,
                    null,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandChange(false) }, content = content)
    }
}

@Composable
fun StatusPoint(isConnected: Boolean) {
    Surface(
        color = (if (isConnected) Color(0xFF4CAF50) else Color.Gray).copy(alpha = 0.2f),
        shape = CircleShape,
        modifier = Modifier.size(24.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Surface(
                shape = CircleShape,
                color = if (isConnected) Color(0xFF4CAF50) else Color.Gray,
                modifier = Modifier.size(8.dp)
            ) {}
        }
    }
}

/**
 * 串口日志显示区域组件
 */
@Composable
fun LogRegion(
    logs: List<SerialLog>,
    modifier: Modifier = Modifier
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val listState = rememberLazyListState()

    // 2. 核心逻辑：当日志列表长度变化时，强制滚动到索引 0 (即 reverseLayout 下的最底部)
    LaunchedEffect(logs) {
        if (logs.isNotEmpty()) {
            // 使用 scrollToItem(0) 瞬移，或 animateScrollToItem(0) 平滑滚动
            listState.scrollToItem(0)
        }
    }
    Box(modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Card(
            modifier = Modifier.fillMaxSize(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF121212)),
            border = BorderStroke(1.5.dp, Color.DarkGray), // 稍微加粗边框
            shape = RoundedCornerShape(12.dp) // 与操作按钮圆角保持一致
        ) {
            LazyColumn(
                modifier = Modifier
                    .padding(8.dp)
                    .fillMaxSize(),
                state = listState,
                reverseLayout = true
            ) {
                items(
                    items = logs,
                    key = { it.id }
                ) { log ->
                    LogItemView(log, timeFormatter)
                }
            }
        }
    }
}
@Composable
fun LogItemView(log: SerialLog, timeFormatter: SimpleDateFormat){
    val color = when (log.type) {
        LogType.SEND -> Color(0xFF64B5F6)    // 蓝色
        LogType.RECEIVE -> Color(0xFF81C784) // 绿色
        LogType.ERROR -> Color(0xFFF44336)   // 红色
        LogType.SYSTEM -> Color.Gray
    }
    Text(
        text = "[${timeFormatter.format(log.timestamp)}] ${log.message}",
        color = color,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp
        ),
        modifier = Modifier.padding(vertical = 2.dp)
    )
}