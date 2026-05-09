package dev.lwh.serialportlib

/**
 * Created by LWH on 2026/4/11.
 * Copyright (c) 2026 FakeCompany. All rights reserved.
 */
sealed class SerialEvent {
    @Suppress("ArrayInDataClass")
    data class DataReceived(val data: ByteArray) : SerialEvent()
    data class Error(val message: String) : SerialEvent()
    object Connected : SerialEvent()
    object Disconnected : SerialEvent()
}