package com.noxmail.data.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AddressDao {

    /** Every address ever generated on this device, newest first. Drives the History screen. */
    @Query("SELECT * FROM addresses ORDER BY createdAtMillis DESC, email ASC")
    fun observeAll(): Flow<List<AddressEntity>>

    /** Addresses currently kept in the Addresses workspace, most recently selected first. */
    @Query(
        "SELECT * FROM addresses WHERE isActive = 1 " +
            "ORDER BY (lastSelectedAtMillis IS NULL), lastSelectedAtMillis DESC, createdAtMillis DESC, email ASC",
    )
    fun observeActive(): Flow<List<AddressEntity>>

    @Query("SELECT * FROM addresses ORDER BY createdAtMillis DESC, email ASC")
    suspend fun getAll(): List<AddressEntity>

    @Query(
        "SELECT * FROM addresses WHERE isActive = 1 " +
            "ORDER BY (lastSelectedAtMillis IS NULL), lastSelectedAtMillis DESC, createdAtMillis DESC, email ASC",
    )
    suspend fun getActive(): List<AddressEntity>

    @Query("SELECT * FROM addresses WHERE email = :email LIMIT 1")
    suspend fun getByEmail(email: String): AddressEntity?

    @Upsert
    suspend fun upsert(address: AddressEntity)

    @Upsert
    suspend fun upsertAll(addresses: List<AddressEntity>)

    @Query("DELETE FROM addresses WHERE email = :email")
    suspend fun deleteByEmail(email: String)

    @Query("DELETE FROM addresses")
    suspend fun deleteAll()
}
