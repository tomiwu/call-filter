package io.github.tomiwu.callfilter.screening

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import arrow.core.Either
import arrow.core.None
import arrow.core.Option
import arrow.core.Some
import arrow.core.getOrElse
import io.github.tomiwu.callfilter.core.CallFilterError
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.NoteContent
import io.github.tomiwu.callfilter.core.NoteSlots
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import io.github.tomiwu.callfilter.core.callOutcomeOf
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.categoryOfKey
import io.github.tomiwu.callfilter.core.matchNote
import io.github.tomiwu.callfilter.core.noteDecisionOf
import io.github.tomiwu.callfilter.core.noteDetail
import io.github.tomiwu.callfilter.core.screeningNoteText
import java.io.File

/** Edge: saves the note of one screened call. A fake takes its place in a unit test. */
fun interface NoteSaver {
    fun save(stored: StoredNote): Either<CallFilterError, Unit>
}

/** Edge: the rows of the notes table. It may throw. [ScreeningNoteStore] turns a throw into an error value. */
internal interface NoteTable {
    fun insert(stored: StoredNote)

    fun rows(): List<StoredNote>
}

/**
 * Edge: the notes of the screened calls. The notes stay on the phone (ADR 0003).
 * Each note holds the number, the start time, the decision name and a fixed reason label.
 * A note of the classifier also holds the outcome, the category, the probability and the slot values
 * (ADR 0008). It never holds a transcript or audio.
 */
class ScreeningNoteStore internal constructor(
    private val table: NoteTable,
) : NoteSaver {
    constructor(context: Context) : this(SqliteNoteTable(NoteDatabase(context.applicationContext)))

    override fun save(stored: StoredNote): Either<CallFilterError, Unit> =
        catching("note save") { table.insert(stored) }

    fun all(): Either<CallFilterError, List<StoredNote>> = catching("note read") { table.rows() }
}

private const val TABLE = "notes"
private const val DATABASE_VERSION = 2

internal const val COL_NUMBER = 0
internal const val COL_STARTED_AT = 1
internal const val COL_DECISION = 2
internal const val COL_REASON = 3

internal const val COL_OUTCOME = 4
internal const val COL_CATEGORY = 5
internal const val COL_CONFIDENCE = 6
internal const val COL_SLOT_NAME = 7
internal const val COL_SLOT_COMPANY = 8
internal const val COL_SLOT_REASON = 9
internal const val COL_SLOT_PARCEL = 10
internal const val COL_SLOT_CALLBACK_TIME = 11
internal const val COL_SLOT_CALLBACK_NUMBER = 12

internal val NOTE_COLUMNS: Array<String> =
    arrayOf(
        "number",
        "started_at",
        "decision",
        "reason",
        "outcome",
        "category",
        "confidence",
        "slot_name",
        "slot_company",
        "slot_reason",
        "slot_parcel",
        "slot_callback_time",
        "slot_callback_number",
    )

/** The SQL type of each column from [COL_OUTCOME] on. Only the confidence is a number. */
private fun contentColumnType(index: Int): String = if (index == COL_CONFIDENCE) "REAL" else "TEXT"

/** The statements that bring a database of version [oldVersion] to [newVersion]. Version 2 adds the content columns. */
internal fun upgradeStatements(
    oldVersion: Int,
    newVersion: Int,
): List<String> =
    if (oldVersion < newVersion) {
        (COL_OUTCOME until NOTE_COLUMNS.size).map { index ->
            "ALTER TABLE $TABLE ADD COLUMN ${NOTE_COLUMNS[index]} ${contentColumnType(index)}"
        }
    } else {
        emptyList()
    }

/**
 * Edge: the database file. It lives in the no-backup directory: Android does not back it up
 * and does not move it to another device, whatever the manifest of the host app says.
 */
internal class NoteDatabase(
    context: Context,
) : SQLiteOpenHelper(context, File(context.noBackupFilesDir, "screening_notes.db").path, null, DATABASE_VERSION) {
    override fun onCreate(db: SQLiteDatabase) =
        db.execSQL(
            "CREATE TABLE $TABLE (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, number TEXT NOT NULL, started_at INTEGER NOT NULL, " +
                "decision TEXT NOT NULL, reason TEXT NOT NULL, " +
                (COL_OUTCOME until NOTE_COLUMNS.size).joinToString(", ") { index ->
                    "${NOTE_COLUMNS[index]} ${contentColumnType(index)}"
                } + ")",
        )

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int,
    ) = upgradeStatements(oldVersion, newVersion).forEach(db::execSQL)
}

/** Edge: the SQLite rows. It has no branch of its own. */
internal class SqliteNoteTable(
    private val helper: SQLiteOpenHelper,
) : NoteTable {
    override fun insert(stored: StoredNote) {
        helper.writableDatabase.insertOrThrow(TABLE, null, valuesOf(stored))
    }

    override fun rows(): List<StoredNote> =
        helper.readableDatabase.query(TABLE, NOTE_COLUMNS, null, null, null, null, "started_at DESC").use(::rowsOf)
}

