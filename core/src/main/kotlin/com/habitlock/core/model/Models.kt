package com.habitlock.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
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

/** A habit uses any mix of these, except that [Repeat] is an [Alarm] that insists, so it has one or the other. */
enum class Reminder { Notify, Alarm, Repeat, Block }

/** Stored and synced as a list such as "alarm,block". */
object Reminders : KSerializer<Set<Reminder>> {
    fun write(reminders: Set<Reminder>) = reminders.sorted().joinToString(",") { it.name.lowercase() }

    /** Skips kinds from a newer version. A habit always keeps some reminder. */
    fun read(text: String): Set<Reminder> =
        text.split(',').mapNotNull { name -> Reminder.entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } }
            .toSet().ifEmpty { setOf(Reminder.Notify) }

    override val descriptor = PrimitiveSerialDescriptor("Reminders", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Set<Reminder>) = encoder.encodeString(write(value))
    override fun deserialize(decoder: Decoder) = read(decoder.decodeString())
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
    @SerialName("reminder") @Serializable(with = Reminders::class) val reminders: Set<Reminder> = setOf(Reminder.Notify),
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
    /** Package of the Android app that the reminder opens, which completes the habit. Never set together with [Proof.Photo]. */
    @SerialName("open_app") val openApp: String? = null,
) : Synced {
    fun repeatsOn(date: LocalDate) = days and (1 shl (date.dayOfWeek.value - 1)) != 0

    fun sameSchedule(o: Habit) =
        startDate == o.startDate && time == o.time && days == o.days && reminders == o.reminders &&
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
