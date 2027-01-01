package com.chessvision

import android.content.Context

class Engine(context: Context) {
    private val path = context.applicationInfo.nativeLibraryDir + "/libstockfish.so"
    private var process: Process? = null

    private fun send(p: Process, cmd: String) {
        p.outputStream.write("$cmd\n".toByteArray())
        p.outputStream.flush()
    }

    /** Blocking: call from Dispatchers.IO. */
    @Synchronized
    fun analyze(fen: String, depth: Int = 15): String = try {
        val p = process?.takeIf { it.isAlive }
            ?: ProcessBuilder(path).redirectErrorStream(true).start().also { process = it }
        send(p, "position fen $fen")
        send(p, "go depth $depth")
        val out = p.inputStream.bufferedReader()
        val sign = if (fen.split(" ")[1] == "w") 1 else -1
        var score = "?"
        var result: String? = null
        while (result == null) {
            val t = (out.readLine() ?: error("engine stopped")).split(" ")
            val i = t.indexOf("score")
            if (i >= 0) {
                val v = t[i + 2].toInt() * sign
                score = if (t[i + 1] == "mate") "Mate $v" else "%+.1f".format(v / 100.0)
            }
            if (t[0] == "bestmove") result = "Best: ${t[1]}   Eval: $score"
        }
        result
    } catch (e: Exception) {
        close()
        "Engine error: ${e.message}"
    }

    fun close() { process?.destroy(); process = null }
}
