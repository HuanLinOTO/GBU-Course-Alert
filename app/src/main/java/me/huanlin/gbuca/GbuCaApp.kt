package me.huanlin.gbuca

import android.app.Application
import androidx.room.Room
import me.huanlin.gbuca.data.local.CredentialStore
import me.huanlin.gbuca.data.local.PersistentCookieJar
import me.huanlin.gbuca.data.export.IcsExportManager
import me.huanlin.gbuca.data.local.SettingsStore
import me.huanlin.gbuca.data.local.room.AppDatabase
import me.huanlin.gbuca.data.remote.Endpoints
import me.huanlin.gbuca.data.remote.GbuClient
import me.huanlin.gbuca.data.repo.CourseRepository
import me.huanlin.gbuca.reminder.ReminderScheduler
import java.io.File

class GbuCaApp : Application() {

    lateinit var cookieJar: PersistentCookieJar
        private set
    lateinit var client: GbuClient
        private set
    lateinit var db: AppDatabase
        private set
    lateinit var repo: CourseRepository
        private set
    lateinit var creds: CredentialStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var icsExport: IcsExportManager
        private set
    lateinit var updater: me.huanlin.gbuca.update.AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = SettingsStore(this)
        // 会话归属按用户配置的域名判定；client 每请求现场解析地址
        cookieJar = PersistentCookieJar(File(filesDir, "cookies.json"), { settings.jwxtHost }, { settings.iaaaHost })
        client = GbuClient(cookieJar) { Endpoints(settings.jwxtHost, settings.iaaaHost) }
        db = Room.databaseBuilder(this, AppDatabase::class.java, "gbuca.db")
            .addMigrations(MIGRATION_1_2)
            .build()
        creds = CredentialStore(this)
        repo = CourseRepository(client, db, creds, settings)
        reminderScheduler = ReminderScheduler(this, settings)
        icsExport = IcsExportManager(this, repo, settings)
        updater = me.huanlin.gbuca.update.AppUpdater(this)
    }

    companion object {
        lateinit var instance: GbuCaApp
            private set

        /** v1 → v2：新增考试表（课程与课次为缓存，不重建）。 */
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `exams` (" +
                        "`kshkId` TEXT NOT NULL, `xnxq` TEXT NOT NULL, `courseCode` TEXT, " +
                        "`courseName` TEXT NOT NULL, `courseNameEn` TEXT, `stage` TEXT, " +
                        "`date` TEXT, `weekday` INTEGER, `startTime` TEXT, `endTime` TEXT, " +
                        "`weekNumber` INTEGER, `room` TEXT, `seat` TEXT, `campus` TEXT, " +
                        "PRIMARY KEY(`kshkId`))"
                )
            }
        }
    }
}
