package com.ecosense.app.e2e.phaseb1.oracles

import android.content.Context
import android.content.pm.PackageManager
import com.ecosense.app.core.data.local.EcoSenseDatabase
import com.ecosense.app.core.model.DataSource
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * Reusable offline-first & privacy compliance oracle verifying:
 * - The package supports optional HTTPS AI and unmetered model downloads without requesting Wi-Fi details.
 * - Room database contains all 7 required tables and zero BLOB/raw-PCM columns.
 * - Baseline seeded rows strictly use DataSource.SIMULATION (never DataSource.SENSOR).
 * - Monitoring sessions never flood the measurements table with raw audio PCM samples.
 */
object OfflineAuditOracle {

    val REQUIRED_ROOM_TABLES: Set<String> = setOf(
        "monitoring_points",
        "monitoring_sessions",
        "measurements",
        "experiments",
        "experiment_parameters",
        "standards",
        "knowledge_base"
    )

    private val FORBIDDEN_NETWORK_PERMISSIONS: Set<String> = setOf(
        "android.permission.ACCESS_WIFI_STATE"
    )

    @Suppress("DEPRECATION")
    fun assertOfflinePermissions(context: Context) {
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue("Optional HTTPS AI requires INTERNET", "android.permission.INTERNET" in requested)
        assertTrue("Unmetered model downloads require the network-state permission",
            "android.permission.ACCESS_NETWORK_STATE" in requested)
        for (forbidden in FORBIDDEN_NETWORK_PERMISSIONS) {
            assertFalse(
                "Offline-first violation: manifest requests forbidden permission $forbidden",
                requested.contains(forbidden)
            )
        }
    }

    fun assertOfflineManifest(manifestFile: File) {
        assertTrue("Manifest file must exist: ${manifestFile.absolutePath}", manifestFile.exists())
        val xml = manifestFile.readText(Charsets.UTF_8)
        assertTrue("Manifest declares the HTTPS AI network permission", xml.contains("\"android.permission.INTERNET\""))
        assertTrue("Manifest declares the unmetered network check permission",
            xml.contains("\"android.permission.ACCESS_NETWORK_STATE\""))
        assertTrue("Cleartext traffic must be disabled", xml.contains("android:usesCleartextTraffic=\"false\""))
        for (forbidden in FORBIDDEN_NETWORK_PERMISSIONS) {
            assertFalse(
                "AndroidManifest.xml must not declare $forbidden",
                xml.contains("\"$forbidden\"")
            )
        }
    }

    fun assertSevenTablesExistAndNoBlobColumns(database: EcoSenseDatabase) {
        val sqliteDb = database.openHelper.readableDatabase
        val actualTables = mutableSetOf<String>()
        sqliteDb.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name != 'android_metadata'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                actualTables.add(cursor.getString(0))
            }
        }

        assertTrue(
            "Missing Room tables. Expected $REQUIRED_ROOM_TABLES, found $actualTables",
            actualTables.containsAll(REQUIRED_ROOM_TABLES)
        )

        for (table in REQUIRED_ROOM_TABLES) {
            sqliteDb.query("PRAGMA table_info($table)").use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow("name")
                val typeIdx = cursor.getColumnIndexOrThrow("type")
                while (cursor.moveToNext()) {
                    val colName = cursor.getString(nameIdx)
                    val colType = cursor.getString(typeIdx).uppercase()
                    assertFalse(
                        "Table $table must not store BLOB data (column $colName)",
                        colType.contains("BLOB")
                    )
                    assertFalse(
                        "Table $table must not have raw PCM column $colName",
                        colName.lowercase().contains("pcm") ||
                            colName.lowercase().contains("raw_audio")
                    )
                }
            }
        }
    }

    fun assertBaselineSeedDataProvenance(database: EcoSenseDatabase) = runBlocking {
        val measurements = database.measurementDao().getPagedFiltered(limit = 500, offset = 0)
        val seedRows = measurements.filter { it.id.startsWith("sim_seed_") }
        assertTrue("Expected non-empty baseline simulation seed rows", seedRows.isNotEmpty())
        assertTrue(
            "Baseline seed rows must strictly use DataSource.SIMULATION (never SENSOR)",
            seedRows.all { it.source == DataSource.SIMULATION }
        )
    }

    fun assertNoRawPcmSampleFlood(
        database: EcoSenseDatabase,
        maxRowsPerSession: Int = 120
    ) {
        val sqliteDb = database.openHelper.readableDatabase
        sqliteDb.query(
            "SELECT sessionId, COUNT(*) AS cnt FROM measurements WHERE sessionId IS NOT NULL GROUP BY sessionId"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sessionId = cursor.getString(0)
                val count = cursor.getInt(1)
                assertTrue(
                    "Session $sessionId has $count measurement rows (> $maxRowsPerSession), indicating raw sample flood",
                    count <= maxRowsPerSession
                )
            }
        }
    }
}
