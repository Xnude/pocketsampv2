package com.pocketsamp.data.repository

import android.content.Context
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Hasil baca header ELF. */
data class ElfInfo(
    val name: String,
    val size: Long,
    val error: String? = null,
    val bits: Int = 0,
    val machine: String = "?",
    val type: String = "?",
    val hasPtPhdr: Boolean = false,
    val interp: String? = null
) {
    fun summary(): String =
        if (error != null) "[ELF] $name: size=${size}B  ERROR: $error"
        else "[ELF] $name: size=${size}B  ELF$bits $machine $type  PT_PHDR=$hasPtPhdr  interp=${interp ?: "-"}"
}

object ElfInspector {
    fun inspect(name: String, f: File): ElfInfo {
        if (!f.exists()) return ElfInfo(name, 0, "file tidak ada: ${f.path}")
        val size = f.length()
        if (size < 52) return ElfInfo(name, size, "terlalu kecil, kemungkinan corrupt/terpotong")
        try {
            RandomAccessFile(f, "r").use { raf ->
                val h = ByteArray(64)
                raf.readFully(h, 0, 52)
                if (h[0] != 0x7F.toByte() || h[1] != 'E'.code.toByte() ||
                    h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte()
                ) {
                    val head = h.take(8).joinToString(" ") { "%02x".format(it) }
                    return ElfInfo(name, size, "BUKAN ELF (8 byte awal: $head)")
                }
                val is64 = h[4].toInt() == 2
                if (is64) raf.readFully(h, 52, 12)
                val order = if (h[5].toInt() == 1) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
                val bb = ByteBuffer.wrap(h).order(order)

                val type = bb.getShort(16).toInt() and 0xffff
                val machine = bb.getShort(18).toInt() and 0xffff
                val phoff = if (is64) bb.getLong(32) else bb.getInt(28).toLong() and 0xffffffffL
                val phentsize = bb.getShort(if (is64) 54 else 42).toInt() and 0xffff
                val phnum = bb.getShort(if (is64) 56 else 44).toInt() and 0xffff

                var hasPhdr = false
                var interp: String? = null
                val ph = ByteArray(phentsize)
                for (i in 0 until phnum) {
                    raf.seek(phoff + i.toLong() * phentsize)
                    raf.readFully(ph)
                    val pb = ByteBuffer.wrap(ph).order(order)
                    when (pb.getInt(0)) {
                        6 -> hasPhdr = true // PT_PHDR
                        3 -> {              // PT_INTERP
                            val off = if (is64) pb.getLong(8) else pb.getInt(4).toLong() and 0xffffffffL
                            val sz = if (is64) pb.getLong(32) else pb.getInt(16).toLong() and 0xffffffffL
                            if (sz in 1..512) {
                                val b = ByteArray(sz.toInt())
                                raf.seek(off); raf.readFully(b)
                                interp = String(b).trimEnd('\u0000')
                            }
                        }
                    }
                }
                return ElfInfo(
                    name, size, null, if (is64) 64 else 32,
                    when (machine) { 3 -> "x86"; 40 -> "ARM"; 62 -> "x86_64"; 183 -> "AArch64"; else -> "machine=$machine" },
                    when (type) { 2 -> "EXEC"; 3 -> "DYN"; else -> "type=$type" },
                    hasPhdr, interp
                )
            }
        } catch (e: java.io.EOFException) {
            return ElfInfo(name, size, "header terpotong (EOF), file corrupt")
        } catch (e: Exception) {
            return ElfInfo(name, size, "${e.javaClass.simpleName}: ${e.message}")
        }
    }
}

object Diagnostics {

    /** Jalankan satu perintah, tangkap output + exit code, dengan timeout. */
    fun probe(
        label: String,
        cmd: List<String>,
        env: Map<String, String> = emptyMap(),
        dir: File? = null,
        timeoutSec: Long = 8,
        log: (String) -> Unit
    ): Int? {
        log("[Probe:$label] ${cmd.joinToString(" ")}")
        return try {
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment().putAll(env)
            if (dir != null) pb.directory(dir)
            val p = pb.start()
            val out = StringBuilder()
            val reader = Thread {
                try {
                    p.inputStream.bufferedReader().useLines { seq ->
                        seq.take(40).forEach { out.appendLine(it) }
                    }
                } catch (_: Exception) {}
            }.also { it.start() }
            val done = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!done) { p.destroyForcibly(); log("[Probe:$label] TIMEOUT ${timeoutSec}s") }
            reader.join(500)
            val code = if (done) p.exitValue() else null
            val sig = if (code != null && code > 128) " (sinyal ${code - 128})" else ""
            log("[Probe:$label] exit=$code$sig\n${out.toString().trim()}")
            code
        } catch (e: Exception) {
            log("[Probe:$label] GAGAL start: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    /** Port terbuka? */
    fun portOpen(port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1500); true }
    } catch (_: Exception) { false }

