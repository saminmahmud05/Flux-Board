#include <jni.h>
#include <string>
#include "avro_engine.hpp"

static kb::AvroEngine gAvroEngine;

extern "C" JNIEXPORT jstring JNICALL
Java_com_saminmahmud_fluxboard_NativeEngine_processAvro(
        JNIEnv* env,
        jobject /* this */,
        jstring input) {
    if (input == nullptr) {
        return env->NewStringUTF("");
    }
    const char* raw = env->GetStringUTFChars(input, nullptr);
    std::string text(raw ? raw : "");
    env->ReleaseStringUTFChars(input, raw);

    std::string converted = gAvroEngine.transliterate(text);
    return env->NewStringUTF(converted.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_saminmahmud_fluxboard_NativeEngine_getEngineVersion(
        JNIEnv* env,
        jobject /* this */) {
    return env->NewStringUTF("Flux Board C++17 Engine");
}
