package dev.lwh.serialportlib

import android.util.Log

/**
 * Created by LWH on 2026/4/11.
 * Copyright (c) 2026 FakeCompany. All rights reserved.
 */
object SerialPortFinder {
    private const val TAG = "SerialPortFinder"
    private val SERIAL_PATTERNS = arrayOf("ttyS", "ttyUSB", "ttyACM", "ttyAMA")//, "ttyFIQ")

    /**
     * 获取系统中所有可用的串口设备列表
     */
    fun getAllDevices(): List<String> {
        val devices = mutableListOf<String>()
        try {
            val devDir = java.io.File("/dev")
            val files = devDir.listFiles()

            files?.forEach { file ->
                val name = file.name
                if (SERIAL_PATTERNS.any { name.startsWith(it) }) {
                    devices.add(file.absolutePath)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list devices", e)
        }
        Log.d(TAG, "allSerialPort: $devices")
        return devices.sorted()
    }
    /**
     * 获取系统中可用的串口设备列表
     * @param prefix 要查找的串口前缀，如 "ttyUSB"
     */
    fun getAllDevices(prefix: String): List<String> {
        val devices = mutableListOf<String>()
        try {
            for (i in 0 until 20) {
                val path = "/dev/$prefix$i"
                if (java.io.File(path).exists()) {
                    devices.add(path)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list devices", e)
        }
        Log.d(TAG, "allSerialPort: $devices")
        return devices.sorted()
    }
}