    /** Cek phpMyAdmin lewat HTTP. */
    fun probeHttp(port: Int = 8080, path: String = "/phpmyadmin/", log: (String) -> Unit) {
        log("[Web] port $port terbuka=${portOpen(port)}")
        try {
            val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
            c.connectTimeout = 2000; c.readTimeout = 4000; c.instanceFollowRedirects = false
            log("[Web] GET $path -> HTTP ${c.responseCode}, Server=${c.getHeaderField("Server")}")
            val body = (if (c.responseCode < 400) c.inputStream else c.errorStream)
                ?.bufferedReader()?.readText()?.take(200)
            log("[Web] body: ${body?.replace("\n", " ")}")
        } catch (e: Exception) {
            log("[Web] gagal: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * Diagnosis lengkap. Panggil dari tombol "Diagnosa" atau sebelum startServer().
     * Sesuaikan nama folder box_runner / sysroot_i386 dengan struktur ekstraksi kamu.
     */
    fun runAll(ctx: Context, serverDir: File, log: (String) -> Unit) {
        val files = ctx.filesDir
        log("[Device] SDK=${Build.VERSION.SDK_INT} targetSdk=${ctx.applicationInfo.targetSdkVersion} " +
            "abis=${Build.SUPPORTED_ABIS.joinToString()} 32bit=${Build.SUPPORTED_32_BIT_ABIS.joinToString()}")

        val box = File(files, "box_runner")
        val ld32 = File(box, "glibc_armhf/ld-linux-armhf.so.3")
        val lib32 = File(box, "glibc_armhf")
        val box86 = File(box, "box86")
        val sysroot = File(files, "sysroot_i386") // sesuaikan

        // 1. Header ELF semua file penting
        listOf(
            "samp03svr" to File(serverDir, "samp03svr"),
            "box86" to box86,
            "box64" to File(box, "box64"),
            "ld-linux-armhf" to ld32,
            "ld-linux-aarch64" to File(box, "glibc_arm64/ld-linux-aarch64.so.1")
        ).forEach { (n, f) -> log(ElfInspector.inspect(n, f).summary()) }
        File(serverDir, "plugins").listFiles { f -> f.extension == "so" }
            ?.forEach { log(ElfInspector.inspect("plugin/${it.name}", it).summary()) }

        // 2. Mount penyimpanan bersama (noexec?)
        try {
            File("/proc/mounts").readLines()
                .filter { it.contains("/storage/emulated") || it.contains("/sdcard") }
                .take(3).forEach { log("[Mount] $it") }
        } catch (e: Exception) { log("[Mount] tidak bisa baca: ${e.message}") }

        // 3. Tes eksekusi box86 secara terisolasi.
        //    BIONIC (v1.0.8+): box86 jalan lewat /system/bin/linker.
        //    GLIBC (lama): box86 jalan lewat ld-linux-armhf langsung.
        val bionic = interpOf(box86) == "/system/bin/linker"
        log("[Probe] box86: ${if (bionic) "bionic (NDK)" else "glibc (lama)"}")
        val viaLinker = if (bionic) {
            listOf("/system/bin/linker", box86.path, "--version")
        } else {
            listOf("/system/bin/linker", ld32.path, "--library-path", lib32.path, box86.path, "--version")
        }
        val direct = if (bionic) {
            listOf(box86.path, "--version")
        } else {
            listOf(ld32.path, "--library-path", lib32.path, box86.path, "--version")
        }
        probe("box86-via-linker", viaLinker, log = log)   // cara v1.0.4
        probe("box86-direct", direct, log = log)          // butuh targetSdk 28

        // 4. Uji end-to-end samp03svr (5 detik) kalau box86 lolos
        val env = mapOf(
            // sysroot_i386 di app ini FLAT (libc.so.6, libstdc++.so.6, dll
            // langsung di dalam folder, bukan lib/i386-linux-gnu).
            "BOX86_LD_LIBRARY_PATH" to "${sysroot}:./plugins:.",
            "BOX86_PATH" to "${sysroot}:.",
            "BOX86_DYNAREC" to "0", // v1.0.9: samakan dengan server (interpreter)
            "BOX86_LOG" to "1"
        )
        val sampCmd = if (bionic) {
            listOf("/system/bin/linker", box86.path, File(serverDir, "samp03svr").path)
        } else {
            listOf(ld32.path, "--library-path", lib32.path, box86.path, File(serverDir, "samp03svr").path)
        }
        probe(
            "samp-direct",
            sampCmd,
            env = env, dir = serverDir, timeoutSec = 6, log = log
        )
    }

    /** Baca interpreter ELF (PT_INTERP), mis. "/system/bin/linker" (bionic). */
    private fun interpOf(file: File): String? {
        if (!file.exists() || file.length() < 52) return null
        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val h = ByteArray(64)
                raf.readFully(h, 0, 52)
                if (h[0] != 0x7F.toByte() || h[1] != 'E'.code.toByte() ||
                    h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte()
                ) return null
                val is64 = h[4].toInt() == 2
                if (is64) raf.readFully(h, 52, 12)
                val order = if (h[5].toInt() == 1) java.nio.ByteOrder.LITTLE_ENDIAN
                    else java.nio.ByteOrder.BIG_ENDIAN
                val bb = java.nio.ByteBuffer.wrap(h).order(order)
                val phoff = if (is64) bb.getLong(32)
                    else bb.getInt(28).toLong() and 0xffffffffL
                val phentsize = bb.getShort(if (is64) 54 else 42).toInt() and 0xffff
                val phnum = bb.getShort(if (is64) 56 else 44).toInt() and 0xffff
                val ph = ByteArray(phentsize)
                for (i in 0 until phnum) {
                    raf.seek(phoff + i.toLong() * phentsize)
                    raf.readFully(ph)
                    val pb = java.nio.ByteBuffer.wrap(ph).order(order)
                    if (pb.getInt(0) == 3) { // PT_INTERP
                        val off = if (is64) pb.getLong(8) else pb.getInt(4).toLong() and 0xffffffffL
                        val size = if (is64) pb.getLong(32).toInt() else pb.getInt(16)
                        if (size <= 0 || size > 256) return null
                        val buf = ByteArray(size)
                        raf.seek(off)
                        raf.readFully(buf)
                        return String(buf, Charsets.UTF_8).trimEnd('\u0000')
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
