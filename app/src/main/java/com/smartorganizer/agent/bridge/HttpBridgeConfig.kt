package com.smartorganizer.agent.bridge

data class HttpBridgeConfig(
    val enabled: Boolean,
    val allowLan: Boolean,
    val token: String,
    val port: Int = DEFAULT_PORT,
) {
    val bindHost: String = if (allowLan) "0.0.0.0" else LOOPBACK_HOST

    companion object {
        const val DEFAULT_PORT = 8787
        const val LOOPBACK_HOST = "127.0.0.1"
    }
}
