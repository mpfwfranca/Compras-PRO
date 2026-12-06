package br.com.compraspro.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface ComprasDao {
    @Query("SELECT * FROM events ORDER BY createdAt DESC, id DESC")
    fun observeEvents(): Flow<List<EventEntity>>
    @Query("SELECT * FROM events WHERE id=:id")
    suspend fun event(id: Long): EventEntity?
    @Insert suspend fun insertEvent(value: EventEntity): Long
    @Update suspend fun updateEvent(value: EventEntity)
    @Query("DELETE FROM events WHERE id=:id") suspend fun deleteEvent(id: Long)

    @Query("SELECT * FROM categories WHERE eventId=:eventId ORDER BY sortOrder, name COLLATE NOCASE")
    fun observeCategories(eventId: Long): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE eventId=:eventId ORDER BY sortOrder, name COLLATE NOCASE")
    suspend fun categories(eventId: Long): List<CategoryEntity>
    @Insert suspend fun insertCategory(value: CategoryEntity): Long
    @Update suspend fun updateCategory(value: CategoryEntity)
    @Query("DELETE FROM categories WHERE id=:id") suspend fun deleteCategory(id: Long)

    @Query("SELECT * FROM items WHERE categoryId=:categoryId ORDER BY sortOrder, name COLLATE NOCASE")
    fun observeItems(categoryId: Long): Flow<List<ItemEntity>>
    @Query("SELECT * FROM items WHERE categoryId=:categoryId ORDER BY sortOrder, name COLLATE NOCASE")
    suspend fun items(categoryId: Long): List<ItemEntity>
    @Query("SELECT * FROM items WHERE categoryId IN (SELECT id FROM categories WHERE eventId=:eventId) AND name LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE")
    fun searchItems(eventId: Long, query: String): Flow<List<ItemEntity>>
    @Insert suspend fun insertItem(value: ItemEntity): Long
    @Update suspend fun updateItem(value: ItemEntity)
    @Query("DELETE FROM items WHERE id=:id") suspend fun deleteItem(id: Long)
    @Query("SELECT COUNT(*) FROM items WHERE categoryId=:categoryId") suspend fun itemCount(categoryId: Long): Int
    @Query("SELECT COUNT(*) FROM items WHERE categoryId=:categoryId AND checked=1") suspend fun checkedCount(categoryId: Long): Int
    @Query("SELECT COUNT(*) FROM items WHERE categoryId IN (SELECT id FROM categories WHERE eventId=:eventId)") suspend fun eventItemCount(eventId: Long): Int
    @Query("SELECT COUNT(*) FROM items WHERE categoryId IN (SELECT id FROM categories WHERE eventId=:eventId)")
    fun observeEventItemCount(eventId: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM items WHERE checked=1 AND categoryId IN (SELECT id FROM categories WHERE eventId=:eventId)")
    fun observeEventCheckedCount(eventId: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM items WHERE checked=1 AND categoryId IN (SELECT id FROM categories WHERE eventId=:eventId)") suspend fun eventCheckedCount(eventId: Long): Int

    @Query("SELECT * FROM financial_entries WHERE eventId=:eventId ORDER BY createdAt, id")
    suspend fun entriesSnapshot(eventId: Long): List<FinancialEntryEntity>
    @Query("SELECT * FROM financial_entries WHERE eventId=:eventId ORDER BY createdAt, id")
    fun observeEntries(eventId: Long): Flow<List<FinancialEntryEntity>>
    @Query("SELECT COALESCE(SUM(amount),0) FROM financial_entries WHERE eventId=:eventId AND type=:type")
    fun observeTotal(eventId: Long, type: String): Flow<Double>
    @Insert suspend fun insertEntry(value: FinancialEntryEntity): Long

    @Query("SELECT * FROM source_files WHERE eventId=:eventId ORDER BY createdAt, id")
    suspend fun sourceFiles(eventId: Long): List<SourceFileEntity>
    @Insert suspend fun insertSourceFile(value: SourceFileEntity): Long
    @Update suspend fun updateEntry(value: FinancialEntryEntity)
    @Query("DELETE FROM financial_entries WHERE id=:id") suspend fun deleteEntry(id: Long)

    @Transaction
    suspend fun duplicateEvent(sourceId: Long, newName: String, start: String, end: String): Long {
        val source = event(sourceId) ?: return -1
        val newId = insertEvent(source.copy(id=0, name=newName, startDate=start, endDate=end, createdAt=System.currentTimeMillis(), reportedBeverages=null, reportedOther=null))
        categories(sourceId).forEach { oldCategory ->
            val newCategoryId = insertCategory(oldCategory.copy(id=0, eventId=newId, expanded=false))
            items(oldCategory.id).forEach { oldItem ->
                insertItem(oldItem.copy(id=0, categoryId=newCategoryId, checked=false))
            }
        }
        return newId
    }
}

@Database(entities=[EventEntity::class, CategoryEntity::class, ItemEntity::class, FinancialEntryEntity::class, SourceFileEntity::class], version=2, exportSchema=false)
abstract class ComprasDatabase : RoomDatabase() {
    abstract fun dao(): ComprasDao
    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS source_files (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, eventId INTEGER NOT NULL, fileName TEXT NOT NULL, mimeType TEXT NOT NULL, relativePath TEXT NOT NULL, createdAt INTEGER NOT NULL, FOREIGN KEY(eventId) REFERENCES events(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_source_files_eventId ON source_files(eventId)")
            }
        }
        @Volatile private var INSTANCE: ComprasDatabase? = null
        fun get(context: android.content.Context): ComprasDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext, ComprasDatabase::class.java, "compras-pro.db")
                    .addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
