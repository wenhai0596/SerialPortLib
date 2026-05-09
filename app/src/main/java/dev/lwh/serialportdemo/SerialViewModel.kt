package dev.lwh.serialportdemo

/**
 * Created by LWH on 2026/4/11.
 * Copyright (c) 2026 FakeCompany. All rights reserved.
 */

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.lwh.serialportlib.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch
import java.io.RandomAccessFile

enum class LogType {
    SEND, RECEIVE, SYSTEM, ERROR
}

data class SerialLog(
    val id: Long = System.nanoTime(),
    val message: String,
    val type: LogType,
    val timestamp: Long = System.currentTimeMillis()
)

class SerialViewModel(application: Application) : AndroidViewModel(application) {
    private val TAG = "SerialViewModel"
    private val _cpuUsage = MutableStateFlow(0)
    val cpuUsage = _cpuUsage.asStateFlow()
    private val _memUsage = MutableStateFlow(0)
    val memUsage = _memUsage.asStateFlow()
    private val _appMemUsage = MutableStateFlow(0)
    val appMemUsage = _appMemUsage.asStateFlow()

    val availablePorts = SerialPortFinder.getAllDevices()
    // 当前选中的串口路径，默认设置序号为 9 的设备
    var selectedPath by mutableStateOf("/dev/ttyS9")
    val baudRateOptions = listOf(2400, 4800, 9600, 19200, 38400, 57600, 115200)
    // 当前选中的波特率，默认 9600
    var selectedBaudRate by mutableIntStateOf(9600)
    private var eventJob: Job? = null

    private var serialManager:SerialPortManager? = null
    var isConnected by mutableStateOf(false)
        private set
    private val _logs = MutableStateFlow<List<SerialLog>>(emptyList())
    val logs = _logs.asStateFlow()
    private val logQueue = ArrayDeque<SerialLog>(501)
    private val logChannel = Channel<SerialLog>(capacity = Channel.UNLIMITED)
    init {
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val cpu = (getCpuUsage() * 100).toInt()
                _cpuUsage.value = cpu
                _appMemUsage.value = getAppPssMemory(getApplication())
                _memUsage.value = (getMemoryUsage(getApplication())*100).toInt()
                delay(2000)
            }
        }
        viewModelScope.launch {
            try {
                logChannel.consumeAsFlow()
                    .collect { log ->
                    updateLogBuffer(log)
                }
            } catch (e: Exception) {
                Log.e(TAG, "日志收集协程异常", e)
            }
        }
    }
    //整个系统内存使用
    private fun getMemoryUsage(context: Context): Float {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val usedMem = memoryInfo.totalMem - memoryInfo.availMem
        return usedMem.toFloat() / memoryInfo.totalMem
    }
    //app使用内存
    private fun getAppPssMemory(context: Context): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = am.getProcessMemoryInfo(intArrayOf(Process.myPid()))
        return memInfo[0].totalPss / 1024
    }
    private fun readCpuStat(): Pair<Long, Long> {
        val reader = RandomAccessFile("/proc/stat", "r")
        val load = reader.readLine()
        reader.close()

        val toks = load.split("\\s+".toRegex())
        val idle = toks[4].toLong()
        val total = toks.drop(1).sumOf { it.toLong() }

        return total to idle
    }

    private fun getCpuUsage(): Float {
        val (total1, idle1) = readCpuStat()
        Thread.sleep(360)
        val (total2, idle2) = readCpuStat()

        val totalDiff = total2 - total1
        val idleDiff = idle2 - idle1

        return if (totalDiff == 0L) 0f
        else (totalDiff - idleDiff).toFloat() / totalDiff
    }

    fun toggleConnection() {
        if (isConnected) {
            serialManager?.disconnect()
            isConnected = false
            return
        }
        connectSerialPort()
    }
    private fun connectSerialPort(){
        val config = SerialPortConfig(
            path = selectedPath,
            baudRate = selectedBaudRate,
            //frameLength = 16, // 根据你的设备需求
            //filterDuplicates = true
            //frameHeader = listOf(0x01.toByte(), 0x02.toByte()),
        )

        serialManager = SerialPortManager(config)

        eventJob?.cancel()
        eventJob = viewModelScope.launch {
            serialManager!!.events.collect { event ->
                handleSerialEvent(event, config.path)
            }
        }
        serialManager?.connect()
    }
    private fun handleSerialEvent(event: SerialEvent, path: String) {
        when (event) {
            is SerialEvent.Connected -> {
                isConnected = true
                addLog("✅ $path 已连接", LogType.SYSTEM)
            }
            is SerialEvent.Disconnected -> {
                isConnected = false
                addLog("ℹ️ $path 已断开", LogType.SYSTEM)
            }
            is SerialEvent.DataReceived -> {
                val rawData = event.data
                val hexStr = rawData.toHexString()
                addLog("📥 接收: $hexStr", LogType.RECEIVE)

                if (rawData.size == 16) {
                    try {
                        val weight = String(rawData, 2, 10).trim()
                        addLog("⚖️ 重量: $weight", LogType.RECEIVE)
                    } catch (e: Exception) {
                        Log.e(TAG, "解析解析错误", e)
                    }
                }
            }
            is SerialEvent.Error -> {
                addLog("❌ 错误: ${event.message}", LogType.ERROR)
            }
        }
    }
    private fun addLog(msg: String, type: LogType) {
        val newLog = SerialLog(
            id = System.nanoTime(),
            message = msg,
            type = type
        )

        synchronized(logQueue) {
            if (logQueue.size >= 500) {
                logQueue.removeLast()
            }
            logQueue.addFirst(newLog)
            _logs.value = logQueue.toList()
        }
    }
    private fun updateLogBuffer(newLog: SerialLog) {
        synchronized(logQueue) {
            if (logQueue.size >= 500) {
                logQueue.removeLast()
            }
            logQueue.addFirst(newLog)
            _logs.value = logQueue.toList()
        }
    }

    // 清空日志
    fun clearLogs() {
        synchronized(logQueue) {
            logQueue.clear()
            while (logChannel.tryReceive().isSuccess) { /* 继续 */ }
            _logs.value = emptyList()
        }
        Log.d(TAG, "日志已清空")
    }

    // 发送数据并记录日志
    fun sendHexData(hex: String) {
        if (!isConnected) {
            addLog("⚠️ 发送失败：串口未连接", LogType.ERROR)
            return
        }

        if (hex.isBlank()) return

        try {
            serialManager?.sendHex(hex)
            addLog("📤 发送: $hex", LogType.SEND)
        } catch (e: Exception) {
            addLog("❌ 发送异常: ${e.message}", LogType.ERROR)
        }
    }

    override fun onCleared() {
        super.onCleared()
        eventJob?.cancel()
        serialManager?.destroy()
    }
}