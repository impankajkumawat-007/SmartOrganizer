package com.smartorganizer.agent.bridge

import com.smartorganizer.agent.runtime.MissingInboxFolderException
import com.smartorganizer.agent.runtime.ModelNotReadyException
import com.smartorganizer.agent.runtime.OrganizerRuntime
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

class OrganizerBridgeServer(
    private val runtime: OrganizerRuntime,
    private val config: HttpBridgeConfig,
) {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "organizer-bridge").apply { isDaemon = true }
    }
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    val listeningOn: String
        get() = "${config.bindHost}:${config.port}"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(config.bindHost, config.port))
        } catch (error: Exception) {
            running.set(false)
            runCatching { socket.close() }
            throw error
        }
        serverSocket = socket
        acceptThread = Thread(
            {
                while (running.get() && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: SocketException) {
                        break
                    } catch (_: Exception) {
                        if (!running.get()) break
                        continue
                    }
                    executor.execute { handleClient(client) }
                }
            },
            "organizer-bridge-accept",
        ).apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
        executor.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 0
            val output = client.getOutputStream()
            val request = try {
                parseRequest(BufferedInputStream(client.getInputStream()))
            } catch (error: Exception) {
                writeJson(output, 400, errorJson(error.message ?: "Malformed request."))
                return
            }
            val response = try {
                dispatch(request)
            } catch (error: CancellationException) {
                throw error
            } catch (error: MissingInboxFolderException) {
                BridgeResponse(409, errorJson(error.message ?: "No inbox folder is selected."))
            } catch (error: ModelNotReadyException) {
                BridgeResponse(503, errorJson(error.message ?: "The on-device model is not ready."))
            } catch (error: Exception) {
                BridgeResponse(500, errorJson(error.message ?: "Smart Organizer could not complete that request."))
            }
            writeJson(output, response.status, response.body)
        }
    }

    private fun dispatch(request: BridgeRequest): BridgeResponse {
        val path = request.path.trimEnd('/').ifBlank { "/" }
        if (path == "/v1/health" && request.method == "GET") {
            return BridgeResponse(200, healthJson(listeningOn))
        }
        if (!authorized(request)) {
            return BridgeResponse(401, errorJson("Unauthorized. Send Authorization: Bearer <token>."))
        }
        return runBlocking {
            when {
                request.method == "GET" && path == "/v1/inbox/status" ->
                    BridgeResponse(200, runtime.getInboxStatus().toJson().toString())
                request.method == "GET" && path == "/v1/inbox/scan" ->
                    BridgeResponse(200, runtime.scanSelectedInbox().toJson().toString())
                request.method == "POST" && path == "/v1/inbox/organize" -> {
                    val maxFiles = request.maxFiles()
                    BridgeResponse(200, runtime.organizeSelectedInbox(maxFiles).toJson().toString())
                }
                request.method == "POST" && path == "/v1/watch/start" -> {
                    runtime.startWatchingOrThrow()
                    BridgeResponse(200, runtime.getInboxStatus().toJson().toString())
                }
                request.method == "POST" && path == "/v1/watch/stop" -> {
                    runtime.stopWatching()
                    BridgeResponse(200, runtime.getInboxStatus().toJson().toString())
                }
                else -> BridgeResponse(404, errorJson("Unknown path $path"))
            }
        }
    }

    private fun authorized(request: BridgeRequest): Boolean {
        val header = request.headers["authorization"] ?: return false
        val prefix = "Bearer "
        if (!header.startsWith(prefix, ignoreCase = true)) return false
        return header.substring(prefix.length).trim() == config.token
    }

    private fun BridgeRequest.maxFiles(): Int {
        query["maxFiles"]?.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        if (body.isBlank()) return 0
        return runCatching { JSONObject(body).optInt("maxFiles", 0) }.getOrDefault(0).coerceAtLeast(0)
    }

    private companion object {
        const val MAX_BODY_BYTES = 16 * 1024

        fun parseRequest(input: BufferedInputStream): BridgeRequest {
            val requestLine = readLine(input) ?: error("Empty request.")
            val parts = requestLine.split(" ")
            if (parts.size < 2) error("Invalid request line.")
            val method = parts[0].uppercase()
            val uri = parts[1]
            val path = uri.substringBefore('?')
            val query = parseQuery(uri.substringAfter('?', ""))
            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length < 0 || length > MAX_BODY_BYTES) error("Request body is too large.")
            val body = if (length == 0) {
                ""
            } else {
                val bytes = ByteArray(length)
                var offset = 0
                while (offset < length) {
                    val read = input.read(bytes, offset, length - offset)
                    if (read < 0) break
                    offset += read
                }
                String(bytes, 0, offset, Charsets.UTF_8)
            }
            return BridgeRequest(method, path, query, headers, body)
        }

        fun parseQuery(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            return raw.split("&").mapNotNull { pair ->
                if (pair.isBlank()) return@mapNotNull null
                val key = pair.substringBefore('=')
                val value = pair.substringAfter('=', "")
                decode(key) to decode(value)
            }.toMap()
        }

        fun decode(value: String): String =
            URLDecoder.decode(value.replace("+", "%20"), Charsets.UTF_8.name())

        fun readLine(input: BufferedInputStream): String? {
            val buffer = StringBuilder()
            while (true) {
                val next = input.read()
                if (next < 0) {
                    return if (buffer.isEmpty()) null else buffer.toString()
                }
                when (next) {
                    '\n'.code -> return buffer.toString()
                    '\r'.code -> Unit
                    else -> buffer.append(next.toChar())
                }
            }
        }

        fun writeJson(output: OutputStream, status: Int, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val reason = when (status) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                404 -> "Not Found"
                409 -> "Conflict"
                503 -> "Service Unavailable"
                else -> "Error"
            }
            val header = buildString {
                append("HTTP/1.1 $status $reason\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ${bytes.size}\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }
            output.write(header.toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }
    }
}

private data class BridgeRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: String,
)

private data class BridgeResponse(
    val status: Int,
    val body: String,
)
