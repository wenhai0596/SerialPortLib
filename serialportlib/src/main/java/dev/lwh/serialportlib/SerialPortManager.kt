package dev.lwh.serialportlib

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import android.util.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
/**
 * Created by LWH on 2026/4/11.
 * Copyright (c) 2026 FakeCompany. All rights reserved.
 */
class SerialPortManager(private val config: SerialPortConfig) {

    companion object {
        private const val TAG = "SerialManager"
        init { System.loadLibrary("serialportlib") }
    }

    private var fileDescriptor: FileDescriptor? = null
    private var inputStream: FileInputStream? = null
    private var outputStream: FileOutputStream? = null

    // 协程生命周期管理
    private var managerJob = SupervisorJob()
    private var scope = CoroutineScope(Dispatchers.IO + managerJob)
    private var readJob: Job? = null
    private var writeJob: Job? = null
    private var reconnectJob: Job? = null
    private var timeoutJob: Job? = null

    private val _events = MutableSharedFlow<SerialEvent>(
        replay = 0, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events = _events.asSharedFlow()
    var callback: ((SerialEvent) -> Unit)? = null

    private val sendChannel = Channel<ByteArray>(Channel.UNLIMITED)
    private val byteBuffer = ArrayDeque<Byte>()
    private var lastFrameData: ByteArray? = null

    @Volatile private var isRunning = false
    @Volatile private var isDestroyed = false
    @Volatile private var isManualDisconnect = false

    val isConnected: Boolean get() = isRunning

    private external fun openDevice(path: String, b: Int, d: Int, p: Int, s: Int): FileDescriptor?
    private external fun readNative(fd: FileDescriptor, buffer: ByteArray): Int
    private external fun closeDevice()

    /**
     * 连接串口
     */
    fun connect() {
        if (isDestroyed) return
        if (isRunning) return
        isManualDisconnect = false
        reconnectJob?.cancel()

        try {
            val device = File(config.path)
            if (!device.exists()) throw IOException("Node not found: ${config.path}")

            if (!device.canRead() || !device.canWrite()) {
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "chmod 666 ${config.path}"))
                process.waitFor()
            }

            fileDescriptor = openDevice(config.path, config.baudRate, config.dataBits, config.parity, config.stopBits)
                ?: throw IOException("JNI Open Failed")

            inputStream = FileInputStream(fileDescriptor)
            outputStream = FileOutputStream(fileDescriptor)

            isRunning = true
            startReadLoop()
            startWriteLoop()

            scope.launch { dispatchEvent(SerialEvent.Connected) }
        } catch (e: Exception) {
            handleFailure("Connect Error: ${e.message}")
        }
    }

    private fun handleFailure(msg: String) {
        if (isManualDisconnect || isDestroyed) return

        scope.launch { dispatchEvent(SerialEvent.Error(msg)) }

        if (config.autoReconnect && reconnectJob?.isActive != true) {
            startAutoReconnect()
        }
    }

    private fun startAutoReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            while (!isRunning && !isDestroyed && !isManualDisconnect) {
                Log.d(TAG, "Attempting to reconnect in 3s...")
                delay(3000)
                connect()
            }
        }
    }

    private fun startReadLoop() {
        val fd = fileDescriptor ?: return
        readJob?.cancel()
        readJob = scope.launch(Dispatchers.IO) {
            val tempBuffer = ByteArray(config.readBufferSize)
            while (isActive && isRunning) {
                try {
                    val size = readNative(fd, tempBuffer)
                    if (size > 0) {
                        handleIncomingData(tempBuffer.copyOfRange(0, size))
                    } else if (size < 0) {
                        internalDisconnect() // 非正常断开
                        break
                    }
                } catch (e: Exception) {
                    if (isRunning) internalDisconnect()
                    break
                }
            }
        }
    }

    private fun handleIncomingData(data: ByteArray) {
        synchronized(byteBuffer) {
            data.forEach { byteBuffer.addLast(it) }

            // 帧头校验
            config.frameHeader?.let { header ->
                while (byteBuffer.size >= header.size) {
                    val match = header.indices.all { i -> byteBuffer.elementAt(i) == header[i] }
                    if (match) break else byteBuffer.removeFirst()
                }
            }
        }

        // 分帧逻辑
        if (config.frameLength != null && config.frameLength > 0) {
            processFixedLength(config.frameLength)
        } else {
            timeoutJob?.cancel()
            timeoutJob = scope.launch {
                delay(config.frameTimeout)
                dispatchByTimeout()
            }
        }
    }

    private fun processFixedLength(len: Int) {
        synchronized(byteBuffer) {
            while (byteBuffer.size >= len) {
                val frame = ByteArray(len) { byteBuffer.removeFirst() }
                emitFrame(frame)
            }
        }
    }

    private fun dispatchByTimeout() {
        synchronized(byteBuffer) {
            if (byteBuffer.isEmpty()) return
            if (config.frameHeader != null && byteBuffer.size < config.frameHeader.size) {
                byteBuffer.clear()
                return
            }
            val frame = byteBuffer.toByteArray()
            byteBuffer.clear()
            emitFrame(frame)
        }
    }

    private fun emitFrame(frame: ByteArray) {
        if (config.filterDuplicates && lastFrameData?.contentEquals(frame) == true) return
        lastFrameData = frame
        scope.launch { dispatchEvent(SerialEvent.DataReceived(frame)) }
    }

    private fun startWriteLoop() {
        writeJob?.cancel()
        writeJob = scope.launch(Dispatchers.IO) {
            for (data in sendChannel) {
                try {
                    outputStream?.let {
                        it.write(data)
                        it.flush()
                    }
                } catch (e: Exception) {
                    handleFailure("Write Error: ${e.message}")
                }
            }
        }
    }

    fun sendData(data: ByteArray) {
        if (isRunning) sendChannel.trySend(data)
    }

    fun sendHex(hexString: String) {
        val cleaned = hexString.replace(" ", "")
        if (cleaned.length % 2 != 0) return
        val data = ByteArray(cleaned.length / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        sendData(data)
    }

    private suspend fun dispatchEvent(event: SerialEvent) {
        if (isDestroyed) return
        if (!isRunning && event is SerialEvent.DataReceived) {
            return
        }
        if (isManualDisconnect && event !is SerialEvent.Disconnected) {
            return
        }
        _events.emit(event)
        withContext(Dispatchers.Main) {
            callback?.invoke(event)
        }
    }

    fun disconnect() {
        isManualDisconnect = true
        reconnectJob?.cancel()
        internalDisconnect()
    }

    private fun internalDisconnect() {
        if (!isRunning) return
        isRunning = false
        timeoutJob?.cancel()

        try {
            inputStream?.close()
            outputStream?.close()
            closeDevice()
        } catch (e: Exception) {
            Log.e(TAG, "Close error: ${e.message}")
        } finally {
            inputStream = null
            outputStream = null
            fileDescriptor = null
            synchronized(byteBuffer) { byteBuffer.clear() }
            scope.launch { dispatchEvent(SerialEvent.Disconnected) }

            // 如果不是手动断开的，触发重连逻辑
            if (!isManualDisconnect && !isDestroyed) {
                handleFailure("Unexpectedly disconnected")
            }
        }
    }

    fun destroy() {
        isDestroyed = true
        disconnect()
        managerJob.cancel()
    }
}

data class SerialPortConfig(
    val path: String,
    val baudRate: Int,
    val dataBits: Int = 8,
    val parity: Int = 0,
    val stopBits: Int = 1,
    val frameTimeout: Long = 50,           //帧超时时间 (ms)
    val autoReconnect: Boolean = true,     //自动重连开关
    val readBufferSize: Int = 1024,        //读取缓冲区大小。
    val frameHeader: List<Byte>? = null,    //帧头特征
    val filterDuplicates: Boolean = false, // 去重过滤
    val frameLength: Int? = null           // 定长分帧
)
