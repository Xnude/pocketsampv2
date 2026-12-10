package com.pocketsamp.data.repository

import android.content.Context
import android.os.Build
import com.pocketsamp.data.model.InstallProgress
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

class AssetManagerHelper(private val context: Context) {

    val appContext: Context get() = context

    val filesDir: File = context.filesDir

    val nativeDir = File(filesDir, "native")
    val nativeBinDir = File(nativeDir, "bin")
    val nativeLibDir = File(nativeDir, "lib")
    val nativeShareDir = File(nativeDir, "share")

    val sysrootDir = File(filesDir, "sysroot_i386")
    val boxRunnerDir = File(filesDir, "box_runner")

    val mariadbDir = File(filesDir, "mariadb")
    val mariadbDataDir = File(mariadbDir, "data")
    val mariadbSocketDir = File(mariadbDir, "socket")
    val mariadbTmpDir = File(mariadbDir, "tmp")
    val myCnfFile = File(mariadbDir, "my.cnf")

    val webDir = File(filesDir, "web")
    val webWwwDir = File(webDir, "www")
    val webSocketDir = File(webDir, "socket")
    val webTmpDir = File(webDir, "tmp")
    val webLogDir = File(webDir, "log")
    val lighttpdConfFile = File(webDir, "lighttpd.conf")

    val is64Bit: Boolean
        get() = Build.SUPPORTED_ABIS.isNotEmpty() && Build.SUPPORTED_ABIS[0].contains("64")

    fun getBoxBinary(): File {
        return if (is64Bit) {
            File(boxRunnerDir, "box64")
        } else {
            File(boxRunnerDir, "box86")
        }
    }

    fun getLdLinuxBinary(): File? {
        val f = if (is64Bit) {
            File(boxRunnerDir, "glibc_arm64/ld-linux-aarch64.so.1")
        } else {
            File(boxRunnerDir, "glibc_armhf/ld-linux-armhf.so.3")
        }
        return if (f.exists()) f else null
    }

    /** Binary box86 (emulator x86 32-bit) untuk menjalankan samp03svr yang
     *  SELALU 32-bit. box64 hanya untuk x86_64 dan gagal membaca ELF 32-bit
     *  ("Could not find a PHDR: broken executable?"). */
    fun getBox86Binary(): File = File(boxRunnerDir, "box86")

    /** Loader glibc 32-bit (ARM hf) untuk box86. */
    fun getLdLinuxArmhfBinary(): File = File(boxRunnerDir, "glibc_armhf/ld-linux-armhf.so.3")

    fun ensureDirectories() {
        nativeBinDir.mkdirs()
        nativeLibDir.mkdirs()
        nativeShareDir.mkdirs()
        sysrootDir.mkdirs()
        boxRunnerDir.mkdirs()
        mariadbDataDir.mkdirs()
        mariadbSocketDir.mkdirs()
        mariadbTmpDir.mkdirs()
        webWwwDir.mkdirs()
        webSocketDir.mkdirs()
        webTmpDir.mkdirs()
        webLogDir.mkdirs()
    }

