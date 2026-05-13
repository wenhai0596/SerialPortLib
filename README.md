# SerialPortLib

串口读取包。


**[DEMO APK](https://github.com/wenhai0596/SerialPortLib/releases)**

**[AAR](https://github.com/wenhai0596/SerialPortLib/releases)**


# 使用方法 How it works

参考 SerialViewModel.kt

## 基础使用方法 

**kotlin**

```kotlin
    sealed class SerialEvent {
        data class DataReceived(val data: ByteArray) : SerialEvent()  //串口数据
        data class Error(val message: String) : SerialEvent() // 串口错误
        object Connected : SerialEvent()        //串口已连接
        object Disconnected : SerialEvent()     //串口已断开
    }
    data class SerialPortConfig(
        val path: String,                      //串口号
        val baudRate: Int,                     //波特率
        val dataBits: Int = 8,                 //数据位
        val parity: Int = 0,                   //检验位
        val stopBits: Int = 1,                 // 停止位
        val frameTimeout: Long = 50,           //帧超时时间 (ms)
        val autoReconnect: Boolean = true,     //自动重连开关
        val readBufferSize: Int = 1024,        //读取缓冲区大小。
        val frameHeader: List<Byte>? = null,    //帧头特征
        val filterDuplicates: Boolean = false, // 去重过滤
        val frameLength: Int? = null           // 定长分帧
    )
    //获取所有串口
    val availablePorts = SerialPortFinder.getAllDevices()
    //串口配置文件
    val config = SerialPortConfig(
        path = "/dev/ttyS9",
        baudRate = 9600,
        frameLength = 16, // 接收数据长度
        filterDuplicates = true, 
        frameHeader = listOf(0x01.toByte(), 0x02.toByte()),//数据头
    )
    //传入配置
    val serialManager = SerialPortManager(config) 
    //监听串口事件 (两种方式)
    //方式 A：使用 Flow (适合 MVVM 架构)
    lifecycleScope.launch {
        serialManager.events.collect { event ->
            when (event) {
                is SerialEvent.Connected -> {
                    Log.d("Serial", "串口已连接")
                }
                is SerialEvent.DataReceived -> {
                    val data = event.data // 这里是 ByteArray
                    Log.d("Serial", "收到数据: ${data.joinToString(",")}")
                }
                is SerialEvent.Error -> {
                    Log.e("Serial", "发生错误: ${event.message}")
                }
                is SerialEvent.Disconnected -> {
                    Log.d("Serial", "连接断开")
                }
            }
        }
    }
    //方式 B：使用 Callback 
    serialManager.callback = { event ->
        if (event is SerialEvent.DataReceived) {
            // 这里处理数据
        }
    }
    serialManager?.connect()

    //发送文字
    serialManager.sendData("你好".toByteArray(Charset.forName("GB18030")))
    val command = byteArrayOf(0x01, 0x03, 0x00, 0x00, 0x00, 0x01, 0x84, 0x0A)
    serialManager.sendData(command)
    //发送16进制字符
    serialManager.sendHex("AA 55 01 02 03 FF")
    serialManager.sendHex("55AA010203")
    //关闭连接
    serialManager.disconnect()
    //不再使用时销毁
    override fun onCleared() {
        super.onCleared()
        serialManager.destroy()
    }
    // OR
    override fun onDestroy() {
        super.onDestroy()
        serialManager.onDestroy()
    }
```