private fun valuesOf(stored: StoredNote): ContentValues =
    ContentValues().apply {
        put(NOTE_COLUMNS[COL_NUMBER], stored.key.number)
        put(NOTE_COLUMNS[COL_STARTED_AT], stored.key.startedAtMs)
        put(NOTE_COLUMNS[COL_DECISION], stored.note.decision.name)
        put(NOTE_COLUMNS[COL_REASON], stored.note.reasonLabel)
        contentCells(stored.note).forEachIndexed { offset, cell -> put(NOTE_COLUMNS[COL_OUTCOME + offset], cell) }
    }

/**
 * The values of the content columns, from [COL_OUTCOME] on, as text or null.
 * SQLite turns the probability back into a number.
 * A note with no content has only nulls.
 */
internal fun contentCells(note: ScreeningNote): List<String?> =
    note.content.fold({ List(NOTE_COLUMNS.size - COL_OUTCOME) { null } }) { content ->
        listOf(
            content.outcome.name,
            content.category.map { it.key }.getOrElse { null },
            content.confidence.map { it.toString() }.getOrElse { null },
        ) + slotCells(content.slots)
    }

private fun slotCells(slots: NoteSlots): List<String?> =
    listOf(
        slots.name,
        slots.company,
        slots.reason,
        slots.parcel,
        slots.callbackTime,
        slots.callbackNumber,
    ).map { slot -> slot.getOrElse { null } }

/** The notes in the rows of [cursor], in row order. A row with an unknown decision name is skipped. */
internal fun rowsOf(cursor: Cursor): List<StoredNote> =
    generateSequence { cursor.takeIf(Cursor::moveToNext) }.mapNotNull(::noteOfRow).toList()

private fun noteOfRow(cursor: Cursor): StoredNote? =
    noteDecisionOf(cursor.getString(COL_DECISION))
        .map { decision ->
            StoredNote(
                CallLogKey(cursor.getString(COL_NUMBER), cursor.getLong(COL_STARTED_AT)),
                ScreeningNote(decision, cursor.getString(COL_REASON), contentOfRow(cursor)),
            )
        }.getOrElse { null }

/** The content of a row. A row with no known outcome has none: the list shows the fixed note then. */
private fun contentOfRow(cursor: Cursor): Option<NoteContent> =
    cursor.textOrNone(COL_OUTCOME).flatMap(::callOutcomeOf).map { outcome ->
        NoteContent(
            outcome = outcome,
            category = cursor.textOrNone(COL_CATEGORY).flatMap(::categoryOfKey),
            confidence = if (cursor.isNull(COL_CONFIDENCE)) None else Some(cursor.getDouble(COL_CONFIDENCE)),
            slots =
                NoteSlots(
                    name = cursor.textOrNone(COL_SLOT_NAME),
                    company = cursor.textOrNone(COL_SLOT_COMPANY),
                    reason = cursor.textOrNone(COL_SLOT_REASON),
                    parcel = cursor.textOrNone(COL_SLOT_PARCEL),
                    callbackTime = cursor.textOrNone(COL_SLOT_CALLBACK_TIME),
                    callbackNumber = cursor.textOrNone(COL_SLOT_CALLBACK_NUMBER),
                ),
            heard = None,
        )
    }

private fun Cursor.textOrNone(column: Int): Option<String> = if (isNull(column)) None else Some(getString(column))

/**
 * The notes of one list refresh. The host loads them once with [load] and asks per row.
 * The text is empty when a call has no note.
 */
class ScreeningNotes internal constructor(
    private val notes: List<StoredNote>,
) {
    /** The note line of the call-log row with this number and start time, or an empty text. */
    fun lineFor(
        number: String,
        startedAtMs: Long,
    ): String = matchNote(CallLogKey(number, startedAtMs), notes).fold({ "" }, ::screeningNoteText)

    /** The detail lines of the call-log row with this number and start time, or an empty list. */
    fun detailFor(
        number: String,
        startedAtMs: Long,
    ): List<String> = matchNote(CallLogKey(number, startedAtMs), notes).fold({ emptyList() }, ::noteDetail)

    /** True when the engine dropped this call. The list then does not show it as a plain missed call. */
    fun droppedByFilter(
        number: String,
        startedAtMs: Long,
    ): Boolean = matchNote(CallLogKey(number, startedAtMs), notes).isSome(ScreeningNote::isDropped)

    companion object {
        /** No notes: the list before its first refresh. */
        val NONE: ScreeningNotes = ScreeningNotes(emptyList())

        /** Reads all notes. A failed read gives no notes: the list still shows. */
        fun load(context: Context): ScreeningNotes =
            ScreeningNotes(ScreeningNoteStore(context).all().getOrElse { emptyList() })
    }
}