    fun generateConfigurations() {
        ensureDirectories()

        // Generate my.cnf with absolute paths
        val myCnfContent = """
            [client]
            port = 3306
            socket = ${mariadbSocketDir.absolutePath}/mysql.sock
            default-character-set = utf8mb4

            [mysqld]
            user = root
            port = 3306
            bind-address = 127.0.0.1
            socket = ${mariadbSocketDir.absolutePath}/mysql.sock
            datadir = ${mariadbDataDir.absolutePath}
            tmpdir = ${mariadbTmpDir.absolutePath}

            performance_schema = 0
            innodb_buffer_pool_size = 16M
            innodb_log_buffer_size = 1M
            innodb_flush_log_at_trx_commit = 2
            innodb_file_per_table = 1
            innodb_stats_on_metadata = 0
            innodb_read_io_threads = 2
            innodb_write_io_threads = 2
            key_buffer_size = 4M
            max_connections = 10
            query_cache_type = 0
            query_cache_size = 0
            table_open_cache = 64
            thread_cache_size = 2
            skip-name-resolve
            skip-external-locking
        """.trimIndent()
        myCnfFile.writeText(myCnfContent)

        // Generate lighttpd.conf with absolute paths
        val phpCgiBin = File(nativeBinDir, "php-cgi").absolutePath
        val lighttpdContent = """
            server.port = 8080
            server.bind = "127.0.0.1"
            server.document-root = "${webWwwDir.absolutePath}"
            server.upload-dirs = ( "${webTmpDir.absolutePath}" )
            server.errorlog = "${webLogDir.absolutePath}/lighttpd.log"

            index-file.names = ( "index.php", "index.html" )
            mimetype.assign = (
              ".html" => "text/html",
              ".txt" => "text/plain",
              ".css" => "text/css",
              ".js" => "application/x-javascript",
              ".png" => "image/png",
              ".jpg" => "image/jpeg",
              ".svg" => "image/svg+xml"
            )

            server.modules += ( "mod_fastcgi" )

            fastcgi.server = ( ".php" =>
              ((
                "bin-path" => "$phpCgiBin",
                "socket" => "${webSocketDir.absolutePath}/php.socket",
                "max-procs" => 1,
                "bin-environment" => (
                  "PHP_FCGI_CHILDREN" => "1",
                  "PHP_FCGI_MAX_REQUESTS" => "500"
                ),
                "broken-scriptfilename" => "enable"
              ))
            )
        """.trimIndent()
        lighttpdConfFile.writeText(lighttpdContent)
    }

    fun isDatabaseInitialized(): Boolean {
        val mysqlSystemDb = File(mariadbDataDir, "mysql")
        return mysqlSystemDb.exists() && mysqlSystemDb.isDirectory
    }

    /**
     * Buat file bisa dieksekusi dengan cara yang paling bisa diandalkan di Android.
     * File.setExecutable() saja kadang gagal diam-diam, jadi pakai Os.chmod (syscall
     * langsung) + perintah chmod sebagai cadangan, lalu verifikasi hasilnya.
     * @return true kalau file akhirnya bisa dieksekusi.
     */
    fun ensureExecutable(file: File): Boolean {
        if (!file.exists()) return false
        // 1. chmod langsung via syscall (paling bisa diandalkan)
        try {
            android.system.Os.chmod(file.absolutePath, 0b111101101) // 0755
        } catch (_: Exception) {
        }
        // 2. Cadangan: File.setExecutable
        try {
            file.setExecutable(true, false)
        } catch (_: Exception) {
        }
        // 3. Cadangan: perintah chmod di shell
        if (!file.canExecute()) {
            try {
                Runtime.getRuntime().exec(arrayOf("chmod", "755", file.absolutePath)).waitFor()
            } catch (_: Exception) {
            }
        }
        return file.canExecute()
    }

