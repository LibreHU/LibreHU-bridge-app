package org.librehu.bridge.data

import java.util.concurrent.TimeUnit

/**
 * Root commands on the phone, for every `su`: Magisk, KernelSU, APatch and SuperSU take `su -c COMMAND`; the old one of
 * AOSP is `su [UID [COMMAND...]]`, reads `-c` as a user and stops with "invalid uid/gid": it gets `su 0 sh -c COMMAND`.
 */
object Su {
    private const val REFUSAL = "invalid uid/gid"

    /** Exit code 0 and the output, or an error; the time limit holds even when `su` waits for the person for ever. */
    fun run(
        command: String,
        timeoutS: Long,
    ): Result<String> {
        val first = exec(listOf("su", "-c", command), timeoutS)
        val refused = first.exceptionOrNull()?.message?.contains(REFUSAL, ignoreCase = true) == true
        return if (refused) exec(listOf("su", "0", "sh", "-c", command), timeoutS) else first
    }

    private fun exec(
        argv: List<String>,
        timeoutS: Long,
    ): Result<String> =
        runCatching {
            val p = ProcessBuilder(argv).redirectErrorStream(true).start()
            p.outputStream.close()
            val out = StringBuffer()
            // Read aside: reading here would wait for the end of the program, whatever the limit.
            val reader =
                Thread { runCatching { p.inputStream.bufferedReader().forEachLine { out.append(it).append('\n') } } }.apply {
                    isDaemon = true
                    start()
                }
            if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) {
                p.destroy()
                error("no answer from su")
            }
            reader.join(1_000)
            if (p.exitValue() != 0) error(out.toString().trim().ifEmpty { "su: ${p.exitValue()}" })
            out.toString()
        }
}
