package com.oinky.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import com.oinky.core.Category
import com.oinky.core.Frequency
import com.oinky.core.RecurringMode
import com.oinky.core.TxnType
import kotlinx.coroutines.flow.Flow

class Converters {
    @TypeConverter fun txnType(v: TxnType): String = v.name
    @TypeConverter fun txnType(v: String): TxnType = TxnType.valueOf(v)
    @TypeConverter fun category(v: Category): String = v.name
    @TypeConverter fun category(v: String): Category = Category.fromName(v)
    @TypeConverter fun frequency(v: Frequency): String = v.name
    @TypeConverter fun frequency(v: String): Frequency = Frequency.valueOf(v)
    @TypeConverter fun mode(v: RecurringMode): String = v.name
    @TypeConverter fun mode(v: String): RecurringMode = RecurringMode.valueOf(v)
}

@Dao
interface DayDao {
    @Query("SELECT * FROM day_entries ORDER BY epochDay")
    suspend fun all(): List<DayEntry>

    @Query("SELECT * FROM day_entries WHERE epochDay BETWEEN :from AND :to")
    fun observeRange(from: Long, to: Long): Flow<List<DayEntry>>

    @Query("SELECT * FROM day_entries WHERE epochDay = :day")
    fun observe(day: Long): Flow<DayEntry?>

    @Query("SELECT * FROM day_entries WHERE epochDay = :day")
    suspend fun get(day: Long): DayEntry?

    @Query("SELECT * FROM day_entries WHERE epochDay BETWEEN :from AND :to")
    suspend fun range(from: Long, to: Long): List<DayEntry>

    @Upsert suspend fun upsert(entry: DayEntry)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE epochDay = :day ORDER BY createdAt")
    fun observeDay(day: Long): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE epochDay BETWEEN :from AND :to ORDER BY createdAt")
    fun observeRange(from: Long, to: Long): Flow<List<PhotoEntity>>

    @Insert suspend fun insert(photo: PhotoEntity): Long
    @Delete suspend fun delete(photo: PhotoEntity)
}

