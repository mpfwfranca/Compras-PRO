package br.com.compraspro

import android.content.ContentValues
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class Evento(val id: Long, val nome: String)
data class Categoria(val id: Long, val nome: String)
data class Produto(val id: Long, val nome: String, val qtd: String, val comprado: Boolean)

class Banco(ctx: android.content.Context) : SQLiteOpenHelper(ctx, "compraspro.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE eventos(id INTEGER PRIMARY KEY AUTOINCREMENT,nome TEXT NOT NULL)")
        db.execSQL("CREATE TABLE categorias(id INTEGER PRIMARY KEY AUTOINCREMENT,event_id INTEGER,nome TEXT NOT NULL)")
        db.execSQL("CREATE TABLE produtos(id INTEGER PRIMARY KEY AUTOINCREMENT,cat_id INTEGER,nome TEXT NOT NULL,qtd TEXT,comprado INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE lancamentos(id INTEGER PRIMARY KEY AUTOINCREMENT,event_id INTEGER,tipo TEXT,valor REAL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    fun eventos(): List<Evento> = buildList {
        readableDatabase.rawQuery("SELECT id,nome FROM eventos ORDER BY id DESC",null).use { c -> while(c.moveToNext()) add(Evento(c.getLong(0),c.getString(1))) }
    }
    fun inserir(tabela:String, valores:ContentValues) = writableDatabase.insert(tabela,null,valores)
    fun excluir(tabela:String,id:Long) { writableDatabase.delete(tabela,"id=?",arrayOf(id.toString())) }
    fun categorias(event:Long):List<Categoria> = buildList {
        readableDatabase.rawQuery("SELECT id,nome FROM categorias WHERE event_id=? ORDER BY nome",arrayOf(event.toString())).use { c -> while(c.moveToNext()) add(Categoria(c.getLong(0),c.getString(1))) }
    }
    fun produtos(cat:Long):List<Produto> = buildList {
        readableDatabase.rawQuery("SELECT id,nome,qtd,comprado FROM produtos WHERE cat_id=? ORDER BY nome",arrayOf(cat.toString())).use { c -> while(c.moveToNext()) add(Produto(c.getLong(0),c.getString(1),c.getString(2) ?: "",c.getInt(3)==1)) }
    }
    fun marcar(id:Long,ok:Boolean) { writableDatabase.execSQL("UPDATE produtos SET comprado=? WHERE id=?", arrayOf(if(ok) 1 else 0,id)) }
    fun total(event:Long,tipo:String):Double {
        readableDatabase.rawQuery("SELECT COALESCE(SUM(valor),0) FROM lancamentos WHERE event_id=? AND tipo=?",arrayOf(event.toString(),tipo)).use { c -> c.moveToFirst(); return c.getDouble(0) }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { Tela(Banco(this)) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Tela(db:Banco) {
    var atualiza by remember { mutableIntStateOf(0) }
    var evento by remember { mutableStateOf<Evento?>(null) }
    var categoria by remember { mutableStateOf<Categoria?>(null) }
    var dialogo by remember { mutableStateOf("") }
    var nome by remember { mutableStateOf("") }
    var qtd by remember { mutableStateOf("") }
    var valor by remember { mutableStateOf("") }
    var busca by remember { mutableStateOf("") }
    val eventos = remember(atualiza) { db.eventos() }
    MaterialTheme {
        Scaffold(topBar = { TopAppBar(
            title={Text(evento?.nome ?: "Compras PRO",fontWeight=FontWeight.Bold)},
            navigationIcon={if(evento!=null) IconButton(onClick={evento=null;categoria=null}) { Icon(Icons.Default.ArrowBack,"Voltar") }},
            actions={if(evento==null) IconButton(onClick={dialogo="evento"}) { Icon(Icons.Default.Add,"Novo evento") }}
        ) }) { p ->
            if(evento==null) LazyColumn(Modifier.fillMaxSize().padding(p).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                item { Text("LISTAS DE COMPRAS",style=MaterialTheme.typography.titleMedium) }
                items(eventos,key={it.id}) { e ->
                    Card(Modifier.fillMaxWidth().clickable { evento=e }) {
                        Row(Modifier.padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(e.nome,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            IconButton(onClick={db.excluir("eventos",e.id);atualiza++}) { Icon(Icons.Default.Delete,"Excluir evento") }
                        }
                    }
                }
                if(eventos.isEmpty()) item { Text("Toque no + para criar seu primeiro evento.") }
            } else {
                val cats=remember(atualiza,evento!!.id) { db.categorias(evento!!.id) }
                Column(Modifier.fillMaxSize().padding(p).padding(12.dp)) {
                    OutlinedTextField(busca,{busca=it},Modifier.fillMaxWidth(),label={Text("Buscar produto")},singleLine=true)
                    Row {
                        TextButton(onClick={dialogo="categoria"}) { Text("+ Categoria") }
                        TextButton(onClick={dialogo="bebidas"}) { Text("+ R$ Bebidas") }
                        TextButton(onClick={dialogo="outras"}) { Text("+ R$ Outras") }
                    }
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(cats,key={it.id}) { cat ->
                            val prods=remember(atualiza,cat.id) { db.produtos(cat.id) }.filter { it.nome.contains(busca,true) }
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(8.dp)) {
                                    Row(horizontalArrangement=Arrangement.SpaceBetween,modifier=Modifier.fillMaxWidth()) {
                                        Text("${cat.nome}  ${prods.count{it.comprado}}/${prods.size}",fontWeight=FontWeight.Bold)
                                        TextButton(onClick={categoria=cat;dialogo="produto"}) { Text("+ Item") }
                                    }
                                    prods.forEach { prod ->
                                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                            Checkbox(prod.comprado,{db.marcar(prod.id,it);atualiza++})
                                            Text(prod.nome,Modifier.weight(1f))
                                            Text(prod.qtd)
                                            IconButton(onClick={db.excluir("produtos",prod.id);atualiza++}) { Icon(Icons.Default.Delete,"Excluir") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text("Final bebidas: R$ ${"%.2f".format(db.total(evento!!.id,"BEBIDAS"))}   |   Outras: R$ ${"%.2f".format(db.total(evento!!.id,"OUTRAS"))}",fontWeight=FontWeight.Bold,modifier=Modifier.padding(8.dp))
                }
            }
        } 
    }
    if(dialogo.isNotEmpty()) AlertDialog(
        onDismissRequest={dialogo=""},
        title={Text(when(dialogo){"evento"->"Novo evento";"categoria"->"Nova categoria";"produto"->"Novo item";"bebidas"->"Lançamento de bebidas";else->"Lançamento de outras compras"})},
        text={
            Column {
                if(dialogo=="produto") {
                    OutlinedTextField(nome,{nome=it},label={Text("Produto")})
                    OutlinedTextField(qtd,{qtd=it},label={Text("Quantidade / unidade")})
                } else OutlinedTextField(if(dialogo=="bebidas"||dialogo=="outras") valor else nome,{if(dialogo=="bebidas"||dialogo=="outras") valor=it else nome=it},label={Text(if(dialogo=="bebidas"||dialogo=="outras") "Valor em R$" else "Nome")})
            }
        },
        confirmButton={TextButton(onClick={
            when(dialogo) {
                "evento" -> if(nome.isNotBlank()) db.inserir("eventos",ContentValues().apply{put("nome",nome.trim())})
                "categoria" -> if(nome.isNotBlank()) db.inserir("categorias",ContentValues().apply{put("event_id",evento!!.id);put("nome",nome.trim())})
                "produto" -> if(nome.isNotBlank()) db.inserir("produtos",ContentValues().apply{put("cat_id",categoria!!.id);put("nome",nome.trim());put("qtd",qtd)})
                "bebidas","outras" -> valor.replace(",",".").toDoubleOrNull()?.let { db.inserir("lancamentos",ContentValues().apply{put("event_id",evento!!.id);put("tipo",if(dialogo=="bebidas") "BEBIDAS" else "OUTRAS");put("valor",it)}) }
            }
            nome="";qtd="";valor="";dialogo="";atualiza++
        }) { Text("Salvar") }},
        dismissButton={TextButton(onClick={dialogo="";nome="";qtd="";valor=""}) { Text("Cancelar") }}
    )
}
