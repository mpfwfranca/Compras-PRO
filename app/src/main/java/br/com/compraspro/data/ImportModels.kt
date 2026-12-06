package br.com.compraspro.data

data class ImportedDocument(
    val sourceName: String,
    val categories: List<ImportedCategory>,
    val documentTotal: Double? = null,
    val warnings: List<String> = emptyList(),
    val reportedBeverages: Double? = null,
    val reportedOther: Double? = null
)
data class ImportedCategory(val name: String, val items: List<ImportedItem>)
data class ImportedItem(
    val name: String,
    val quantity: String = "",
    val note: String = "",
    val sourceInfo: String = "",
    val unitPrice: Double? = null,
    val totalPrice: Double? = null,
    val needsReview: Boolean = false
)
