#include <jni.h>
#include <string>
#include <fcntl.h>
#include <termios.h>
#include <unistd.h>
#include <sys/select.h>
#include <android/log.h>

#define TAG "SerialPortJNI"
#define LOGE(path, fmt, ...) __android_log_print(ANDROID_LOG_ERROR, TAG, "[%s] " fmt, path, ##__VA_ARGS__)
#define LOGD(path, fmt, ...) __android_log_print(ANDROID_LOG_DEBUG, TAG, "[%s] " fmt, path, ##__VA_ARGS__)

// --- 全局 FieldID 缓存，提升反射性能 ---
jfieldID g_fdFieldID = nullptr;
jfieldID g_configFieldID = nullptr;
jfieldID g_pathFieldID = nullptr;

extern "C" jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return -1;
    }

    // 1. 缓存 FileDescriptor 的 fd 字段 (处理 Android 版本兼容性)
    auto fdClass = env->FindClass("java/io/FileDescriptor");
    g_fdFieldID = env->GetFieldID(fdClass, "descriptor", "I");
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        g_fdFieldID = env->GetFieldID(fdClass, "fd", "I");
    }

    // 2. 缓存 SerialPortManager 及其配置类的字段，用于 closeDevice 日志打印
    auto managerClass = env->FindClass("dev/lwh/serialportlib/SerialPortManager");
    if (managerClass) {
        g_configFieldID = env->GetFieldID(managerClass, "config", "Ldev/lwh/serialportlib/SerialPortConfig;");
    }

    auto configClass = env->FindClass("dev/lwh/serialportlib/SerialPortConfig");
    if (configClass) {
        g_pathFieldID = env->GetFieldID(configClass, "path", "Ljava/lang/String;");
    }

    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_lwh_serialportlib_SerialPortManager_readNative(JNIEnv *env, jobject thiz,
                                                        jobject fileDescriptor,
                                                        jbyteArray buffer) {
    int fd = env->GetIntField(fileDescriptor, g_fdFieldID);
    jsize len = env->GetArrayLength(buffer);

    // 使用 PrimitiveArrayCritical 获取原始指针，避免 JVM 内部数据拷贝，显著提升读取性能
    // 注意：在 Release 之前，当前线程不能调用任何其他 JNI 函数
    auto* buf = static_cast<jbyte*>(env->GetPrimitiveArrayCritical(buffer, nullptr));
    if (!buf) return -1;

    // 执行系统级读取
    int bytesRead = read(fd, buf, len);

    // 必须配对释放。0 表示将 C 缓冲区数据同步回 Java 数组并释放指针
    env->ReleasePrimitiveArrayCritical(buffer, buf, 0);

    return static_cast<jint>(bytesRead);
}

