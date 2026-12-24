package com.jarvis.agent.service

import com.jarvis.agent.IShellService
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Privileged Shizuku UserService running in a separate process with ADB shell (UID 2000)
 * or root (UID 0) privileges. Instantiated by Shizuku via reflection.
 */
class ShellUserService : IShellService.Stub() {

    override fun destroy() {
        System.exit(0)
    }

    override fun runCommand(command: String?): String {
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) {
            return "ERROR: Empty shell command."
        }

        var process: Process? = null
        return try {
            process = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()

            val outputBuffer = StringBuilder()
            var truncated = false
            val streamReader = Thread {
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        val chunk = CharArray(2048)
                        while (true) {
                            val count = reader.read(chunk)
                            if (count == -1) break
                            synchronized(outputBuffer) {
                                if (outputBuffer.length < MAX_OUTPUT_CHARS) {
                                    val remaining = MAX_OUTPUT_CHARS - outputBuffer.length
                                    outputBuffer.append(chunk, 0, minOf(count, remaining))
                                    if (count > remaining) truncated = true
                                } else {
                                    truncated = true
                                }
                            }
                        }
                    }
                } catch (_: IOException) {
                    // Process output stream closed during termination.
                }
            }.apply {
                isDaemon = true
                start()
            }

            val completed = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                streamReader.join(500L)
                return "ERROR: Shell command timed out after ${COMMAND_TIMEOUT_SECONDS}s."
            }

            streamReader.join(1_000L)
            val exitCode = process.exitValue()
            val text = synchronized(outputBuffer) {
                buildString {
                    append(outputBuffer.toString().trim())
                    if (truncated) append("\n…[output truncated]")
                }
            }

            if (exitCode == 0) {
                text.ifEmpty { "OK (exit code 0)" }
            } else {
                val body = text.ifEmpty { "No output" }
                "ERROR [exit $exitCode]: $body"
            }
        } catch (t: Throwable) {
            process?.destroyForcibly()
            "ERROR: ${t.javaClass.simpleName}: ${t.message ?: "Command execution failed."}"
        }
    }

    companion object {
        private const val COMMAND_TIMEOUT_SECONDS = 15L
        private const val MAX_OUTPUT_CHARS = 16_384
    }
}
