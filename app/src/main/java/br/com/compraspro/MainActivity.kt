package br.com.compraspro

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import br.com.compraspro.data.*
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.io.File
import java.util.UUID
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ComprasProApp() }
    }
}

private data class PendingSourceFile(val fileName: String, val mimeType: String, val relativePath: String)

private fun brl(value: Double) = NumberFormat.getCurrencyInstance(Locale("pt","BR")).format(value)
private fun parseMoney(value: String): Double? = value.trim().replace("R$","").replace(" ","").let {
    if (it.contains(",")) it.replace(".","").replace(",",".").toDoubleOrNull() else it.toDoubleOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComprasProApp() {
    val context= LocalContext.current
    val db= remember { ComprasDatabase.get(context) }
    val dao=db.dao()
    val scope= rememberCoroutineScope()
    val events by dao.observeEvents().collectAsState(initial= emptyList())
    var current by remember { mutableStateOf<EventEntity?>(null) }
    var categories by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var dialog by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var dateStart by remember { mutableStateOf("") }
    var dateEnd by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var projectedBeverages by remember { mutableStateOf("") }
    var projectedOther by remember { mutableStateOf("") }
    var categoryTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var itemTarget by remember { mutableStateOf<ItemEntity?>(null) }
    var search by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var sourceInfo by remember { mutableStateOf("") }
    var unitPrice by remember { mutableStateOf("") }
    var totalPrice by remember { mutableStateOf("") }
    var entryTarget by remember { mutableStateOf<FinancialEntryEntity?>(null) }
    var entryTypeEdit by remember { mutableStateOf("OUTRAS") }
    var financeType by remember { mutableStateOf("OUTRAS") }
    var pending by remember { mutableStateOf<ImportedDocument?>(null) }
    var previewCategories by remember { mutableStateOf<List<ImportedCategory>>(emptyList()) }
    var pendingSourceFiles by remember { mutableStateOf<List<PendingSourceFile>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    var draggedCategoryId by remember { mutableStateOf<Long?>(null) }
    var draggedItemId by remember { mutableStateOf<Long?>(null) }
    val importer= remember { DocumentImporter(context) }

    val chooseFile= rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if(uris.isNotEmpty()) scope.launch {
            try {
                val doc=importer.readMany(uris)
                val archiveDir=File(context.filesDir,"imported_sources").apply { mkdirs() }
                pendingSourceFiles=uris.map { uri ->
                    val displayName=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor -> if(cursor.moveToFirst()) cursor.getString(0) else "documento" } ?: "documento"
                    val safeName=displayName.replace(Regex("[^A-Za-z0-9._-]"),"_")
                    val target=File(archiveDir,UUID.randomUUID().toString()+"_"+safeName)
                    context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } } ?: error("Não foi possível arquivar "+displayName)
                    PendingSourceFile(displayName,context.contentResolver.getType(uri).orEmpty(),target.relativeTo(context.filesDir).path)
                }
                pending=doc; previewCategories=doc.categories; dialog="preview"
            }
            catch(e:Exception) { error=e.message ?: "Não foi possível ler o arquivo." }
        }
    }
    val exportBackup= rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri!=null) scope.launch { try { BackupManager(context,dao).export(uri);error="Backup exportado." } catch(e:Exception) { error=e.message } }
    }
    val restoreBackup= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch { try { BackupManager(context,dao).restore(uri);error="Backup restaurado. Os eventos foram adicionados." } catch(e:Exception) { error=e.message } }
    }

    MaterialTheme {
        Scaffold(topBar={
            TopAppBar(
                title={ Text(current?.name ?: "Compras PRO",fontWeight=FontWeight.Bold) },
                navigationIcon={ if(current!=null) IconButton(onClick={current=null}) { Icon(Icons.Default.ArrowBack,"Voltar") } },
                actions={
                    if(current==null) {
                        IconButton(onClick={exportBackup.launch("compras-pro-backup.json")}) { Icon(Icons.Default.FileUpload,"Exportar backup") }
                        IconButton(onClick={restoreBackup.launch(arrayOf("application/json","text/*"))}) { Icon(Icons.Default.FileDownload,"Restaurar backup") }
                    }
                }
            )
        }) { padding ->
            if(current==null) {
                Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Button(onClick={chooseFile.launch(arrayOf("*/*"))}) { Icon(Icons.Default.Add,null);Text("Nova lista") }
                        OutlinedButton(onClick={dialog="newEvent";name=""}) { Text("Criar evento") }
                    }
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        items(events,key={it.id}) { event ->
                            val beverageFinal by dao.observeTotal(event.id,"BEBIDAS").collectAsState(initial=0.0)
                            val otherFinal by dao.observeTotal(event.id,"OUTRAS").collectAsState(initial=0.0)
                            val itemCount by dao.observeEventItemCount(event.id).collectAsState(initial=0)
                            val checkedCount by dao.observeEventCheckedCount(event.id).collectAsState(initial=0)
                            val finishedByDate = event.endDate.split("/").let { parts -> parts.size==3 && runCatching { java.time.LocalDate.of(parts[2].toInt(),parts[1].toInt(),parts[0].toInt()).isBefore(java.time.LocalDate.now()) }.getOrDefault(false) }
                            val status = if ((itemCount > 0 && checkedCount == itemCount) || finishedByDate) "Concluída" else "Em andamento"
                            Card(Modifier.fillMaxWidth().clickable { current=event }) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                        Text(event.name,Modifier.weight(1f),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                                        Text(status,style=MaterialTheme.typography.labelSmall,color=if(status=="Concluída") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
                                    }
                                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Text("☑ "+checkedCount.toString()+"/"+itemCount.toString(),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall); IconButton(onClick={current=event;dialog="deleteEvent"}) { Icon(Icons.Default.Delete,"Excluir evento") } }
                                    Text("Bebidas previstas: "+brl(event.projectedBeverages),style=MaterialTheme.typography.bodySmall)
                                    TextButton(onClick={current=event;financeType="BEBIDAS";amount="";dialog="finance"},contentPadding=PaddingValues(0.dp)) { Text("Bebidas final: "+brl(beverageFinal),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Bold) }
                                    Text("Outras previstas: "+brl(event.projectedOther),style=MaterialTheme.typography.bodySmall)
                                    if(event.reportedBeverages!=null) Text("Total informado (bebidas): "+brl(event.reportedBeverages),style=MaterialTheme.typography.labelSmall)
                                    if(event.reportedOther!=null) Text("Total informado (outras): "+brl(event.reportedOther),style=MaterialTheme.typography.labelSmall)
                                    TextButton(onClick={current=event;financeType="OUTRAS";amount="";dialog="finance"},contentPadding=PaddingValues(0.dp)) { Text("Outras final: "+brl(otherFinal),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Bold) }
                                    Row {
                                        TextButton(onClick={current=event;name=event.name;dateStart=event.startDate;dateEnd=event.endDate;projectedBeverages=event.projectedBeverages.toString();projectedOther=event.projectedOther.toString();dialog="editEvent"}) { Text("Editar") }
                                        TextButton(onClick={current=event;name=event.name+" (cópia)";dateStart="";dateEnd="";dialog="duplicateEvent"}) { Text("Duplicar") }
                                        
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val eventId=current!!.id
                val cats by dao.observeCategories(eventId).collectAsState(initial=emptyList())
                Column(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                    OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Buscar produto")},leadingIcon={Icon(Icons.Default.Search,null)})
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick={dialog="newCategory";name=""}) { Text("+ Categoria") }
                        TextButton(onClick={financeType="BEBIDAS";amount="";dialog="finance"}) { Text("+ Bebidas") }
                        TextButton(onClick={financeType="OUTRAS";amount="";dialog="finance"}) { Text("+ Outras") }
                    }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(cats,key={it.id}) { cat ->
                            val products by dao.observeItems(cat.id).collectAsState(initial=emptyList())
                            val visibleProducts=products.filter { it.name.contains(search,true) }
                            Card(Modifier.fillMaxWidth().pointerInput(cat.id, cats) {
                                var accumulated = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { draggedCategoryId = cat.id; accumulated = 0f },
                                    onDragEnd = { draggedCategoryId = null },
                                    onDragCancel = { draggedCategoryId = null }
                                ) { change, dragAmount ->
                                    change.consume()
                                    accumulated += dragAmount.y
                                    if (kotlin.math.abs(accumulated) > 55f) {
                                        val direction = if (accumulated > 0f) 1 else -1
                                        accumulated = 0f
                                        scope.launch {
                                            val ordered = dao.categories(eventId).toMutableList()
                                            val from = ordered.indexOfFirst { it.id == cat.id }
                                            val to = (from + direction).coerceIn(0, ordered.lastIndex)
                                            if (from >= 0 && from != to) {
                                                val moving = ordered.removeAt(from)
                                                ordered.add(to, moving)
                                                ordered.forEachIndexed { index, value -> dao.updateCategory(value.copy(sortOrder = index)) }
                                            }
                                        }
                                    }
                                }
                            }) {
                                Column(Modifier.padding(8.dp)) {
                                    if (draggedCategoryId == cat.id) Text("Reposicionando categoria…", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                    Row {
                                        Text(cat.name.uppercase()+"  "+products.count{it.checked}+"/"+products.size,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                        IconButton(onClick={scope.launch { val list=dao.categories(eventId); val idx=list.indexOfFirst{it.id==cat.id}; if(idx>0) { val prev=list[idx-1]; dao.updateCategory(cat.copy(sortOrder=prev.sortOrder)); dao.updateCategory(prev.copy(sortOrder=cat.sortOrder)) } }}) { Icon(Icons.Default.ArrowUpward,"Mover categoria para cima") }
                                        IconButton(onClick={scope.launch { val list=dao.categories(eventId); val idx=list.indexOfFirst{it.id==cat.id}; if(idx>=0 && idx<list.lastIndex) { val next=list[idx+1]; dao.updateCategory(cat.copy(sortOrder=next.sortOrder)); dao.updateCategory(next.copy(sortOrder=cat.sortOrder)) } }}) { Icon(Icons.Default.ArrowDownward,"Mover categoria para baixo") }
                                        IconButton(onClick={expanded=if(cat.id in expanded) expanded-cat.id else expanded+cat.id}) { Icon(if(cat.id in expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,"Expandir") }
                                        IconButton(onClick={categoryTarget=cat;dialog="newItem";name="";quantity="";note="";sourceInfo="";unitPrice="";totalPrice=""}) { Icon(Icons.Default.Add,"Adicionar item") }
                                        IconButton(onClick={categoryTarget=cat;dialog="categoryOptions"}) { Icon(Icons.Default.MoreVert,"Opções") }
                                    }
                                    if(cat.id in expanded || search.isNotBlank()) visibleProducts.forEachIndexed { itemIndex, item ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().pointerInput(item.id, products) {
                                                var accumulated = 0f
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { draggedItemId = item.id; accumulated = 0f },
                                                    onDragEnd = { draggedItemId = null },
                                                    onDragCancel = { draggedItemId = null }
                                                ) { change, dragAmount ->
                                                    change.consume()
                                                    accumulated += dragAmount.y
                                                    if (kotlin.math.abs(accumulated) > 42f) {
                                                        val direction = if (accumulated > 0f) 1 else -1
                                                        accumulated = 0f
                                                        scope.launch {
                                                            val ordered = dao.items(cat.id).toMutableList()
                                                            val from = ordered.indexOfFirst { it.id == item.id }
                                                            val to = (from + direction).coerceIn(0, ordered.lastIndex)
                                                            if (from >= 0 && from != to) {
                                                                val moving = ordered.removeAt(from)
                                                                ordered.add(to, moving)
                                                                ordered.forEachIndexed { index, value -> dao.updateItem(value.copy(sortOrder = index)) }
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            if (draggedItemId == item.id) Text("↕", color = MaterialTheme.colorScheme.primary)
                                            IconButton(onClick={itemTarget=item;note=item.note;sourceInfo=item.sourceInfo;dialog="itemInfo"}) { Icon(Icons.Default.ChatBubbleOutline,"Observação",tint=if(item.note.isBlank() && item.sourceInfo.isBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary) }
                                            Text(item.name,Modifier.weight(1f).clickable { itemTarget=item;name=item.name;quantity=item.quantity;note=item.note;sourceInfo=item.sourceInfo;unitPrice=item.unitPrice?.toString().orEmpty();totalPrice=item.totalPrice?.toString().orEmpty();dialog="editItem" },style=MaterialTheme.typography.bodySmall)
                                            Text(item.quantity,style=MaterialTheme.typography.bodySmall)
                                            IconButton(onClick={itemTarget=item;unitPrice=item.unitPrice?.toString().orEmpty();totalPrice=item.totalPrice?.toString().orEmpty();dialog="itemPrice"}) { Icon(Icons.Default.AttachMoney,"Preço") }
                                            Checkbox(item.checked,{scope.launch { dao.updateItem(item.copy(checked=it)) }})
                                            IconButton(onClick={itemTarget=item;dialog="deleteItem"}) { Icon(Icons.Default.Delete,"Excluir") }
                                            IconButton(onClick={scope.launch { val list=dao.items(cat.id); val idx=list.indexOfFirst{it.id==item.id}; if(idx>0) { val prev=list[idx-1]; dao.updateItem(item.copy(sortOrder=prev.sortOrder)); dao.updateItem(prev.copy(sortOrder=item.sortOrder)) } }}) { Icon(Icons.Default.ArrowUpward,"Mover item para cima") }
                                            IconButton(onClick={scope.launch { val list=dao.items(cat.id); val idx=list.indexOfFirst{it.id==item.id}; if(idx>=0 && idx<list.lastIndex) { val next=list[idx+1]; dao.updateItem(item.copy(sortOrder=next.sortOrder)); dao.updateItem(next.copy(sortOrder=item.sortOrder)) } }}) { Icon(Icons.Default.ArrowDownward,"Mover item para baixo") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if(dialog.isNotBlank()) AlertDialog(
        onDismissRequest={dialog=""},
        title={Text(when(dialog) {
            "newEvent"->"Novo evento";"editEvent"->"Editar evento";"duplicateEvent"->"Duplicar evento";"deleteEvent"->"Excluir evento?"
            "newCategory"->"Nova categoria";"newItem"->"Novo item";"editItem"->"Editar item";"note"->"Observação";"itemInfo"->"Informações do item";"financeHistory"->"Histórico financeiro";"editEntry"->"Corrigir lançamento"
            "finance"->"Lançamento financeiro";"preview"->"Prévia da importação";"categoryOptions"->"Categoria"
            "renameCategory"->"Renomear categoria";"deleteCategory"->"Excluir categoria?";"deleteItem"->"Excluir item?"
            else->"Compras PRO"
        })},
        text={
            Column(modifier=Modifier.fillMaxWidth().heightIn(max=440.dp).verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                when(dialog) {
                    "newEvent","editEvent","duplicateEvent" -> {
                        OutlinedTextField(name,{name=it},label={Text("Nome")})
                        OutlinedTextField(dateStart,{dateStart=it},label={Text("Data inicial dd/mm/aaaa")})
                        OutlinedTextField(dateEnd,{dateEnd=it},label={Text("Data final dd/mm/aaaa")})
                        if(dialog=="editEvent") { OutlinedTextField(projectedBeverages,{projectedBeverages=it},label={Text("Previsão bebidas (R$)")}); OutlinedTextField(projectedOther,{projectedOther=it},label={Text("Previsão outras compras (R$)")}) }
                    }
                    "newCategory","renameCategory" -> OutlinedTextField(name,{name=it},label={Text("Categoria")})
                    "newItem","editItem" -> {
                        OutlinedTextField(name,{name=it},label={Text("Produto")})
                        OutlinedTextField(quantity,{quantity=it},label={Text("Quantidade e unidade")})
                        OutlinedTextField(note,{note=it},label={Text("Observação")})
                        OutlinedTextField(sourceInfo,{sourceInfo=it},label={Text("Informação da fonte")})
                        OutlinedTextField(unitPrice,{unitPrice=it},label={Text("Preço unitário (R$)")})
                        OutlinedTextField(totalPrice,{totalPrice=it},label={Text("Preço total (R$)")})
                    }
                    "note" -> OutlinedTextField(name,{name=it},label={Text("Observação")})
                    "itemInfo" -> { OutlinedTextField(note,{note=it},label={Text("Observação")}); OutlinedTextField(sourceInfo,{sourceInfo=it},label={Text("Categoria / informação da fonte")}) }
                    "itemPrice" -> { OutlinedTextField(unitPrice,{unitPrice=it},label={Text("Preço unitário (R$)")}); OutlinedTextField(totalPrice,{totalPrice=it},label={Text("Preço total (R$)")}) }
                    "finance" -> {
                        OutlinedTextField(amount,{amount=it},label={Text("Valor em R$")})
                        TextButton(onClick={dialog="financeHistory"}) { Text("Histórico") }
                        val entries by dao.observeEntries(current!!.id).collectAsState(initial=emptyList())
                        entries.filter { it.type==financeType }.forEach { entry -> Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Text("R$ "+entry.amount,Modifier.weight(1f)); IconButton(onClick={entryTarget=entry;entryTypeEdit=entry.type;amount=entry.amount.toString();dialog="editEntry"}) { Icon(Icons.Default.Edit,"Editar") }; IconButton(onClick={scope.launch { dao.deleteEntry(entry.id) }}) { Icon(Icons.Default.Delete,"Excluir") } } }
                    }
                    "financeHistory" -> { val entries by dao.observeEntries(current!!.id).collectAsState(initial=emptyList()); entries.filter { it.type==financeType }.forEach { entry -> Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Text("R$ "+entry.amount,Modifier.weight(1f)); IconButton(onClick={entryTarget=entry;entryTypeEdit=entry.type;amount=entry.amount.toString();dialog="editEntry"}) { Icon(Icons.Default.Edit,"Editar") }; IconButton(onClick={scope.launch { dao.deleteEntry(entry.id) }}) { Icon(Icons.Default.Delete,"Excluir") } } } }
                    "editEntry" -> { OutlinedTextField(amount,{amount=it},label={Text("Valor corrigido")}); Row { TextButton(onClick={entryTypeEdit="BEBIDAS"}) { Text("Bebidas") }; TextButton(onClick={entryTypeEdit="OUTRAS"}) { Text("Outras") } } }
                    "deleteEvent" -> Text("O evento e todos os seus dados serão excluídos.")
                    "deleteCategory" -> Text("Todos os itens desta categoria serão excluídos.")
                    "deleteItem" -> Text("Este item será excluído.")
                    "categoryOptions" -> {
                        Text(categoryTarget?.name.orEmpty())
                        TextButton(onClick={name=categoryTarget?.name.orEmpty();dialog="renameCategory"}) { Text("Renomear") }
                        TextButton(onClick={dialog="deleteCategory"}) { Text("Excluir categoria") }
                    }
                    "preview" -> {
                        Text(pending?.sourceName.orEmpty(),fontWeight=FontWeight.Bold)
                        pending?.warnings?.forEach { Text("Atenção: "+it,color=MaterialTheme.colorScheme.error) }
                        previewCategories.forEachIndexed { ci, category ->
                            Text(category.name + " (" + category.items.size + " itens)",fontWeight=FontWeight.Bold)
                            category.items.forEachIndexed { ii, item ->
                                OutlinedTextField(item.name,{ value -> previewCategories=previewCategories.mapIndexed { ix, old -> if(ix==ci) old.copy(items=old.items.mapIndexed { iy, oldItem -> if(iy==ii) oldItem.copy(name=value) else oldItem }) else old } },Modifier.fillMaxWidth(),label={Text(if(item.needsReview) "Revisar produto" else "Produto")},isError=item.needsReview,singleLine=true)
                                OutlinedTextField(item.quantity,{ value -> previewCategories=previewCategories.mapIndexed { ix, old -> if(ix==ci) old.copy(items=old.items.mapIndexed { iy, oldItem -> if(iy==ii) oldItem.copy(quantity=value) else oldItem }) else old } },Modifier.fillMaxWidth(),label={Text("Quantidade / unidade")},isError=item.needsReview,singleLine=true)
                            }
                        }
                        Text("A importação é uma prévia automática; confira os dados após salvar.")
                    }
                }
            }
        },
        confirmButton={TextButton(onClick={
            val action = dialog
            scope.launch {
                try {
                when(action) {
                    "newEvent" -> if(name.isNotBlank()) dao.insertEvent(EventEntity(name=name,startDate=dateStart,endDate=dateEnd))
                    "duplicateEvent" -> current?.let { dao.duplicateEvent(it.id,name,dateStart,dateEnd) }
                    "editEvent" -> current?.let { val b=parseMoney(projectedBeverages) ?: 0.0; val o=parseMoney(projectedOther) ?: 0.0; val changed=it.copy(name=name,startDate=dateStart,endDate=dateEnd,projectedBeverages=b,projectedOther=o); dao.updateEvent(changed); current=changed }
                    "deleteEvent" -> current?.let { dao.deleteEvent(it.id);current=null }
                    "newCategory" -> if(name.isNotBlank()) dao.insertCategory(CategoryEntity(eventId=current!!.id,name=name))
                    "renameCategory" -> categoryTarget?.let { dao.updateCategory(it.copy(name=name)) }
                    "deleteCategory" -> categoryTarget?.let { dao.deleteCategory(it.id) }
                    "newItem" -> if(name.isNotBlank()) categoryTarget?.let { dao.insertItem(ItemEntity(categoryId=it.id,name=name,quantity=quantity,note=note,sourceInfo=sourceInfo,unitPrice=parseMoney(unitPrice),totalPrice=parseMoney(totalPrice),sortOrder=dao.items(it.id).size)) }
                    "editItem" -> itemTarget?.let { dao.updateItem(it.copy(name=name,quantity=quantity,note=note,sourceInfo=sourceInfo,unitPrice=parseMoney(unitPrice),totalPrice=parseMoney(totalPrice))) }
                    "editEntry" -> entryTarget?.let { dao.updateEntry(it.copy(amount=parseMoney(amount) ?: it.amount,type=entryTypeEdit)) }
                    "note" -> itemTarget?.let { dao.updateItem(it.copy(note=name)) }
                    "itemInfo" -> itemTarget?.let { dao.updateItem(it.copy(note=note,sourceInfo=sourceInfo)) }
                    "itemPrice" -> itemTarget?.let { dao.updateItem(it.copy(unitPrice=unitPrice.replace(",",".").toDoubleOrNull(),totalPrice=totalPrice.replace(",",".").toDoubleOrNull())) }
                    "deleteItem" -> itemTarget?.let { dao.deleteItem(it.id) }
                    "finance" -> parseMoney(amount)?.takeIf { it > 0 }?.let { dao.insertEntry(FinancialEntryEntity(eventId=current!!.id,type=financeType,amount=it)) }
                    "preview" -> pending?.let { doc ->
                        val beverageProjection=previewCategories.filter { it.name.contains("bebida",true) }.flatMap { it.items }.sumOf { it.totalPrice ?: 0.0 }
                        val otherProjection=previewCategories.filterNot { it.name.contains("bebida",true) }.flatMap { it.items }.sumOf { it.totalPrice ?: 0.0 }
                        val id=dao.insertEvent(EventEntity(name=doc.sourceName.substringBeforeLast('.').ifBlank{"Nova lista"},projectedBeverages=beverageProjection,projectedOther=otherProjection,
                            reportedBeverages=doc.reportedBeverages ?: if (previewCategories.any { it.name.contains("bebida",true) }) doc.documentTotal else null,
                            reportedOther=doc.reportedOther ?: if (previewCategories.none { it.name.contains("bebida",true) }) doc.documentTotal else null))
                        previewCategories.forEachIndexed { categoryIndex, c ->
                            val cid=dao.insertCategory(CategoryEntity(eventId=id,name=c.name,sortOrder=categoryIndex))
                            c.items.forEachIndexed { itemIndex, item -> dao.insertItem(ItemEntity(categoryId=cid,name=item.name,quantity=item.quantity,note=item.note,sourceInfo=item.sourceInfo,unitPrice=item.unitPrice,totalPrice=item.totalPrice,sortOrder=itemIndex)) }
                        }
                        pendingSourceFiles.forEach { source -> dao.insertSourceFile(SourceFileEntity(eventId=id,fileName=source.fileName,mimeType=source.mimeType,relativePath=source.relativePath)) }
                        pendingSourceFiles=emptyList()
                        // Após salvar a importação, voltar à tela inicial para mostrar o card.
                        current=null
                        expanded=emptySet()
                        search=""
                    }
                }
                dialog=""
                name="";amount="";quantity="";note="";sourceInfo="";unitPrice="";totalPrice="";pending=null
                } catch (e: Exception) {
                    error = "Não foi possível salvar. Detalhe: " + (e.message ?: e.javaClass.simpleName)
                }
            }
        }) { Text(if(dialog.startsWith("delete")) "Excluir" else "Salvar") }},
        dismissButton={TextButton(onClick={dialog="";pending=null;pendingSourceFiles=emptyList()}) { Text("Cancelar") }}
    )
    error?.let { msg -> AlertDialog(onDismissRequest={error=null},title={Text("Compras PRO")},text={Text(msg)},confirmButton={TextButton(onClick={error=null}){Text("OK")}}) }
}