extern "C" JNIEXPORT jobject JNICALL
Java_dev_lwh_serialportlib_SerialPortManager_openDevice(JNIEnv *env, jobject thiz,
                                                        jstring path,
                                                        jint baudrate,
                                                        jint dataBits,
                                                        jint parity,
                                                        jint stopBits) {
    speed_t speed;

    // 1. 波特率映射转换 (参考 Linux 手册补充常用高速率)
    switch (baudrate) {
        case 1200:   speed = B1200;   break;
        case 2400:   speed = B2400;   break;
        case 4800:   speed = B4800;   break;
        case 9600:   speed = B9600;   break;
        case 19200:  speed = B19200;  break;
        case 38400:  speed = B38400;  break;
        case 57600:  speed = B57600;  break;
        case 115200: speed = B115200; break;
        case 230400: speed = B230400; break;
        case 460800: speed = B460800; break;
        case 500000: speed = B500000; break;
        case 576000: speed = B576000; break;
        case 921600: speed = B921600; break;
        case 1000000: speed = B1000000; break;
        case 1152000: speed = B1152000; break;
#ifdef B1500000
        case 1500000: speed = B1500000; break;
#endif
#ifdef B2000000
        case 2000000: speed = B2000000; break;
#endif
#ifdef B3000000
        case 3000000: speed = B3000000; break;
#endif
#ifdef B4000000
        case 4000000: speed = B4000000; break;
#endif
        default:     speed = B115200; break;
    }

    // 2. 打开设备
    auto* path_utf = env->GetStringUTFChars(path, nullptr);
    int fd = open(path_utf, O_RDWR | O_NOCTTY);

    if (fd == -1) {
        LOGE(path_utf, "Cannot open port. Check permissions.");
        env->ReleaseStringUTFChars(path, path_utf); // 报错后及时释放
        return nullptr;
    }

    // 3. 配置串口
    struct termios cfg{};
    if (tcgetattr(fd, &cfg)) {
        LOGE(path_utf, "tcgetattr failed");
        close(fd);
        env->ReleaseStringUTFChars(path, path_utf);
        return nullptr;
    }

    // 设置为原始模式 (Raw Mode)
    cfmakeraw(&cfg);
    cfg.c_cc[VMIN] = 1;  // 至少读取 1 字节
    cfg.c_cc[VTIME] = 1; // 0.1秒超时
    cfsetispeed(&cfg, speed);
    cfsetospeed(&cfg, speed);

    // 配置数据位
    cfg.c_cflag &= ~CSIZE;
    switch (dataBits) {
        case 5: cfg.c_cflag |= CS5; break;
        case 6: cfg.c_cflag |= CS6; break;
        case 7: cfg.c_cflag |= CS7; break;
        //case 8: cfg.c_cflag |= CS8; break;
        default: cfg.c_cflag |= CS8; break;
    }

    // 配置校验位
    switch (parity) {
        case 0: // None
            cfg.c_cflag &= ~PARENB;
            cfg.c_iflag &= ~INPCK;
            break;
        case 1: // Odd
            cfg.c_cflag |= (PARENB | PARODD);
            cfg.c_iflag |= INPCK;
            break;
        case 2: // Even
            cfg.c_cflag |= PARENB;
            cfg.c_cflag &= ~PARODD;
            cfg.c_iflag |= INPCK;
            break;
        default:
            cfg.c_cflag &= ~PARENB;
            cfg.c_cflag &= ~PARODD;
            cfg.c_iflag &= ~INPCK;
            break;
    }

    // 配置停止位
    if (stopBits == 1) {
        cfg.c_cflag &= ~CSTOPB;
    } else {
        cfg.c_cflag |= CSTOPB;
    }

    if (tcsetattr(fd, TCSANOW, &cfg)) {
        LOGE(path_utf, "tcsetattr failed");
        close(fd);
        env->ReleaseStringUTFChars(path, path_utf);
        return nullptr;
    }

    tcflush(fd, TCIOFLUSH);
    LOGD(path_utf, "Configured successfully, fd: %d", fd);

    // 配置完成后，释放 path 字符串
    env->ReleaseStringUTFChars(path, path_utf);

    // 4. 构造 Java FileDescriptor 对象并返回
    auto fdClass = env->FindClass("java/io/FileDescriptor");
    auto fdInit = env->GetMethodID(fdClass, "<init>", "()V");
    auto fileDescriptor = env->NewObject(fdClass, fdInit);
    env->SetIntField(fileDescriptor, g_fdFieldID, fd);

    return fileDescriptor;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_lwh_serialportlib_SerialPortManager_closeDevice(JNIEnv *env, jobject thiz) {
    // 利用缓存的 FieldID 打印关闭日志
    auto configObj = env->GetObjectField(thiz, g_configFieldID);
    if (configObj) {
        auto pathStr = static_cast<jstring>(env->GetObjectField(configObj, g_pathFieldID));
        if (pathStr) {
            auto* path_utf = env->GetStringUTFChars(pathStr, nullptr);
            LOGD(path_utf, "closeDevice called");
            env->ReleaseStringUTFChars(pathStr, path_utf);
        }
    }
    // 底层 fd 关闭建议在 Java 层通过关闭流来实现，以符合 Android 生命周期管理
}