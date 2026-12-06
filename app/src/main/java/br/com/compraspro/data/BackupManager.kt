package br.com.compraspro.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.first
import android.util.Base64
import java.io.File
import java.util.UUID

class BackupManager(private val context: Context, private val dao: ComprasDao) {
    suspend fun export(uri: Uri) {
        val root = JSONObject().put("format", "compras-pro-backup").put("version", 1)
        val eventsJson = JSONArray()
        dao.observeEvents().first().forEach { event ->
            val e = JSONObject()
                .put("name", event.name).put("startDate", event.startDate).put("endDate", event.endDate)
                .put("projectedBeverages", event.projectedBeverages).put("projectedOther", event.projectedOther)
                .put("reportedBeverages", event.reportedBeverages ?: JSONObject.NULL)
                .put("reportedOther", event.reportedOther ?: JSONObject.NULL)
            val categoriesJson = JSONArray()
            dao.categories(event.id).forEach { category ->
                val c = JSONObject().put("name", category.name).put("sortOrder", category.sortOrder)
                val itemsJson = JSONArray()
                dao.items(category.id).forEach { item ->
                    itemsJson.put(JSONObject().put("name", item.name).put("quantity", item.quantity)
                        .put("note", item.note).put("sourceInfo", item.sourceInfo)
                        .put("unitPrice", item.unitPrice ?: JSONObject.NULL)
                        .put("totalPrice", item.totalPrice ?: JSONObject.NULL)
                        .put("checked", item.checked).put("sortOrder", item.sortOrder))
                }
                c.put("items", itemsJson); categoriesJson.put(c)
            }
            e.put("categories", categoriesJson)
            val entries = JSONArray()
            // Financial history is exported using a dedicated query in the DAO.
            dao.entriesSnapshot(event.id).forEach { entry ->
                entries.put(JSONObject().put("type", entry.type).put("amount", entry.amount).put("createdAt", entry.createdAt))
            }
            e.put("entries", entries)
            val attachments = JSONArray()
            dao.sourceFiles(event.id).forEach { source ->
                val sourceFile = File(context.filesDir, source.relativePath)
                val encoded = if (sourceFile.exists()) Base64.encodeToString(sourceFile.readBytes(), Base64.NO_WRAP) else JSONObject.NULL
                attachments.put(JSONObject().put("fileName", source.fileName).put("mimeType", source.mimeType).put("content", encoded))
            }
            e.put("sourceFiles", attachments)
            eventsJson.put(e)
        }
        root.put("events", eventsJson)
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(root.toString(2)) }
            ?: error("Não foi possível gravar o arquivo de backup.")
    }

    suspend fun restore(uri: Uri) {
        val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Não foi possível ler o backup.")
        val root = JSONObject(content)
        require(root.optString("format") == "compras-pro-backup") { "Este arquivo não é um backup Compras PRO." }
        val events = root.getJSONArray("events")
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val eventId = dao.insertEvent(EventEntity(
                name=e.optString("name"), startDate=e.optString("startDate"), endDate=e.optString("endDate"),
                projectedBeverages=e.optDouble("projectedBeverages"), projectedOther=e.optDouble("projectedOther"),
                reportedBeverages=e.optNullableDouble("reportedBeverages"), reportedOther=e.optNullableDouble("reportedOther")
            ))
            val cats=e.optJSONArray("categories") ?: JSONArray()
            for (j in 0 until cats.length()) {
                val c=cats.getJSONObject(j)
                val categoryId=dao.insertCategory(CategoryEntity(eventId=eventId,name=c.optString("name"),sortOrder=c.optInt("sortOrder")))
                val items=c.optJSONArray("items") ?: JSONArray()
                for (k in 0 until items.length()) {
                    val item=items.getJSONObject(k)
                    dao.insertItem(ItemEntity(categoryId=categoryId,name=item.optString("name"),quantity=item.optString("quantity"),
                        note=item.optString("note"),sourceInfo=item.optString("sourceInfo"),
                        unitPrice=item.optNullableDouble("unitPrice"),totalPrice=item.optNullableDouble("totalPrice"),
                        checked=item.optBoolean("checked"),sortOrder=item.optInt("sortOrder")))
                }
            }
            val entries=e.optJSONArray("entries") ?: JSONArray()
            for (j in 0 until entries.length()) {
                val entry=entries.getJSONObject(j)
                dao.insertEntry(FinancialEntryEntity(eventId=eventId,type=entry.optString("type"),amount=entry.optDouble("amount"),createdAt=entry.optLong("createdAt")))
            }
            val attachments=e.optJSONArray("sourceFiles") ?: JSONArray()
            for (j in 0 until attachments.length()) {
                val source=attachments.getJSONObject(j)
                if (!source.isNull("content")) {
                    val originalName=source.optString("fileName","arquivo").replace(Regex("[^A-Za-z0-9._-]"),"_")
                    val directory=File(context.filesDir,"imported_sources").apply { mkdirs() }
                    val target=File(directory,UUID.randomUUID().toString()+"_"+originalName)
                    target.writeBytes(Base64.decode(source.getString("content"),Base64.DEFAULT))
                    dao.insertSourceFile(SourceFileEntity(eventId=eventId,fileName=source.optString("fileName"),mimeType=source.optString("mimeType"),relativePath=target.relativeTo(context.filesDir).path))
                }
            }
        }
    }

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key)
}
