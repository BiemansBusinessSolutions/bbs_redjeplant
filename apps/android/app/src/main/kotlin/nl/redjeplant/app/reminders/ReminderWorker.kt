package nl.redjeplant.app.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import nl.redjeplant.app.R
import nl.redjeplant.app.RedJePlantApp
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.care.Reminders
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Checks once a day, around nine in the morning, which reminders are due and shows them in one notification.
 * WorkManager keeps the schedule across restarts. Android may run it somewhat later to save battery.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as RedJePlantApp
        // What was watered on another device needs no reminder here.
        app.sync.fresh()
        val (reminders, plants) = app.userDb.read { it.listReminders() to it.listPlants() }
        if (reminders.isEmpty()) {
            // Turning on a reminder starts the schedule again.
            WorkManager.getInstance(app).cancelUniqueWork(WORK)
            return Result.success()
        }
        val due = Reminders.due(reminders, LocalDate.now())
        if (due.isNotEmpty()) {
            val duePlants = plants.filter { p -> due.any { it.plantId == p.id } }.associateBy { it.id }
            val names = app.plantDb.runCatching {
                use { db -> duePlants.mapValues { (_, p) -> p.speciesId?.let { db.species(it, Labels.lang())?.primaryName } } }
            }.getOrDefault(emptyMap())
            ReminderNotifications.show(app, due.map { r ->
                DueTask(
                    task = app.getString(Labels.of("reminders.task", r.kind.name)),
                    plant = duePlants[r.plantId]?.nickname ?: names[r.plantId] ?: app.getString(R.string.plants_unknown_species),
                )
            })
        }
        // Aim for nine o'clock again, so the time doesn't drift with each run or with the clock change.
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request())
        return Result.success()
    }

    companion object {
        private const val WORK = "reminders"
        private val CHECK_AT: LocalTime = LocalTime.of(9, 0)

        private fun request() = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setNextScheduleTimeOverride(Reminders.nextCheck(ZonedDateTime.now(), CHECK_AT).toInstant().toEpochMilli())
            .build()

        /** Starts the daily check. Does nothing when it is already planned, so a check that is due still runs. */
        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request())
        }
    }
}
