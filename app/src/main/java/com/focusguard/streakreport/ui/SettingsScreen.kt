package com.focusguard.streakreport.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.model.AppData
import com.focusguard.streakreport.model.Constants
import com.focusguard.streakreport.model.PlanRule
import com.focusguard.streakreport.ui.theme.*

@Composable
fun SettingsScreen(
    data: AppData,
    onOpenPlanSheet: () -> Unit,
    onOpenPinSheet: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onAddPlanRule: (PlanRule) -> Unit,
    onDeletePlanRule: (Int) -> Unit
) {
    val lang = data.cfg.lang
    var planWhen by remember { mutableStateOf("alone") }
    var planThen by remember { mutableStateOf("") }
    var planMsg by remember { mutableStateOf("") }
    var planErr by remember { mutableStateOf(false) }

    val whenLabels = mapOf(
        "alone" to t(lang, "I am alone", "আমি একা"),
        "lonely" to t(lang, "I feel lonely", "আমার নিঃসঙ্গ লাগে"),
        "bored" to t(lang, "I feel bored", "আমার বোর লাগে"),
        "phone" to t(lang, "I use my phone at night", "আমি রাতে ফোন ব্যবহার করি"),
        "stress" to t(lang, "Stress is high", "চাপ বেশি"),
        "sleep" to t(lang, "I slept under 6 hours", "৬ ঘণ্টার কম ঘুমিয়েছি"),
        "mood" to t(lang, "My mood is low", "মন খারাপ"),
        "exam" to t(lang, "I have exam pressure", "পরীক্ষার চাপ")
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SrCardBox(modifier = Modifier) {
                @Composable
                fun rowBtn(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(icon, contentDescription = title, tint = SrText, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = SrText)
                            Text(sub, color = SrMute, fontSize = 12.5.sp)
                        }
                    }
                }
                rowBtn(Icons.Outlined.Schedule, t(lang, "Urge help plan", "ইচ্ছা সামলানোর প্ল্যান"), t(lang, "Your actions and a message to yourself", "কী করবেন, আর নিজের জন্য বার্তা"), onOpenPlanSheet)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Lock, t(lang, "PIN lock", "PIN লক"), t(lang, "Keep others out of this page", "অন্য কেউ যেন খুলতে না পারে"), onOpenPinSheet)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Download, t(lang, "Export backup", "ব্যাকআপ নামান"), t(lang, "Save days and notes to a file", "দিন ও নোট ফাইলে রাখুন"), onExportBackup)
                HorizontalDivider(color = SrLine)
                rowBtn(Icons.Outlined.Upload, t(lang, "Import backup", "ব্যাকআপ ফিরিয়ে আনুন"), t(lang, "Restore from a file", "ফাইল থেকে ফেরত আনুন"), onImportBackup)
            }
        }

        item {
            SrCardBox {
                Text(t(lang, "If–then plans", "যদি–তাহলে পরিকল্পনা"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(t(lang, "Add a plan for a situation that may raise your risk.", "ঝুঁকি বাড়াতে পারে এমন পরিস্থিতির জন্য পরিকল্পনা লিখুন।"), color = SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))

                SrDropdown(
                    t(lang, "If this applies", "যদি এটি ঘটে"),
                    whenLabels[planWhen] ?: planWhen,
                    Constants.PLAN_WHEN_KEYS.map { it to (whenLabels[it] ?: it) }
                ) { planWhen = it }

                Spacer(Modifier.height(10.dp))
                Text(t(lang, "Then I will", "তাহলে আমি করব"), color = SrMute, fontSize = 12.5.sp)
                OutlinedTextField(
                    value = planThen,
                    onValueChange = { planThen = it.take(160); planErr = false },
                    placeholder = { Text(t(lang, "Put my phone in another room", "ফোন অন্য ঘরে রাখব"), color = SrMute) },
                    singleLine = true,
                    isError = planErr,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine,
                        errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText
                    )
                )
                Spacer(Modifier.height(10.dp))
                SrButton(t(lang, "Save plan", "পরিকল্পনা সেভ"), modifier = Modifier.fillMaxWidth(), primary = true) {
                    val th = planThen.trim()
                    if (th.isBlank()) {
                        planErr = true
                        planMsg = t(lang, "Write the action for your plan.", "পরিকল্পনার কাজটি লিখুন।")
                        return@SrButton
                    }
                    onAddPlanRule(PlanRule(planWhen, th))
                    planThen = ""
                    planErr = false
                    planMsg = t(lang, "Plan saved.", "পরিকল্পনা সেভ হয়েছে।")
                }
                if (planMsg.isNotBlank()) {
                    Text(planMsg, color = if (planErr) SrRed else SrMute, fontSize = 12.5.sp, modifier = Modifier.padding(top = 6.dp))
                }

                data.cfg.plans.forEachIndexed { idx, p ->
                    HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 10.dp))
                    Text("${t(lang, "If", "যদি")} ${whenLabels[p.whenKey] ?: p.whenKey}", color = SrMute, fontSize = 12.5.sp)
                    Text(p.thenText, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, modifier = Modifier.padding(vertical = 4.dp))
                    SrButton(t(lang, "Delete", "মুছুন"), compact = true) { onDeletePlanRule(idx) }
                }
            }
        }

        item {
            Text(
                t(lang, "Your data stays offline on this device only.", "আপনার তথ্য সম্পূর্ণ অফলাইনে এই ডিভাইসেই থাকে।"),
                color = SrMute, fontSize = 12.5.sp
            )
        }
    }
}
