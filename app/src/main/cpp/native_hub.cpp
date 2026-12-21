#include <jni.h>
#include <string>
#include <fstream>
#include <sstream>

extern "C" JNIEXPORT jstring JNICALL
Java_com_abhishek_studyhub_MainActivity_nativeEngineInfo(JNIEnv* env, jobject /* this */) {
    std::string info = "Native C++17 NDK Engine Active";
    return env->NewStringUTF(info.c_str());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_abhishek_studyhub_MainActivity_nativeWriteBackup(JNIEnv* env, jobject /* this */, jstring pathJ, jstring dataJ) {
    const char* path = env->GetStringUTFChars(pathJ, nullptr);
    const char* data = env->GetStringUTFChars(dataJ, nullptr);
    bool ok = false;
    if (path && data) {
        std::ofstream out(path, std::ios::out | std::ios::trunc | std::ios::binary);
        if (out.is_open()) {
            out << data;
            out.close();
            ok = true;
        }
    }
    if (path) env->ReleaseStringUTFChars(pathJ, path);
    if (data) env->ReleaseStringUTFChars(dataJ, data);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_abhishek_studyhub_MainActivity_nativeReadBackup(JNIEnv* env, jobject /* this */, jstring pathJ) {
    const char* path = env->GetStringUTFChars(pathJ, nullptr);
    std::string content;
    if (path) {
        std::ifstream in(path, std::ios::in | std::ios::binary);
        if (in.is_open()) {
            std::ostringstream ss;
            ss << in.rdbuf();
            content = ss.str();
            in.close();
        }
        env->ReleaseStringUTFChars(pathJ, path);
    }
    return env->NewStringUTF(content.c_str());
}
