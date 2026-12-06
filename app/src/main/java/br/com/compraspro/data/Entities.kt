package br.com.compraspro.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startDate: String = "",
    val endDate: String = "",
    val projectedBeverages: Double = 0.0,
    val projectedOther: Double = 0.0,
    val reportedBeverages: Double? = null,
    val reportedOther: Double? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "categories", foreignKeys = [ForeignKey(entity = EventEntity::class, parentColumns = ["id"], childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)], indices = [Index("eventId")])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val name: String,
    val sortOrder: Int = 0,
    val expanded: Boolean = false
)

@Entity(tableName = "items", foreignKeys = [ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE)], indices = [Index("categoryId")])
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val name: String,
    val quantity: String = "",
    val note: String = "",
    val sourceInfo: String = "",
    val unitPrice: Double? = null,
    val totalPrice: Double? = null,
    val checked: Boolean = false,
    val sortOrder: Int = 0
)

@Entity(tableName = "financial_entries", foreignKeys = [ForeignKey(entity = EventEntity::class, parentColumns = ["id"], childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)], indices = [Index("eventId")])
data class FinancialEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val type: String,
    val amount: Double,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "source_files", foreignKeys = [ForeignKey(entity = EventEntity::class, parentColumns = ["id"], childColumns = ["eventId"], onDelete = ForeignKey.CASCADE)], indices = [Index("eventId")])
data class SourceFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventId: Long,
    val fileName: String,
    val mimeType: String,
    val relativePath: String,
    val createdAt: Long = System.currentTimeMillis()
)
