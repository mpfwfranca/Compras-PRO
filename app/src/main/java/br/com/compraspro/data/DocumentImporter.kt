package br.com.compraspro.data

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.PDFTextStripperByArea
import android.graphics.RectF
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.text.Normalizer

class DocumentImporter(private val context: Context) {
    suspend fun readMany(uris: List<Uri>): ImportedDocument {
        require(uris.isNotEmpty()) { "Selecione pelo menos um arquivo." }
        val documents = uris.map { read(it) }
        return ImportedDocument(
            sourceName = documents.joinToString(" + ") { it.sourceName },
            categories = documents.flatMap { it.categories },
            documentTotal = if (documents.size == 1) documents.first().documentTotal else null,
            warnings = documents.flatMap { it.warnings } + if (documents.size > 1) listOf("Os arquivos foram combinados em um único evento. Confira os totais de cada documento na origem.") else emptyList(),
            reportedBeverages = documents.firstOrNull { norm(it.sourceName).contains("bebida") || it.categories.any { c -> norm(c.name) == "bebidas" } }?.documentTotal,
            reportedOther = documents.firstOrNull { !(norm(it.sourceName).contains("bebida") || it.categories.any { c -> norm(c.name) == "bebidas" }) }?.documentTotal
        )
    }

    suspend fun read(uri: Uri): ImportedDocument {
        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else "Documento"
        } ?: "Documento"
        val mime = context.contentResolver.getType(uri).orEmpty()
        val raw = when {
            mime == "application/pdf" || name.endsWith(".pdf", true) -> readPdf(uri)
            mime.startsWith("image/") || listOf(".jpg",".jpeg",".png",".webp",".bmp").any { name.endsWith(it,true) } -> readImage(uri)
            else -> throw IllegalArgumentException("Formato recebido ($mime) ainda não possui leitor automático. Use PDF ou imagem.")
        }
        return parseText(name, raw)
    }

    private suspend fun readPdf(uri: Uri): String {
        PDFBoxResourceLoader.init(context)
        val input = context.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o PDF.")
        input.use { stream ->
            PDDocument.load(stream).use { doc ->
                // O PDF de compras possui duas colunas na terceira página:
                // limpeza à esquerda e farmácia à direita. Extrair por região evita
                // misturar os produtos das duas listas, como ocorre na leitura linear.
                if (doc.numberOfPages >= 3) {
                    val firstPages = PDFTextStripper().apply {
                        startPage = 1
                        endPage = doc.numberOfPages - 1
                    }.getText(doc)
                    val page = doc.getPage(2)
                    val columns = PDFTextStripperByArea().apply {
                        setSortByPosition(true)
                        addRegion("limpeza", RectF(50f, 63f, 320f, 280f))
                        addRegion("farmacia", RectF(320f, 63f, 770f, 280f))
                        extractRegions(page)
                    }
                    val cleaning = columns.getTextForRegion("limpeza")
                    val pharmacy = columns.getTextForRegion("farmacia")
                    if (cleaning.isNotBlank() || pharmacy.isNotBlank()) {
                        return firstPages + "\nLIMPEZA E DESCARTÁVEIS\n" + cleaning +
                            "\nFARMÁCIA\n" + pharmacy
                    }
                }
                val extracted = PDFTextStripper().getText(doc)
                if (extracted.isNotBlank()) return extracted
                val renderer = PDFRenderer(doc)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val pages = mutableListOf<String>()
                for (page in 0 until doc.numberOfPages) {
                    val bitmap = renderer.renderImage(page, 2.0f)
                    pages += recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text
                    bitmap.recycle()
                }
                return pages.joinToString("\n")
            }
        }
    }

    private suspend fun readImage(uri: Uri): String {
        val image = InputImage.fromFilePath(context, uri)
        return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image).await().text
    }

    private fun parseText(source: String, raw: String): ImportedDocument {
        val warnings = mutableListOf<String>()
        val categories = linkedMapOf<String, MutableList<ImportedItem>>()
        var current = if (norm(source).contains("bebida")) "Bebidas" else "Itens para revisar"
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val known = listOf("Bebidas","Hortifruti","Açougue e Peixaria","Frios, Laticínios e Ovos","Padaria e Confeitaria","Congelados","Mercearia Salgada, Grãos e Massas","Molhos, Azeites, Conservas e Temperos","Mercearia Doce, Matinais e Petiscos","Serviços / Extras","Limpeza e Descartáveis","Farmácia")
        var documentTotal: Double? = null
        lines.forEach { line ->
            val normalized = norm(line)
            if (normalized.startsWith("total") || normalized.contains("valor total")) {
                documentTotal = Regex("""[0-9]{1,3}(?:\.[0-9]{3})*,[0-9]{2}|[0-9]+,[0-9]{2}""")
                    .findAll(line).lastOrNull()?.value?.replace(".","")?.replace(",",".")?.toDoubleOrNull()
            }
            val observationMatch = Regex("""(?i)\bOBS\.?\s*[:\-]\s*(.+)$""").find(line)
            if (normalized.startsWith("obs") && categories[current]?.isNotEmpty() == true) {
                val list = categories[current]!!
                val last = list.last()
                list[list.lastIndex] = last.copy(note=observationMatch?.groupValues?.get(1) ?: line.substringAfter(":").trim())
            }
            val category = known.firstOrNull { norm(it) == normalized || normalized.contains(norm(it)) && normalized.length < 65 }
            val pharmacyWords = listOf("farmacia","medicamento","dipirona","paracetamol","curativo","gaze","esparadrapo","termometro","soro fisiologico","algodao","antisseptico","bandagem")
            val pharmacyLine = pharmacyWords.any { normalized.contains(norm(it)) }
            if (category != null) {
                current = category
                categories.getOrPut(current) { mutableListOf() }
            } else {
                val money = Regex("""R?\$?\s*([0-9]{1,3}(?:\.[0-9]{3})*,[0-9]{2}|[0-9]+,[0-9]{2})""").findAll(line).mapNotNull { it.groupValues[1].replace(".","").replace(",",".").toDoubleOrNull() }.toList()
                val quantity = Regex("""\b\d+(?:[,.]\d+)?\s*(?:un|und|kg|g|l|ml|pct|pct\.|cx|fd|sc|dz|bdj|pct|pac|lt)\b""", RegexOption.IGNORE_CASE).find(line)?.value.orEmpty()
                val productLine = if (observationMatch != null) line.substring(0, observationMatch.range.first).trim() else line
                val clean = productLine.replace(Regex("""R?\$?\s*[0-9.]+,[0-9]{2}"""), "").replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '•')
                if (!normalized.startsWith("total") && !normalized.startsWith("obs") && !normalized.startsWith("remedios") && normalized != "soma" && clean.length >= 3 && clean.any { it.isLetter() }) {
                    val targetCategory = if (current == "Limpeza e Descartáveis" && pharmacyLine) "Farmácia" else current
                    categories.getOrPut(targetCategory) { mutableListOf() }.add(
                        ImportedItem(clean, quantity, note=observationMatch?.groupValues?.get(1).orEmpty(), unitPrice=if(money.size>1) money.first() else null, totalPrice=money.lastOrNull(), needsReview=money.isEmpty() || quantity.isBlank())
                    )
                }
            }
        }
        if (categories.isEmpty()) warnings += "Não foi possível identificar categorias automaticamente. Revise os itens antes de importar."
        if (current == "Itens para revisar") warnings += "O documento não apresentou títulos de categoria reconhecidos. Os itens foram agrupados para revisão."
        if (categories.values.flatten().any { it.needsReview }) warnings += "Há linhas com quantidade ou preço não reconhecidos. Confira os itens destacados na prévia."
        val calculatedTotal = categories.values.flatten().sumOf { it.totalPrice ?: 0.0 }
        if (documentTotal != null && calculatedTotal > 0.0 && kotlin.math.abs(documentTotal - calculatedTotal) > 0.01) {
            warnings += "O total informado no documento (" + documentTotal + ") difere da soma calculada dos itens (" + calculatedTotal + "). O valor original foi preservado para conferência."
        }
        return ImportedDocument(source, categories.map { ImportedCategory(it.key, it.value.sortedBy { item -> item.name.lowercase() }) }, documentTotal=documentTotal, warnings=warnings)
    }

    private fun norm(value: String) = Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
}
