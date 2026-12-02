package com.tacmed.ai.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tacmed.ai.data.local.dao.CasualtyCardDao
import com.tacmed.ai.data.local.dao.MedicalProfileDao
import com.tacmed.ai.data.local.dao.ReminderCommandDao
import com.tacmed.ai.data.local.entity.CasualtyCardEntity
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.data.local.entity.ReminderCommandEntity

/**
 * 100% offline Room database storing personal medical profile,
 * scheduled routine medication reminder commands, and DD Form 1380 TCCC Casualty Cards.
 */
@Database(
    entities = [
        MedicalProfileEntity::class,
        ReminderCommandEntity::class,
        CasualtyCardEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class TacMedDatabase : RoomDatabase() {

    abstract fun medicalProfileDao(): MedicalProfileDao
    abstract fun reminderCommandDao(): ReminderCommandDao
    abstract fun casualtyCardDao(): CasualtyCardDao

    companion object {
        private const val DATABASE_NAME = "tacmed_offline.db"

        fun create(context: Context): TacMedDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TacMedDatabase::class.java,
                DATABASE_NAME
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .addCallback(SeedDatabaseCallback())
                .build()
        }
    }

    /**
     * Atomically populates the mock Ukrainian medical profile and default routine reminders
     * when the offline database is created for the first time.
     */
    private class SeedDatabaseCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            val nowMs = System.currentTimeMillis()
            val mockProfile = MedicalProfileEntity.defaultMockProfile(nowMs)

            val profileValues = ContentValues().apply {
                put("id", mockProfile.id)
                put("fullName", mockProfile.fullName)
                put("age", mockProfile.age)
                put("heightCm", mockProfile.heightCm)
                put("weightKg", mockProfile.weightKg)
                put("bloodType", mockProfile.bloodType)
                put("allergies", mockProfile.allergies)
                put("specialDiagnoses", mockProfile.specialDiagnoses)
                put("emergencyNotes", mockProfile.emergencyNotes)
                put("updatedAtEpochMs", mockProfile.updatedAtEpochMs)
            }
            db.insert("medical_profile", SQLiteDatabase.CONFLICT_REPLACE, profileValues)

            ReminderCommandEntity.defaultSeedReminders(nowMs).forEach { reminder ->
                val reminderValues = ContentValues().apply {
                    put("title", reminder.title)
                    put("dosageNote", reminder.dosageNote)
                    put("hour", reminder.hour)
                    put("minute", reminder.minute)
                    put("repeatDaily", if (reminder.repeatDaily) 1 else 0)
                    put("isEnabled", if (reminder.isEnabled) 1 else 0)
                    put("workRequestTag", reminder.workRequestTag)
                    put("createdAtEpochMs", reminder.createdAtEpochMs)
                }
                db.insert("reminder_commands", SQLiteDatabase.CONFLICT_REPLACE, reminderValues)
            }
        }
    }
}
