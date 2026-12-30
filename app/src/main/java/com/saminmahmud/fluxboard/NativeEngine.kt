package com.saminmahmud.fluxboard

object NativeEngine {
    init {
        System.loadLibrary("fluxboard_native")
    }

    external fun processAvro(input: String): String
    external fun getEngineVersion(): String
}