@Dao
interface TxnDao {
    @Query("SELECT * FROM transactions WHERE epochDay BETWEEN :from AND :to ORDER BY epochDay, createdAt")
    fun observeRange(from: Long, to: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM transactions WHERE epochDay = :day ORDER BY createdAt")
    fun observeDay(day: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM transactions WHERE epochDay BETWEEN :from AND :to")
    suspend fun range(from: Long, to: Long): List<TxnEntity>

    @Query("SELECT * FROM transactions WHERE epochDay >= :from")
    suspend fun since(from: Long): List<TxnEntity>

    @Query("SELECT * FROM transactions")
    suspend fun all(): List<TxnEntity>

    @Query("SELECT * FROM transactions WHERE converted = 0")
    suspend fun unconverted(): List<TxnEntity>

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TxnEntity?

    @Insert suspend fun insert(txn: TxnEntity): Long
    @Update suspend fun update(txn: TxnEntity)
    @Update suspend fun updateAll(txns: List<TxnEntity>)
    @Delete suspend fun delete(txn: TxnEntity)
}

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY startEpochDay DESC")
    fun observeAll(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips")
    suspend fun all(): List<TripEntity>

    @Query("SELECT * FROM trips WHERE id = :id")
    fun observe(id: Long): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun get(id: Long): TripEntity?

    @Query("SELECT * FROM trips WHERE :day BETWEEN startEpochDay AND endEpochDay ORDER BY startEpochDay DESC LIMIT 1")
    suspend fun covering(day: Long): TripEntity?

    @Query("SELECT * FROM trips WHERE :day BETWEEN startEpochDay AND endEpochDay ORDER BY startEpochDay DESC LIMIT 1")
    fun observeCovering(day: Long): Flow<TripEntity?>

    @Insert suspend fun insert(trip: TripEntity): Long
    @Update suspend fun update(trip: TripEntity)
    @Delete suspend fun delete(trip: TripEntity)

    @Query("SELECT * FROM trip_places ORDER BY createdAt")
    fun observeAllPlaces(): Flow<List<TripPlaceEntity>>

    @Query("SELECT * FROM trip_places WHERE tripId = :tripId ORDER BY createdAt")
    fun observePlaces(tripId: Long): Flow<List<TripPlaceEntity>>

    @Insert suspend fun insertPlace(place: TripPlaceEntity): Long
    @Delete suspend fun deletePlace(place: TripPlaceEntity)

    @Query("DELETE FROM trip_places WHERE tripId = :tripId")
    suspend fun deletePlacesOf(tripId: Long)

    /** Link untagged entries inside the trip dates, and release entries that fell outside them. */
    @Query("UPDATE transactions SET tripId = :tripId WHERE tripId IS NULL AND epochDay BETWEEN :from AND :to")
    suspend fun claimTxns(tripId: Long, from: Long, to: Long)

    /**
     * When a trip's dates change, release entries that were linked only because they fell inside
     * the old dates and now fall outside. Entries outside the old dates were linked by hand
     * (flights, hotels booked ahead) and stay linked.
     */
    @Query(
        "UPDATE transactions SET tripId = NULL WHERE tripId = :tripId " +
            "AND epochDay BETWEEN :oldFrom AND :oldTo AND (epochDay < :from OR epochDay > :to)",
    )
    suspend fun releaseDateLinkedOutside(tripId: Long, oldFrom: Long, oldTo: Long, from: Long, to: Long)

    /** Expenses around a trip that could be bookings for it: unlinked, or already linked to it. */
    @Query(
        "SELECT * FROM transactions WHERE type = 'EXPENSE' AND (tripId IS NULL OR tripId = :tripId) " +
            "AND epochDay BETWEEN :from AND :to AND (epochDay < :tripFrom OR epochDay > :tripTo) " +
            "ORDER BY epochDay DESC",
    )
    suspend fun bookingCandidates(tripId: Long, from: Long, to: Long, tripFrom: Long, tripTo: Long): List<TxnEntity>

    @Query("UPDATE transactions SET tripId = :tripId WHERE id IN (:ids)")
    suspend fun linkTxns(tripId: Long, ids: List<Long>)

    @Query("UPDATE transactions SET tripId = NULL WHERE tripId = :tripId AND id IN (:ids)")
    suspend fun unlinkTxns(tripId: Long, ids: List<Long>)

    @Query("UPDATE transactions SET tripId = NULL WHERE tripId = :tripId")
    suspend fun releaseAllTxns(tripId: Long)

    @Query("SELECT * FROM transactions WHERE tripId = :tripId ORDER BY epochDay, createdAt")
    fun observeTxns(tripId: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM transactions WHERE tripId IS NOT NULL")
    fun observeAllTripTxns(): Flow<List<TxnEntity>>

    // ---- Per-day currencies ----

    @Query("SELECT * FROM trip_day_currencies WHERE tripId = :tripId ORDER BY epochDay")
    fun observeDayCurrencies(tripId: Long): Flow<List<TripDayCurrencyEntity>>

    @Query("SELECT currency FROM trip_day_currencies WHERE tripId = :tripId AND epochDay = :day")
    suspend fun dayCurrency(tripId: Long, day: Long): String?

    @Query("SELECT currency FROM trip_day_currencies WHERE tripId = :tripId AND epochDay = :day")
    fun observeDayCurrency(tripId: Long, day: Long): Flow<String?>

    @Query("DELETE FROM trip_day_currencies WHERE tripId = :tripId")
    suspend fun clearDayCurrencies(tripId: Long)

    @Query("DELETE FROM trip_day_currencies WHERE tripId = :tripId AND (epochDay < :from OR epochDay > :to)")
    suspend fun pruneDayCurrencies(tripId: Long, from: Long, to: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDayCurrencies(rows: List<TripDayCurrencyEntity>)
}

@Dao
interface StickerDao {
    @Query("SELECT * FROM stickers ORDER BY createdAt DESC")
    fun observeLibrary(): Flow<List<StickerEntity>>

    @Insert suspend fun insert(sticker: StickerEntity): Long
    @Delete suspend fun delete(sticker: StickerEntity)

    @Query(
        "SELECT ds.id, ds.epochDay, ds.stickerId, ds.rotation, s.path FROM day_stickers ds " +
            "JOIN stickers s ON s.id = ds.stickerId WHERE ds.epochDay BETWEEN :from AND :to ORDER BY ds.createdAt",
    )
    fun observeDayStickers(from: Long, to: Long): Flow<List<DaySticker>>

    @Insert suspend fun stick(daySticker: DayStickerEntity): Long

    @Query("DELETE FROM day_stickers WHERE id = :id")
    suspend fun unstick(id: Long)

    @Query("DELETE FROM day_stickers WHERE stickerId = :stickerId")
    suspend fun unstickEverywhere(stickerId: Long)
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring_rules ORDER BY active DESC, name")
    fun observeAll(): Flow<List<RecurringEntity>>

    @Query("SELECT * FROM recurring_rules WHERE active = 1")
    suspend fun active(): List<RecurringEntity>

    @Query("SELECT * FROM recurring_rules WHERE id = :id")
    suspend fun get(id: Long): RecurringEntity?

    @Insert suspend fun insert(rule: RecurringEntity): Long
    @Update suspend fun update(rule: RecurringEntity)
    @Delete suspend fun delete(rule: RecurringEntity)
}

@Dao
interface RateDao {
    @Query("SELECT * FROM rates")
    suspend fun all(): List<RateEntity>

    @Query("SELECT * FROM rates")
    fun observeAll(): Flow<List<RateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(rates: List<RateEntity>)
}

@Dao
interface CategoryRuleDao {
    @Query("SELECT * FROM category_rules")
    suspend fun all(): List<CategoryRule>

    @Upsert suspend fun upsert(rule: CategoryRule)
}

@Database(
    entities = [
        DayEntry::class, PhotoEntity::class, TxnEntity::class, RecurringEntity::class,
        RateEntity::class, CategoryRule::class, TripEntity::class, TripPlaceEntity::class,
        StickerEntity::class, DayStickerEntity::class, TripDayCurrencyEntity::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
    // 2 -> 3 only adds trip_day_currencies; Room derives it from app/schemas/…/2.json.
    autoMigrations = [AutoMigration(from = 2, to = 3)],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun days(): DayDao
    abstract fun photos(): PhotoDao
    abstract fun txns(): TxnDao
    abstract fun recurring(): RecurringDao
    abstract fun rates(): RateDao
    abstract fun categoryRules(): CategoryRuleDao
    abstract fun trips(): TripDao
    abstract fun stickers(): StickerDao

    companion object {
        /** Bump with a Migration whenever an entity changes; backups record it too. */
        const val VERSION = 3
        const val FILE_NAME = "oinky.db"

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
