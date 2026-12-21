package com.example.finora.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "allowances")
data class AllowanceEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    /*
     * Stable identity for one allowance cycle.
     *
     * Room's auto-generated integer `id` is device-local and may
     * change after restore/reinstall, so it must not be used as the
     * Firestore history document ID.
     */
    @ColumnInfo(defaultValue = "")
    val cycleId: String =
        UUID.randomUUID().toString(),

    val userId: String,

    val allowanceAmount: Double,

    val remainingAllowance: Double,

    val allowanceCycle: String,

    val cycleStartDate: Long =
        System.currentTimeMillis(),

    val cycleEndDate: Long =
        System.currentTimeMillis(),

    // "Student" or "Provider"
    val setBy: String = "Student",

    // UID of the account that created/assigned the allowance.
    val setByUserId: String = "",

    // False when Provider set the total/cycle and Student still needs
    // to divide it between Essential and Non-Essential.
    val categoryAllocationConfigured: Boolean = true,

    val essentialBudget: Double = 0.0,

    val nonEssentialBudget: Double = 0.0,

    val allocationMethod: String = "Amount",

    val isSynced: Boolean = false,

    val createdAt: Long =
        System.currentTimeMillis(),

    val updatedAt: Long =
        System.currentTimeMillis()
)