    /**
     * Baca interpreter ELF (PT_INTERP), mis. "/system/bin/linker" (bionic)
     * atau "/lib/ld-linux-armhf.so.3" (glibc). Null kalau bukan ELF / tidak
     * ada INTERP (static binary).
     */
    fun getElfInterp(file: File): String? {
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
                        // 32-bit: p_offset di 4, p_filesz di 16.
                        // 64-bit: p_offset di 8, p_filesz di 32.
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

    /** True kalau binary ini bionic (interpreter /system/bin/linker[64]). */
    fun isBionicBinary(file: File): Boolean {
        val interp = getElfInterp(file) ?: return false
        return interp == "/system/bin/linker" || interp == "/system/bin/linker64"
    }

    /**
     * Hapus permintaan executable stack (GNU_STACK RWE -> RW) pada binary
     * box86/box64. glibc ld-linux menolak memuat binary yang minta executable
     * stack ("cannot enable executable stack as shared object requires:
     * Permission denied", exit 127) karena Android/SELinux melarang stack
     * dieksekusi. Ini setara `execstack -c`. Box86 menjalankan kode hasil
     * kompilasi dari memori mmap PROT_EXEC, bukan dari stack, jadi aman.
     * @return true kalau ada header GNU_STACK yang berhasil diubah (atau
     *  sudah RW), false kalau file bukan ELF / tidak ada GNU_STACK / gagal.
     */
    fun clearExecStack(file: File): Boolean {
        if (!file.exists() || file.length() < 52) return false
        return try {
            java.io.RandomAccessFile(file, "rw").use { raf ->
                val h = ByteArray(64)
                raf.readFully(h, 0, 52)
                if (h[0] != 0x7F.toByte() || h[1] != 'E'.code.toByte() ||
                    h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte()
                ) return false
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
                    if (pb.getInt(0) == 0x6474e551) { // PT_GNU_STACK
                        // 32-bit: p_flags di offset 24; 64-bit: p_flags di offset 4.
                        val flagsOff = phoff + i.toLong() * phentsize + if (is64) 4 else 24
                        raf.seek(flagsOff)
                        val flagsBytes = ByteArray(4)
                        raf.readFully(flagsBytes)
                        val flags = java.nio.ByteBuffer.wrap(flagsBytes).order(order).int
                        if (flags and 1 == 0) return true // sudah tidak executable
                        val newFlags = flags and 1.inv()
                        val out = java.nio.ByteBuffer.allocate(4).order(order)
                            .putInt(newFlags).array()
                        raf.seek(flagsOff)
                        raf.write(out)
                        return true
                    }
                }
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Mode file dalam bentuk oktal (mis. "755"), untuk keperluan log diagnosis. */
    fun fileModeOctal(file: File): String {
        return try {
            val mode = android.system.Os.stat(file.absolutePath).st_mode
            Integer.toOctalString(mode and 0b111111111)
        } catch (_: Exception) {
            "?"
        }
    }

    /** Perintah untuk menjalankan binary ARM hasil ekstraksi.
     *  Eksekusi langsung file di files/ sering ditolak Android (error=13,
     *  Permission denied) walau mode sudah 755 dan canExecute() true.
     *  Solusinya: jalankan lewat dynamic linker sistem (/system/bin/linker64
     *  untuk 64-bit, /system/bin/linker untuk 32-bit). Kernel hanya
     *  mengeksekusi linker (binary sistem, diizinkan), lalu linker yang
     *  memuat binary kita sebagai file biasa. Linker dipilih dari kelas ELF.
     *  Kalau linker tidak ada / file bukan ELF, fallback ke eksekusi langsung. */
    fun execCommand(bin: File, vararg args: String): List<String> {
        val linker = linkerFor(bin)
        return if (linker != null) {
            listOf(linker, bin.absolutePath) + args.toList()
        } else {
            listOf(bin.absolutePath) + args.toList()
        }
    }

    private fun linkerFor(bin: File): String? {
        return try {
            val header = ByteArray(5)
            FileInputStream(bin).use { it.read(header) }
            if (header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte()
                && header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte()
            ) {
                val linker = if (header[4] == 2.toByte()) "/system/bin/linker64" else "/system/bin/linker"
                if (File(linker).canExecute()) linker else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /** Salin binary server (samp03svr) dari folder server eksternal ke
     *  penyimpanan privat aplikasi, supaya bisa diberi izin eksekusi.
     *  File di penyimpanan bersama (/storage/emulated/0) tidak bisa di-chmod
     *  +x (mode mentok 660), jadi binary harus dijalankan dari files/ privat.
     *  Working directory server tetap folder eksternal, jadi server.cfg,
     *  gamemode, dan plugin tetap dibaca dari sana. Disalin ulang hanya kalau
     *  ukurannya berubah (file server diganti). */
    fun stageServerBinary(serverDir: File): File {
        val src = File(serverDir, "samp03svr")
        val dstDir = File(filesDir, "server_bin")
        dstDir.mkdirs()
        val dst = File(dstDir, "samp03svr")
        if (!dst.exists() || dst.length() != src.length()) {
            src.copyTo(dst, overwrite = true)
        }
        ensureExecutable(dst)
        return dst
    }

    fun makeExecutables() {
        nativeBinDir.listFiles()?.forEach { ensureExecutable(it) }
        boxRunnerDir.listFiles()?.forEach { ensureExecutable(it) }
        getLdLinuxBinary()?.let { ensureExecutable(it) }
        // Box86/Box64 minta executable stack (GNU_STACK RWE) dan ld-linux
        // menolak memuatnya di Android ("cannot enable executable stack",
        // exit 127). Hapus flag X dari GNU_STACK (setara `execstack -c`).
        val box86 = File(boxRunnerDir, "box86")
        if (box86.exists()) {
            ensureExecutable(box86)
            clearExecStack(box86)
        }
        val box64 = File(boxRunnerDir, "box64")
        if (box64.exists()) {
            ensureExecutable(box64)
            clearExecStack(box64)
        }
    }

    /**
     * Ekstrak semua aset kalau belum terpasang. Melaporkan progres instalasi
     * (langkah 1..5 + persen) lewat onProgress, dan pesan log lewat onLog.
     */
    fun extractAssetsIfNeeded(
        onLog: (String) -> Unit = {},
        onProgress: (InstallProgress) -> Unit = {}
    ) {
        // Marker berisi versionCode app: tiap update APK memaksa ekstrak ulang
        // supaya aset (mis. box86) selalu yang terbaru. Dulu marker statis
        // ".installed_v3" bikin update APK tidak me-refresh box86 yang sudah
        // ada (v1.0.8 sempat jalan dengan box86 glibc lama gara-gara ini).
        val versionCode = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        } catch (_: Exception) {
            0
        }
        val marker = File(filesDir, ".installed_v$versionCode")
        val mariadbdBin = File(nativeBinDir, "mariadbd")
        val boxBin = getBoxBinary()

        if (marker.exists() && mariadbdBin.exists() && boxBin.exists()) {
            return
        }
        // Hapus marker versi lama supaya tidak menumpuk.
        filesDir.listFiles { f -> f.name.startsWith(".installed_v") && f != marker }
            ?.forEach { it.delete() }

        ensureDirectories()
        val assetManager = context.assets
        val totalSteps = 5

        fun report(step: Int, label: String, fraction: Float) {
            onProgress(
                InstallProgress(
                    isInstalling = true,
                    currentStep = step,
                    totalSteps = totalSteps,
                    stepLabel = label,
                    fraction = fraction.coerceIn(0f, 1f)
                )
            )
        }

        // 1. Extract Box Runner (box64, box86, glibc_arm64, glibc_armhf)
        try {
            onLog("Mengekstrak Box Runner translator...")
            report(1, "Mengekstrak Box Runner translator...", 0.02f)
            assetManager.open("box_runner.tar").use { input ->
                extractTar(input, boxRunnerDir)
            }
            report(1, "Box Runner selesai.", 0.20f)
        } catch (e: Exception) {
            onLog("Gagal mengekstrak Box Runner: ${e.message}")
        }

        // 2. Extract Sysroot i386
        try {
            onLog("Mengekstrak runtime sysroot i386...")
            report(2, "Mengekstrak runtime sysroot i386...", 0.22f)
            assetManager.open("sysroot_i386.tar").use { input ->
                extractTar(input, filesDir)
            }
            report(2, "Runtime sysroot selesai.", 0.40f)
        } catch (e: Exception) {
            onLog("Gagal mengekstrak sysroot: ${e.message}")
        }

        // 3. Extract Web Stack (Lighttpd & phpMyAdmin)
        try {
            onLog("Mengekstrak web stack phpMyAdmin...")
            report(3, "Mengekstrak web stack phpMyAdmin...", 0.42f)
            assetManager.open("web_stack.tar").use { input ->
                extractTar(input, filesDir)
            }
            // Arsip berisi folder web_stack/, padahal lighttpd serve dari web/.
            // Pindahkan supaya phpMyAdmin ketemu di web/www/.
            val webStackDir = File(filesDir, "web_stack")
            if (webStackDir.exists() && !webDir.exists()) {
                webStackDir.renameTo(webDir)
            }
            report(3, "Web stack selesai.", 0.60f)
        } catch (e: Exception) {
            onLog("Gagal mengekstrak web stack: ${e.message}")
        }

        // 4. Extract Pre-initialized MariaDB System Data
        try {
            val mysqlDb = File(mariadbDataDir, "mysql")
            if (!mysqlDb.exists()) {
                onLog("Mengekstrak database sistem MariaDB...")
                report(4, "Mengekstrak database sistem MariaDB...", 0.62f)
                assetManager.open("mariadb_data.tar").use { input ->
                    extractTar(input, mariadbDir)
                }
            }
            report(4, "Database sistem selesai.", 0.80f)
        } catch (e: Exception) {
            onLog("Gagal mengekstrak database sistem: ${e.message}")
        }

        // 5. Extract Native Stack according to ABI directly into nativeDir
        val nativeArchive = if (is64Bit) "native_arm64.tar" else "native_armhf.tar"
        val archSubdir = if (is64Bit) "arm64" else "armhf"
        try {
            onLog("Mengekstrak native binary ($archSubdir)...")
            report(5, "Mengekstrak native binary ($archSubdir)...", 0.82f)
            assetManager.open(nativeArchive).use { input ->
                extractTar(input, nativeDir)
            }
            report(5, "Native binary selesai.", 0.95f)
        } catch (e: Exception) {
            onLog("Gagal mengekstrak native binary: ${e.message}")
        }

        report(5, "Menyiapkan konfigurasi...", 0.97f)
        generateConfigurations()
        makeExecutables()
        // Verifikasi binary utama benar-benar bisa dieksekusi, catat modenya di log.
        val okMaria = ensureExecutable(mariadbdBin)
        onLog(
            "[Instalasi] mariadbd: ada=${mariadbdBin.exists()} " +
                "bisa-dieksekusi=$okMaria mode=${fileModeOctal(mariadbdBin)}"
        )
        val okBox = ensureExecutable(boxBin)
        onLog(
            "[Instalasi] ${boxBin.name}: ada=${boxBin.exists()} " +
                "bisa-dieksekusi=$okBox mode=${fileModeOctal(boxBin)}"
        )
        marker.writeText("installed_v$versionCode")
        onProgress(InstallProgress(isInstalling = false, currentStep = totalSteps, totalSteps = totalSteps, stepLabel = "Instalasi selesai.", fraction = 1f))
        onLog("Ekstraksi aset selesai.")
    }

    // Aset di APK tersimpan sebagai .tar polos (bukan .tar.gz): build Android
    // (AAPT2) mendekompres file .gz di assets/ dan membuang akhiran .gz.
    // Jadi baca langsung sebagai tar, tanpa GZIPInputStream.
    fun extractTar(inputStream: InputStream, destDir: File) {
        destDir.mkdirs()
        TarArchiveInputStream(inputStream).use { tarIn ->
            var entry = tarIn.nextEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name)
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else if (entry.isSymbolicLink) {
                    outputFile.parentFile?.mkdirs()
                    try {
                        if (outputFile.exists()) outputFile.delete()
                        android.system.Os.symlink(entry.linkName, outputFile.absolutePath)
                    } catch (_: Exception) {
                    }
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { out ->
                        tarIn.copyTo(out)
                    }
                    if ((entry.mode and 0b001000000 != 0) || outputFile.parentFile?.name == "bin") {
                        ensureExecutable(outputFile)
                    }
                }
                entry = tarIn.nextEntry
            }
        }
    }
}
