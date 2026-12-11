package com.focusguard.streakreport.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.logic.StringsBn.tv
import com.focusguard.streakreport.model.AppData
import com.focusguard.streakreport.ui.theme.*

@Composable
fun NotesScreen(
    data: AppData,
    onAddFall: () -> Unit,
    onAddUrge: () -> Unit,
    onDeleteNote: (String) -> Unit
) {
    val lang = data.cfg.lang
    val sorted = remember(data.log) { data.log.sortedByDescending { it.date + it.time }.take(30) }
    var armedId by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SrButton(t(lang, "Log a relapse", "রিল্যাপ্স লিখুন"), modifier = Modifier.weight(1f)) { onAddFall() }
            SrButton(t(lang, "Log a resisted urge", "সামলানোর কথা লিখুন"), modifier = Modifier.weight(1f), primary = true) { onAddUrge() }
        }
        Spacer(Modifier.height(12.dp))
        if (sorted.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    t(lang, "No notes yet. Writing down what happened makes patterns easier to find.", "এখনো কোনো নোট নেই। কী হয়েছিল লিখলে প্যাটার্ন ধরা সহজ হয়।"),
                    color = SrMute, fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sorted, key = { it.id }) { e ->
                    SrCardBox {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (e.type == "fall") t(lang, "Relapse", "রিল্যাপ্স") else t(lang, "Urge resisted", "সামলেছেন"),
                                    color = if (e.type == "fall") SrRed else SrGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text("${e.date} ${e.time}".trim(), color = SrMute, fontSize = 12.5.sp)
                            }
                            val isArmed = armedId == e.id
                            SrButton(
                                if (isArmed) t(lang, "Tap again to delete", "নিশ্চিত করতে আবার চাপুন") else t(lang, "Delete", "মুছুন"),
                                danger = isArmed,
                                pill = true,
                                compact = true
                            ) {
                                if (isArmed) {
                                    armedId = null
                                    onDeleteNote(e.id)
                                } else {
                                    armedId = e.id
                                }
                            }
                        }
                        val tags = (e.place + e.feel + e.trig + e.act).map { tv(lang, it) }.joinToString(", ")
                        if (tags.isNotBlank()) Text(tags, color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
                        if (e.note.isNotBlank()) Text(e.note, color = SrText, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                        if (e.plan.isNotBlank()) Text("${t(lang, "Next time: ", "পরেরবার: ")}${e.plan}", color = SrMute, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}
