package com.aicouncil.app.ui.dashboard

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Loopback-only HTTP control surface. It queues commands, never fabricates AI results. */
class AgentOSLocalServer(
    context: Context,
    private val onStateChanged: (String) -> Unit = {}
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val active = AtomicBoolean(false)
    private val clients: ExecutorService = Executors.newCachedThreadPool()
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var lastError: String = ""

    val isRunning: Boolean get() = active.get()
    val port: Int get() = AgentOSWorkspaceStore.getServerPort(appContext)
    val error: String get() = lastError

    @Synchronized fun start(): Boolean {
        if (active.get()) return true
        return try {
            val socket = ServerSocket(port, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            active.set(true)
            lastError = ""
            AgentOSWorkspaceStore.setServerInitialized(appContext, true)
            AgentOSWorkspaceStore.getOrCreateServerToken(appContext)
            acceptThread = Thread({ acceptLoop(socket) }, "AgentOS-HTTP-$port").apply {
                isDaemon = true
                start()
            }
            AgentOSWorkspaceStore.appendConsole(appContext, "SERVER", "HTTP control server listening on 127.0.0.1:$port")
            onStateChanged("Сервер запущен · 127.0.0.1:$port")
            true
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            active.set(false)
            onStateChanged("Ошибка запуска: $lastError")
            false
        }
    }

    @Synchronized fun stop() {
        active.set(false)
        try { serverSocket?.close() } catch (_: Exception) { }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        AgentOSWorkspaceStore.appendConsole(appContext, "SERVER", "HTTP control server stopped")
        onStateChanged("Сервер остановлен")
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (active.get()) {
            try {
                val client = socket.accept()
                clients.execute { handle(client) }
            } catch (_: Exception) {
                if (active.get()) {
                    lastError = "Ошибка приёма HTTP-подключения"
                    AgentOSWorkspaceStore.appendConsole(appContext, "WARN", lastError)
                }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 6000
                val input = BufferedInputStream(client.getInputStream())
                val output = BufferedOutputStream(client.getOutputStream())
                val requestLine = readLine(input, 8192) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    respond(output, 400, jsonError("Invalid request line"))
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')
                val headers = mutableMapOf<String, String>()
                var headerBytes = 0
                while (true) {
                    val line = readLine(input, 8192) ?: break
                    headerBytes += line.length
                    if (headerBytes > 32768) {
                        respond(output, 431, jsonError("Headers too large"))
                        return
                    }
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator > 0) headers[line.substring(0, separator).trim().lowercase()] =
                        line.substring(separator + 1).trim()
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length < 0 || length > MAX_BODY_BYTES) {
                    respond(output, 413, jsonError("Request body limit is 256 KiB"))
                    return
                }
                if (headers["transfer-encoding"]?.contains("chunked", true) == true) {
                    respond(output, 411, jsonError("Content-Length is required"))
                    return
                }
                val bodyBytes = ByteArray(length)
                var offset = 0
                while (offset < length) {
                    val read = input.read(bodyBytes, offset, length - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset != length) {
                    respond(output, 400, jsonError("Incomplete request body"))
                    return
                }
                val body = String(bodyBytes, StandardCharsets.UTF_8)
                val (status, result) = route(method, path, headers, body)
                respond(output, status, result)
            } catch (e: Exception) {
                try {
                    val out = BufferedOutputStream(client.getOutputStream())
                    respond(out, 500, jsonError(e.message ?: "Internal error"))
                } catch (_: Exception) { }
            }
        }
    }

    private fun route(method: String, path: String, headers: Map<String, String>, body: String): Pair<Int, String> {
        if (method == "OPTIONS") return 204 to ""
        if (method == "GET" && path == "/health") {
            return 200 to JSONObject().put("ok", true).put("service", "AI Council AgentOS")
                .put("status", "healthy").put("auth", "bearer").toString()
        }
        if (!AgentOSBearerAuth.isAuthorized(headers["authorization"], AgentOSWorkspaceStore.getOrCreateServerToken(appContext))) {
            AgentOSWorkspaceStore.appendConsole(appContext, "WARN", "401 Unauthorized on $method $path")
            return 401 to jsonError("Unauthorized: Bearer token required")
        }
        if (method == "GET" && path == "/v1/status") return 200 to AgentOSWorkspaceStore.statusJson(appContext)
        if (method == "GET" && path == "/v1/tasks") return 200 to AgentOSWorkspaceStore.taskJson(appContext)
        if (method == "GET" && path == "/v1/agents") {
            val agents = org.json.JSONArray()
            AgentOSWorkspaceStore.getProfiles(appContext).forEach { p ->
                agents.put(JSONObject().put("id", p.id).put("name", p.name).put("enabled", p.enabled)
                    .put("modelOverride", p.modelOverride).put("temperature", p.temperature.toDouble()))
            }
            return 200 to agents.toString()
        }
        if (method == "POST" && path in setOf("/v1/tasks", "/v1/pipeline/run", "/v1/agents/ask")) {
            val input = try { JSONObject(body) } catch (_: Exception) {
                return 400 to jsonError("Body must be a JSON object")
            }
            val prompt = input.optString("prompt", input.optString("task", "")).trim()
            if (prompt.isEmpty()) return 422 to jsonError("Field 'prompt' is required")
            val agentRoute = path == "/v1/agents/ask"
            val agentId = input.optString("scopedAgent", input.optString("agentId", "general"))
                .takeIf { AgentOSWorkspaceStore.getProfile(appContext, it) != null } ?: "general"
            val id = AgentOSWorkspaceStore.addTask(appContext, input.optString("title", prompt.take(70)),
                prompt, agentId, input.optString("priority", "Normal"), input.optInt("mode", 3))
            val response = JSONObject().put("accepted", true).put("task_id", id).put("status", "queued")
                .put("execution", "manual_launch_from_AgentOS_queue")
                .put("route", if (agentRoute) "agent" else "council")
            AgentOSWorkspaceStore.appendConsole(appContext, "INFO", "HTTP $path queued $id")
            return 202 to response.toString()
        }
        if (method == "DELETE" && path.startsWith("/v1/tasks/")) {
            val id = path.substringAfterLast('/').take(80)
            if (AgentOSWorkspaceStore.getTask(appContext, id) == null) return 404 to jsonError("Task not found")
            AgentOSWorkspaceStore.deleteTask(appContext, id)
            return 200 to JSONObject().put("deleted", true).put("task_id", id).toString()
        }
        return 404 to jsonError("Route not found")
    }

    private fun respond(out: BufferedOutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"; 202 -> "Accepted"; 204 -> "No Content"; 400 -> "Bad Request"
            401 -> "Unauthorized"; 404 -> "Not Found"; 411 -> "Length Required"; 413 -> "Payload Too Large"
            422 -> "Unprocessable Entity"; 431 -> "Request Header Fields Too Large"
            else -> "Internal Server Error"
        }
        val head = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Content-Type, Authorization\r\n\r\n"
        out.write(head.toByteArray(StandardCharsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }

    private fun readLine(input: BufferedInputStream, max: Int): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() <= max) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else bytes.toString("UTF-8")
            if (value == 10) break
            if (value != 13) bytes.write(value)
        }
        if (bytes.size() > max) throw IllegalArgumentException("HTTP line too long")
        return bytes.toString("UTF-8")
    }

    private fun jsonError(message: String) = JSONObject().put("ok", false).put("error", message.take(300)).toString()
    override fun close() { stop(); clients.shutdownNow() }

    companion object { private const val MAX_BODY_BYTES = 256 * 1024 }
}
