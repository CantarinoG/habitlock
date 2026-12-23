package com.habitlock.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Anything that syncs. [updatedAt] is the editing device's clock, in epoch milliseconds. */
interface Synced {
    val id: String
    val updatedAt: Long
}

/** A category, or a subcategory when [parentId] is set. */
@Serializable
data class Category(
    override val id: String,
    @SerialName("parent_id") val parentId: String? = null,
    val name: String,
    val icon: String,
    val color: String,
    @SerialName("sort_order") val sortOrder: Int = 0,
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
) : Synced

@Serializable
enum class Proof {
    @SerialName("manual") Manual,
    @SerialName("photo") Photo,
}

@Serializable
enum class Reminder {
    @SerialName("notify") Notify,
    @SerialName("alarm") Alarm,
    @SerialName("repeat") Repeat,
    @SerialName("block") Block,
}

/** Times are minutes after local midnight; dates are ISO `yyyy-MM-dd`. */
@Serializable
data class Habit(
    override val id: String,
    val title: String,
    val description: String = "",
    @SerialName("category_id") val categoryId: String,
    @SerialName("subcategory_id") val subcategoryId: String? = null,
    @SerialName("start_date") val startDate: String,
    val time: Int,
    /** Bit 0 is Monday, bit 6 is Sunday. */
    val days: Int = ALL_DAYS,
    val proof: Proof = Proof.Manual,
    val prompt: String = "",
    val reminder: Reminder = Reminder.Notify,
    @SerialName("remind_at") val remindAt: Int = time,
    @SerialName("every_minutes") val everyMinutes: Int = 10,
    /** When it fails if still open; null means it never fails on its own. */
    @SerialName("fail_at") val failAt: Int? = null,
    /**
     * Nothing before this instant can remind or fail. Moves forward whenever the schedule is
     * edited, so an edit never fails a habit retroactively.
     */
    @SerialName("active_from") val activeFrom: Long,
    val deleted: Boolean = false,
    @SerialName("updated_at") override val updatedAt: Long,
) : Synced {
    fun repeatsOn(date: LocalDate) = days and (1 shl (date.dayOfWeek.value - 1)) != 0

    fun sameSchedule(o: Habit) =
        startDate == o.startDate && time == o.time && days == o.days && reminder == o.reminder &&
            remindAt == o.remindAt && everyMinutes == o.everyMinutes && failAt == o.failAt

    companion object {
        const val ALL_DAYS = 0b1111111
    }
}

@Serializable
enum class Status {
    /** Reopened by the user. A day that was never touched simply has no entry. */
    @SerialName("open") Open,
    @SerialName("done") Done,
    @SerialName("failed") Failed,

    /** A photo was taken but could not be checked yet. */
    @SerialName("waiting") Waiting,
}

/** The result of one habit on one day. */
@Serializable
data class Entry(
    override val id: String,
    @SerialName("habit_id") val habitId: String,
    val date: String,
    val status: Status,
    /** True when the app failed it at the fail time, rather than the user deciding. */
    val auto: Boolean = false,
    val note: String? = null,
    @SerialName("updated_at") override val updatedAt: Long,
) : Synced {
    companion object {
        fun idFor(habitId: String, date: LocalDate) = "$habitId:$date"

        fun of(habitId: String, date: LocalDate, status: Status, at: Long, auto: Boolean = false, note: String? = null) =
            Entry(idFor(habitId, date), habitId, date.toString(), status, auto, note, at)
    }
}
