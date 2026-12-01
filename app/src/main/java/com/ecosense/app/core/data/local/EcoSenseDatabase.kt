package com.ecosense.app.core.data.local

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ecosense.app.core.data.local.dao.ExperimentDao
import com.ecosense.app.core.data.local.dao.KnowledgeDao
import com.ecosense.app.core.data.local.dao.MeasurementDao
import com.ecosense.app.core.data.local.dao.MonitoringPointDao
import com.ecosense.app.core.data.local.dao.MonitoringSessionDao
import com.ecosense.app.core.data.local.dao.StandardDao
import com.ecosense.app.core.data.local.entity.ExperimentEntity
import com.ecosense.app.core.data.local.entity.ExperimentParameterEntity
import com.ecosense.app.core.data.local.entity.KnowledgeEntryEntity
import com.ecosense.app.core.data.local.entity.MeasurementEntity
import com.ecosense.app.core.data.local.entity.MonitoringPointEntity
import com.ecosense.app.core.data.local.entity.MonitoringSessionEntity
import com.ecosense.app.core.data.local.entity.StandardEntity
import com.ecosense.app.core.data.seed.InitialSeedData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Database(
    entities = [
        MonitoringPointEntity::class,
        MonitoringSessionEntity::class,
        MeasurementEntity::class,
        ExperimentEntity::class,
        ExperimentParameterEntity::class,
        StandardEntity::class,
        KnowledgeEntryEntity::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class EcoSenseDatabase : RoomDatabase() {

    abstract fun monitoringPointDao(): MonitoringPointDao
    abstract fun monitoringSessionDao(): MonitoringSessionDao
    abstract fun measurementDao(): MeasurementDao
    abstract fun experimentDao(): ExperimentDao
    abstract fun standardDao(): StandardDao
    abstract fun knowledgeDao(): KnowledgeDao

    companion object {
        const val DATABASE_NAME = "ecosense.db"

        @Volatile
        private var INSTANCE: EcoSenseDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE monitoring_sessions ADD COLUMN title TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE measurements ADD COLUMN isSessionSummary INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE measurements ADD COLUMN sampleDurationSec REAL")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE experiments ADD COLUMN pointId TEXT REFERENCES monitoring_points(id) ON DELETE SET NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_experiments_pointId ON experiments(pointId)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (column in listOf("baselineRecordId", "retestRecordId")) {
                    db.execSQL("ALTER TABLE experiments ADD COLUMN $column TEXT REFERENCES monitoring_sessions(id) ON DELETE SET NULL")
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_experiments_$column ON experiments($column)")
                }
            }
        }

        fun getInstance(context: Context, appScope: CoroutineScope): EcoSenseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext, appScope).also {
                    INSTANCE = it
                }
            }
        }

        private fun buildDatabase(
            appContext: Context,
            appScope: CoroutineScope
        ): EcoSenseDatabase {
            return Room.databaseBuilder(
                appContext,
                EcoSenseDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        appScope.launch {
                            INSTANCE?.let { instance ->
                                InitialSeedData.seedAll(instance, appContext)
                            }
                        }
                    }
                })
                .build()
        }

        @VisibleForTesting
        internal fun resetForTests() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
