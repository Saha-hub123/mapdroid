package org.mapdroid

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class PmTilesHttpServer(private val reader: PmTilesReader) {
    companion object {
        private const val TAG = "PmTilesHttpServer"
    }

    private var socket: ServerSocket? = null
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    @Volatile
    private var running = false

    val port: Int
        get() = socket?.localPort ?: throw IllegalStateException("Server is not started")

    fun start() {
        socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        running = true
        executor.execute {
            while (running) {
                try {
                    val client = socket?.accept() ?: break
                    executor.execute { serve(client) }
                } catch (_: Exception) {
                    if (running) continue
                    break
                }
            }
        }
    }

    fun stop() {
        running = false
        socket?.close()
        executor.shutdownNow()
    }

    private fun serve(client: Socket) {
        client.use { connection ->
            val input = BufferedReader(InputStreamReader(connection.getInputStream()))
            val requestLine = input.readLine() ?: return
            val path = requestLine.split(" ").getOrNull(1) ?: ""
            val parts = path.trim('/').split('/')

            var tileData: ByteArray? = null
            var tileReadError: Exception? = null
            if (parts.size == 4 && parts[0] == "tiles") {
                val z = parts[1].toIntOrNull()
                val x = parts[2].toIntOrNull()
                val y = parts[3].removeSuffix(".pbf").toIntOrNull()
                if (z != null && x != null && y != null) {
                    try {
                        tileData = reader.getTile(z, x, y)
                    } catch (exception: Exception) {
                        tileReadError = exception
                        Log.e(TAG, "Failed to read tile $z/$x/$y", exception)
                    }
                }
            }

            val output = connection.getOutputStream()
            if (tileReadError != null) {
                val response = "HTTP/1.1 500 Internal Server Error\r\nConnection: close\r\n\r\n".toByteArray()
                output.write(response)
            } else if (tileData == null) {
                val response = "HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray()
                output.write(response)
            } else {
                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: application/vnd.mapbox-vector-tile\r\n")
                    append("Content-Length: ${tileData.size}\r\n")
                    append("Cache-Control: public, max-age=86400\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray()
                output.write(headers)
                output.write(tileData)
            }
            output.flush()
        }
    }
}
