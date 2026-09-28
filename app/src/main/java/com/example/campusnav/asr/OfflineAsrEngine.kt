package com.example.campusnav.asr

interface OfflineAsrEngine {
    fun init()
    fun start()
    fun stop()
    fun release()
}
