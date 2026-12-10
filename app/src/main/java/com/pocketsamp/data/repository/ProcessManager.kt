package com.pocketsamp.data.repository

import com.pocketsamp.data.model.InstallProgress
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProcessManager(private val assetHelper: AssetManagerHelper) {

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private var mariadbProcess: Process? = null
    private var lighttpdProcess: Process? = null
    private var sampProcess: Process? = null

    private val _logFlow = MutableSharedFlow<String>(replay = 50)
    val logFlow: SharedFlow<String> = _logFlow.asSharedFlow()

    private val _progressFlow = MutableSharedFlow<InstallProgress>(replay = 1)
    val progressFlow: SharedFlow<InstallProgress> = _progressFlow.asSharedFlow()

    fun emitLog(message: String) {
        scope.launch {
            _logFlow.emit(message)
        }
    }

    fun emitProgress(progress: InstallProgress) {
        scope.launch {
            _progressFlow.emit(progress)
        }
    }

    /** Jalankan instalasi/ekstraksi sambil meneruskan progres ke UI. */
    private fun extractWithProgress() {
        assetHelper.extractAssetsIfNeeded(
            onLog = { emitLog(it) },
            onProgress = { emitProgress(it) }
        )
    }

    /**
     * Pastikan binary bisa dijalankan. Kalau Android menolak mengeksekusi
     * (error=13 Permission denied) padahal file ada, beri pesan yang jelas.
     */
    private fun requireExecutable(bin: File, label: String) {
        if (!bin.exists()) {
            throw IllegalStateException("Binary $label tidak ditemukan di ${bin.absolutePath}")
        }
        val ok = assetHelper.ensureExecutable(bin)
        emitLog("[Izin] $label: mode=${assetHelper.fileModeOctal(bin)} bisa-dieksekusi=$ok")
        if (!ok) {
            throw IllegalStateException(
                "Binary $label tidak bisa dijalankan (Permission denied). " +
                    "File ada di ${bin.absolutePath} tapi Android menolak mengeksekusinya. " +
                    "Coba: Pengaturan > Aplikasi > PocketSAMP > Penyimpanan > Hapus data, " +
                    "lalu buka lagi aplikasinya."
            )
        }
    }

    suspend fun startDatabase(): Result<Unit> {
        return runCatching {
            extractWithProgress()
            assetHelper.generateConfigurations()
            assetHelper.makeExecutables()

            // Start MariaDB Daemon
            val mariadbdBin = File(assetHelper.nativeBinDir, "mariadbd")
            requireExecutable(mariadbdBin, "mariadbd")

            val pbMaria = ProcessBuilder(
                assetHelper.execCommand(
                    mariadbdBin,
                    "--defaults-file=${assetHelper.myCnfFile.absolutePath}"
                )
            )
            pbMaria.environment()["LD_LIBRARY_PATH"] = assetHelper.nativeLibDir.absolutePath
            pbMaria.environment()["TMPDIR"] = assetHelper.mariadbTmpDir.absolutePath
            pbMaria.redirectErrorStream(true)
            val mProc = pbMaria.start()
            mariadbProcess = mProc
            scope.launch {
                BufferedReader(InputStreamReader(mProc.inputStream)).use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        emitLog("[MySQL] $line")
                    }
                }
            }

            // Start Lighttpd
            val lighttpdBin = File(assetHelper.nativeBinDir, "lighttpd")
            requireExecutable(lighttpdBin, "lighttpd")

            // Tes konfigurasi Lighttpd dulu (lighttpd -tt): kalau ada modul
            // yang hilang (mis. mod_fastcgi) atau config salah, errornya
            // kelihatan di sini sebelum Lighttpd dicoba dijalankan.
            try {
                val testPb = ProcessBuilder(
                    assetHelper.execCommand(
                        lighttpdBin,
                        "-tt",
                        "-f",
                        assetHelper.lighttpdConfFile.absolutePath
                    )
                )
                testPb.environment()["LD_LIBRARY_PATH"] = assetHelper.nativeLibDir.absolutePath
                testPb.redirectErrorStream(true)
                val testProc = testPb.start()
                val testOut = testProc.inputStream.bufferedReader().readText().trim()
                val testCode = testProc.waitFor()
                emitLog("[Lighttpd] tes config: exit=$testCode ${if (testOut.isEmpty()) "(tidak ada output)" else testOut}")
            } catch (e: Exception) {
                emitLog("[Lighttpd] tes config gagal dijalankan: ${e.message}")
            }

            val pbLighttpd = ProcessBuilder(
                assetHelper.execCommand(
                    lighttpdBin,
                    "-D",
                    "-f",
                    assetHelper.lighttpdConfFile.absolutePath
                )
            )
            pbLighttpd.environment()["LD_LIBRARY_PATH"] = assetHelper.nativeLibDir.absolutePath
            pbLighttpd.redirectErrorStream(true)
            val lProc = pbLighttpd.start()
            lighttpdProcess = lProc
            scope.launch {
                BufferedReader(InputStreamReader(lProc.inputStream)).use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        emitLog("[Lighttpd] $line")
                    }
                }
                val code = try {
                    lProc.waitFor()
                } catch (_: Exception) {
                    -1
                }
                emitLog("[Lighttpd] proses berhenti, exit=$code")
            }

            emitLog("[Database] MySQL (3306) & phpMyAdmin (8080) aktif.")

            // Diagnosa phpMyAdmin: cek apakah Lighttpd benar-benar listen di 8080.
            scope.launch {
                kotlinx.coroutines.delay(1500)
                Diagnostics.probeHttp(8080, "/phpmyadmin/", ::emitLog)
            }
        }
    }

    fun stopDatabase() {
        try {
            lighttpdProcess?.destroy()
            lighttpdProcess = null
            mariadbProcess?.destroy()
            mariadbProcess = null
            emitLog("[Database] MySQL dan Web Server dimatikan.")
        } catch (e: Exception) {
            emitLog("[Database Error] Gagal mematikan database: ${e.message}")
        }
    }

    suspend fun startServer(serverDir: File): Result<Unit> {
        return runCatching {
            extractWithProgress()
            val serverCfg = File(serverDir, "server.cfg")
            if (!serverCfg.exists()) {
                throw IllegalStateException(
                    "File server.cfg tidak ditemukan di ${serverDir.absolutePath}. " +
                        "Pilih folder server SA-MP yang berisi server.cfg dan samp03svr."
                )
            }

            // Thermal protection: Ensure sleep 5 is configured to prevent 100% CPU lock
            ensureOptimalSleepConfig(serverCfg)

            // Diagnosa lengkap sebelum start: info device, header ELF semua
            // binary penting + plugin, mount noexec, tes box86 terisolasi,
            // dan uji samp03svr. Hasilnya muncul di log dengan awalan
            // [Device], [ELF], [Mount], [Probe:...], [Web].
            Diagnostics.runAll(assetHelper.appContext, serverDir, ::emitLog)

            // samp03svr di folder eksternal tidak bisa di-chmod +x (mode 660),
            // jadi salin ke files/ privat dan jalankan salinannya. Working dir
            // tetap folder server eksternal supaya server.cfg/gamemode/plugin
            // tetap dibaca dari sana.
            val sampBin = assetHelper.stageServerBinary(serverDir)
            requireExecutable(sampBin, "samp03svr")

            // samp03svr SELALU binary x86 32-bit, jadi harus lewat box86
            // (emulator x86 32-bit).
            //
            // Dua varian box86, dipilih dari interpreter ELF-nya:
            //  * BIONIC (v1.0.8+, INTERP /system/bin/linker): binary Android
            //    native hasil build NDK. Jalankan lewat /system/bin/linker
            //    (execCommand) seperti mariadbd — inilah yang lolos seccomp
            //    Android. ld-linux TIDAK dipakai.
            //  * GLIBC (lama, INTERP /lib/ld-linux-*): jalankan ld-linux-armhf
            //    LANGSUNG, JANGAN lewat /system/bin/linker. Linker Android
            //    (bionic) hanya bisa menjalankan binary bionic; ld-linux
            //    glibc tidak punya PT_PHDR yang dikenali linker sehingga mati
            //    dengan "Could not find a PHDR" sebelum box86 sempat jalan.
            //    Exec langsung bisa karena targetSdk 28 (Android 10+ melarang
            //    exec file di files/ hanya untuk targetSdk >= 29).
            val boxBin = assetHelper.getBox86Binary()
            requireExecutable(boxBin, boxBin.name)

            val isBionic = assetHelper.isBionicBinary(boxBin)
            emitLog("[Server] box86: ${if (isBionic) "bionic (NDK)" else "glibc (lama)"}")
            val command = if (isBionic) {
                assetHelper.execCommand(boxBin, sampBin.absolutePath)
            } else {
                val ldLinux = assetHelper.getLdLinuxArmhfBinary()
                if (ldLinux.exists()) {
                    requireExecutable(ldLinux, "ld-linux-armhf")
                    listOf(
                        ldLinux.absolutePath,
                        "--library-path",
                        ldLinux.parentFile.absolutePath,
                        boxBin.absolutePath,
                        sampBin.absolutePath
                    )
                } else {
                    listOf(boxBin.absolutePath, sampBin.absolutePath)
                }
            }

            emitLog("[Server] Menjalankan: ${command.joinToString(" ")}")
            val pb = ProcessBuilder(command)
            pb.directory(serverDir)
            val env = pb.environment()
            env["BOX86_LD_LIBRARY_PATH"] = "${assetHelper.sysrootDir.absolutePath}:./plugins:."
            env["BOX86_PATH"] = "${assetHelper.sysrootDir.absolutePath}:."
            env["BOX86_DYNAREC"] = "0"
            // v1.0.9: dynarec DIMATIKAN sementara (mode interpreter). Box86
            // bionic 0.3.9 crash SIGSEGV di dynarec (FillBlock 0x230e0, Double
            // SIGSEGV) saat menjalankan samp03svr — kemungkinan bug dynarec
            // atau relokasi IRELATIVE yang tidak ditangani. Interpreter jauh
            // lebih lambat, tapi ini tes penentu: kalau server jalan dengan
            // interpreter, masalahnya di dynarec; kalau tetap crash di tempat
            // yang sama, masalahnya di relokasi/loader.
            env["BOX86_NOBANNER"] = "1"
            env["BOX86_LOG"] = "1"
            env["LD_LIBRARY_PATH"] = assetHelper.nativeLibDir.absolutePath

            pb.redirectErrorStream(true)
            val proc = pb.start()
            sampProcess = proc

            scope.launch {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        emitLog(line)
                    }
                }
                // Pengawas proses: laporkan exit code asli supaya status UI
                // sinkron dengan proses yang benar-benar mati.
                val code = try {
                    proc.waitFor()
                } catch (_: Exception) {
                    -1
                }
                val sig = if (code > 128) " (sinyal ${code - 128})" else ""
                emitLog("[Server] Proses server telah berhenti, exit=$code$sig")
            }
        }
    }

    fun stopServer() {
        try {
            sampProcess?.destroy()
            sampProcess = null
            emitLog("[Server] Server SA-MP dimatikan.")
        } catch (e: Exception) {
            emitLog("[Server Error] Gagal mematikan server: ${e.message}")
        }
    }

    private fun ensureOptimalSleepConfig(cfgFile: File) {
        try {
            val lines = cfgFile.readLines().toMutableList()
            var foundSleep = false
            var modified = false

            for (i in lines.indices) {
                val trimmed = lines[i].trim()
                if (trimmed.startsWith("sleep")) {
                    foundSleep = true
                    val parts = trimmed.split(Regex("\\s+"))
                    val sleepVal = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    if (sleepVal <= 0) {
                        lines[i] = "sleep 5"
                        modified = true
                    }
                    break
                }
            }

            if (!foundSleep) {
                lines.add("sleep 5")
                modified = true
            }

            if (modified) {
                cfgFile.writeText(lines.joinToString("\n") + "\n")
                emitLog("[Config] Parameter 'sleep 5' diterapkan pada server.cfg untuk menjaga suhu HP tetap dingin.")
            }
        } catch (e: Exception) {
            emitLog("[Config Warning] Tidak dapat memperbarui server.cfg: ${e.message}")
        }
    }

    fun isDatabaseRunning(): Boolean = mariadbProcess?.isAlive == true
    fun isServerRunning(): Boolean = sampProcess?.isAlive == true
}
