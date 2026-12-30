package com.noxmail.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * One temporary address known to this device.
 *
 * [isActive] marks membership of the Addresses workspace; every row (active or not) appears in
 * History. `expiresAtSeconds` is Unix epoch seconds exactly as returned by NoxFake.
 */
@Entity(tableName = "addresses")
data class AddressEntity(
    @PrimaryKey val email: String,
    val createdAtMillis: Long,
    val expiresAtSeconds: Long?,
    val sessionTtlSeconds: Long?,
    val isActive: Boolean,
    val apiExpired: Boolean,
    val tgOwned: Boolean,
    val lastCheckedAtMillis: Long?,
    val lastSelectedAtMillis: Long?,
)

@Database(
    entities = [AddressEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class NoxDatabase : RoomDatabase() {

    abstract fun addressDao(): AddressDao

    companion object {
        private const val DATABASE_NAME = "noxmail.db"

        fun build(context: Context): NoxDatabase = Room.databaseBuilder(
            context.applicationContext,
            NoxDatabase::class.java,
            DATABASE_NAME,
        ).build()
    }
}
