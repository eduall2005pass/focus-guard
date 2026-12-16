package com.focusguard.streakreport.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.streakreport.data.StreakRepository
import com.focusguard.streakreport.logic.StringsBn.rev
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.logic.StringsBn.tv
import com.focusguard.streakreport.model.*
import com.focusguard.streakreport.ui.theme.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun NotFeelingWellSheet(
    lang: String,
    onStartResetTimer: () -> Unit = {},
    onEndResetTimer: () -> Unit = {},
    onDismiss: () -> Unit,
    onFinish: (HighRiskEntry) -> Unit
) {
    val nowTime = remember { LocalTime.now() }
    val timeStr = remember { "%02d:%02d".format(nowTime.hour, nowTime.minute) }
    var energy by remember { mutableStateOf(2) }
    var inBed by remember { mutableStateOf(true) }
    var stateSel by remember { mutableStateOf(Constants.HR_STATES.first()) }
    var contextSel by remember { mutableStateOf(Constants.HR_CONTEXTS.first()) }
    var urge by remember { mutableStateOf(3) }
    var action by remember { mutableStateOf(Constants.HR_ACTS.first()) }
    var step2 by remember { mutableStateOf(false) }
    var secsLeft by remember { mutableStateOf(600) }

    LaunchedEffect(step2) {
        if (step2) {
            secsLeft = 600
            while (secsLeft > 0) {
                delay(1000)
                secsLeft--
            }
        }
    }

    Box(Modifier.fillMaxSize().background(SrBg).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!step2) {
                Text(t(lang, "Not feeling well", "এখন ভালো লাগছে না"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${t(lang, "Time auto-saved: ", "সময় নিজে থেকে সেভ: ")}$timeStr", color = SrMute, fontSize = 12.5.sp)

                Spacer(Modifier.height(14.dp))
                Text(t(lang, "Energy level (1 = drained, 5 = okay)", "শক্তি কেমন? (১ = একদম নেই, ৫ = ঠিকঠাক)"), color = SrMute, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                SrScaleRow(energy) { energy = it }

                Spacer(Modifier.height(14.dp))
                Text(t(lang, "Are you in bed right now?", "আপনি কি এখন বিছানায় আছেন?"), color = SrMute, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SrButton(t(lang, "Yes, in bed", "হ্যাঁ, বিছানায়"), modifier = Modifier.weight(1f), active = inBed) { inBed = true }
                    SrButton(t(lang, "No, out of bed", "না, বাইরে"), modifier = Modifier.weight(1f), active = !inBed) { inBed = false }
                }

                Spacer(Modifier.height(14.dp))
                SrDropdown(t(lang, "What is happening right now?", "এই মুহূর্তে কী বেশি হচ্ছে?"), tv(lang, stateSel), Constants.HR_STATES.map { it to tv(lang, it) }) { stateSel = it }

                Spacer(Modifier.height(12.dp))
                SrDropdown(t(lang, "Context", "পরিস্থিতি"), tv(lang, contextSel), Constants.HR_CONTEXTS.map { it to tv(lang, it) }) { contextSel = it }

                Spacer(Modifier.height(14.dp))
                Text(t(lang, "Urge / pressure intensity (1–5)", "চাপ/আকাঙ্ক্ষার তীব্রতা (১–৫)"), color = SrMute, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                SrScaleRow(urge) { urge = it }

                Spacer(Modifier.height(14.dp))
                Text(t(lang, "What will you do for the next 10 minutes?", "পরের ১০ মিনিটে কী করবেন?"), color = SrMute, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                SrChipGroup(Constants.HR_ACTS.map { it to tv(lang, it) }, setOf(action)) { action = it }

                Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SrButton(t(lang, "Cancel", "বাতিল"), modifier = Modifier.weight(1f)) { onDismiss() }
                    SrButton(t(lang, "Start 10-min reset", "১০ মিনিটের টাইমার শুরু"), modifier = Modifier.weight(1f), primary = true) { step2 = true; onStartResetTimer() }
                }
            } else {
                Text(t(lang, "Leave the bed, put your phone down", "বিছানা ছাড়ুন, ফোন রাখুন"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(t(lang, "Fatigue and low energy pass. Stay out of bed for 10 minutes.", "শক্তি না থাকার এই অনুভূতি কেটে যাবে। ১০ মিনিট বিছানার বাইরে থাকুন।"), color = SrMute, fontSize = 13.sp)
                Text(
                    "%02d:%02d".format(secsLeft / 60, secsLeft % 60),
                    fontSize = 64.sp, fontWeight = FontWeight.Light,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                )
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SrAmber.copy(alpha = 0.10f)).border(1.dp, SrAmber.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(14.dp)) {
                    Column {
                        Text(tv(lang, action), color = SrAmber, fontWeight = FontWeight.Bold)
                        Text(t(lang, "Put the phone away for 10 minutes. Come back when the timer ends and tap Handled or It happened.", "১০ মিনিটের জন্য ফোন দূরে রাখুন। সময় শেষে ফিরে এসে \"সামলেছি\" বা \"হয়ে গেছে\" চাপুন।"), fontSize = 13.5.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SrButton(t(lang, "Handled it", "সামলেছি"), modifier = Modifier.weight(1f), primary = true) {
                        onEndResetTimer()
                        onFinish(HighRiskEntry(StreakRepository.newId(), LocalDate.now().toString(), timeStr, nowTime.hour, energy, inBed, action, stateSel, contextSel, urge, "handled"))
                    }
                    SrButton(t(lang, "It happened", "হয়ে গেছে"), modifier = Modifier.weight(1f), danger = true) {
                        onFinish(HighRiskEntry(StreakRepository.newId(), LocalDate.now().toString(), timeStr, nowTime.hour, energy, inBed, action, stateSel, contextSel, urge, "happened"))
                    }
                }
                Spacer(Modifier.height(10.dp))
                SrButton(t(lang, "Close without saving", "সেভ না করে বন্ধ"), modifier = Modifier.fillMaxWidth()) { onEndResetTimer(); onDismiss() }
            }
        }
    }
}

@Composable
fun LogFormSheet(
    lang: String,
    type: String,
    actsList: List<String>,
    onDismiss: () -> Unit,
    onSave: (LogEntry) -> Unit
) {
    val todayStr = LocalDate.now().toString()
    val nowTime = remember { "%02d:%02d".format(LocalTime.now().hour, LocalTime.now().minute) }
    var date by remember { mutableStateOf(todayStr) }
    var time by remember { mutableStateOf(nowTime) }
    var place by remember { mutableStateOf<Set<String>>(emptySet()) }
    var feel by remember { mutableStateOf<Set<String>>(emptySet()) }
    var trig by remember { mutableStateOf<Set<String>>(emptySet()) }
    var act by remember { mutableStateOf<Set<String>>(emptySet()) }
    var intensity by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    fun toggle(set: Set<String>, k: String): Set<String> = if (k in set) set - k else set + k

    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                if (type == "fall") t(lang, "Log a relapse", "রিল্যাপ্স লিখুন") else t(lang, "Log a resisted urge", "সামলানোর কথা লিখুন"),
                fontSize = 20.sp, fontWeight = FontWeight.Bold
            )
            Text(
                if (type == "fall") t(lang, "This is for understanding the pattern, not for blame.", "এটা নিজেকে দোষ দিতে নয়, প্যাটার্ন বোঝার জন্য।")
                else t(lang, "Well done. Note what worked.", "দারুণ। কোনটা কাজে লাগল লিখে রাখুন।"),
                color = SrMute, fontSize = 13.sp
            )

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(t(lang, "Date (YYYY-MM-DD)", "তারিখ"), color = SrMute, fontSize = 12.5.sp)
                    OutlinedTextField(value = date, onValueChange = { date = it }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(t(lang, "Time (HH:MM)", "সময়"), color = SrMute, fontSize = 12.5.sp)
                    OutlinedTextField(value = time, onValueChange = { time = it }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(t(lang, "Where were you?", "কোথায় ছিলেন?"), color = SrMute, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            SrChipGroup(Constants.PLACES.map { it to tv(lang, it) }, place) { place = toggle(place, it) }

            Spacer(Modifier.height(12.dp))
            Text(t(lang, "How did you feel before?", "আগে কেমন লাগছিল?"), color = SrMute, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            SrChipGroup(Constants.FEEL.map { it to tv(lang, it) }, feel) { feel = toggle(feel, it) }

            Spacer(Modifier.height(12.dp))
            Text(t(lang, "What started it?", "কী থেকে শুরু হলো?"), color = SrMute, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            SrChipGroup(Constants.TRIG.map { it to tv(lang, it) }, trig) { trig = toggle(trig, it) }

            Spacer(Modifier.height(12.dp))
            val intOpts = listOf("" to t(lang, "Not recorded", "লেখা হয়নি")) + (1..5).map { it.toString() to it.toString() }
            SrDropdown(t(lang, "Urge intensity (1–5, optional)", "ইচ্ছার তীব্রতা (১–৫, ঐচ্ছিক)"), intensity.ifBlank { t(lang, "Not recorded", "লেখা হয়নি") }, intOpts) { intensity = it }

            Spacer(Modifier.height(10.dp))
            Text(t(lang, "Urge duration in minutes (optional)", "ইচ্ছার স্থায়িত্ব মিনিটে (ঐচ্ছিক)"), color = SrMute, fontSize = 12.5.sp)
            OutlinedTextField(
                value = duration, onValueChange = { duration = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )

            Spacer(Modifier.height(12.dp))
            Text(if (type == "fall") t(lang, "What did you try?", "কী চেষ্টা করেছিলেন?") else t(lang, "What helped?", "কোনটা কাজে লাগল?"), color = SrMute, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            SrChipGroup(actsList.map { it to tv(lang, it) }, act) { act = toggle(act, it) }

            Spacer(Modifier.height(12.dp))
            Text(t(lang, "Your note", "আপনার কথা"), color = SrMute, fontSize = 12.5.sp)
            OutlinedTextField(value = note, onValueChange = { note = it }, minLines = 3, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))

            Spacer(Modifier.height(10.dp))
            Text(t(lang, "Next time I will", "পরেরবার আমি যা করব"), color = SrMute, fontSize = 12.5.sp)
            OutlinedTextField(value = plan, onValueChange = { plan = it }, minLines = 2, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 4.dp))

            if (err.isNotBlank()) Text(err, color = SrRed, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))

            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SrButton(t(lang, "Skip", "বাদ দিন"), modifier = Modifier.weight(1f)) { onDismiss() }
                SrButton(t(lang, "Save", "সেভ"), modifier = Modifier.weight(1f), primary = true) {
                    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date) || date > todayStr) {
                        err = t(lang, "Choose a valid date.", "সঠিক তারিখ দিন.")
                        return@SrButton
                    }
                    val dur = if (duration.isBlank()) null else duration.toIntOrNull()
                    if (duration.isNotBlank() && (dur == null || dur !in 0..1440)) {
                        err = t(lang, "Enter a duration between 0 and 1440 minutes.", "সময় ০ থেকে ১৪৪০ মিনিটের মধ্যে দিন।")
                        return@SrButton
                    }
                    onSave(
                        LogEntry(
                            id = StreakRepository.newId(), type = type, date = date, time = time,
                            place = place.toList(), feel = feel.toList(), trig = trig.toList(), act = act.toList(),
                            intensity = intensity.toIntOrNull(), duration = dur,
                            note = note.trim(), plan = plan.trim()
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun SosHelpSheet(
    lang: String,
    actsList: List<String>,
    letter: String,
    onClose: () -> Unit,
    onGotThrough: () -> Unit
) {
    var secs by remember { mutableStateOf(600) }
    LaunchedEffect(Unit) {
        while (secs > 0) {
            delay(1000)
            secs--
        }
    }
    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(t(lang, "Pause for 10 minutes", "১০ মিনিট থামুন"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(t(lang, "An urge rises and then fades. Do one of these now.", "ইচ্ছাটা বাড়ে, আবার কমে যায়। এখন এর একটি করুন।"), color = SrMute, fontSize = 13.sp)
            Text("%d:%02d".format(secs / 60, secs % 60), fontSize = 64.sp, fontWeight = FontWeight.Light, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp))
            SrCardBox {
                actsList.forEachIndexed { idx, a ->
                    if (idx > 0) HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 8.dp))
                    Text(tv(lang, a), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SrAmber.copy(alpha = 0.10f)).border(1.dp, SrAmber.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(14.dp)) {
                Text(letter.ifBlank { t(lang, "This moment will pass. You have got through it before.", "এই মুহূর্তটা কেটে যাবে। আপনি আগেও পেরেছেন।") }, fontSize = 14.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SrButton(t(lang, "Close", "বন্ধ করুন"), modifier = Modifier.weight(1f)) { onClose() }
                SrButton(t(lang, "I got through it", "সামলে নিয়েছি"), modifier = Modifier.weight(1f), primary = true) { onGotThrough() }
            }
        }
    }
}

@Composable
fun UrgePlanSheet(
    lang: String,
    actsList: List<String>,
    letter: String,
    onCancel: () -> Unit,
    onSave: (List<String>, String) -> Unit
) {
    var actsText by remember { mutableStateOf(actsList.joinToString("\n") { tv(lang, it) }) }
    var letterText by remember { mutableStateOf(letter) }
    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(t(lang, "Urge help plan", "ইচ্ছা সামলানোর প্ল্যান"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(t(lang, "Actions, one per line", "কী কী করবেন (প্রতি লাইনে একটি)"), color = SrMute, fontSize = 13.sp)
            OutlinedTextField(value = actsText, onValueChange = { actsText = it }, minLines = 5, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            Text(t(lang, "Message to yourself for a hard moment", "কঠিন মুহূর্তের জন্য নিজেকে বার্তা"), color = SrMute, fontSize = 13.sp)
            OutlinedTextField(value = letterText, onValueChange = { letterText = it }, minLines = 4, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen), modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SrButton(t(lang, "Cancel", "বাতিল"), modifier = Modifier.weight(1f)) { onCancel() }
                SrButton(t(lang, "Save", "সেভ"), modifier = Modifier.weight(1f), primary = true) {
                    val list = actsText.lines().map { it.trim() }.filter { it.isNotBlank() }.map { rev(it) }
                    onSave(list, letterText.trim())
                }
            }
        }
    }
}

@Composable
fun PinSetupSheet(
    lang: String,
    hasPin: Boolean,
    onCancel: () -> Unit,
    onTurnOff: () -> Unit,
    onSavePin: (String) -> Unit
) {
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize()) {
            Text(t(lang, "PIN lock", "PIN লক"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                if (hasPin) t(lang, "Enter a new 4–8 digit PIN or turn the lock off.", "নতুন ৪–৮ সংখ্যার PIN দিন অথবা লক বন্ধ করুন।")
                else t(lang, "Enter a 4–8 digit PIN. It cannot be recovered.", "৪–৮ সংখ্যার PIN দিন। ভুলে গেলে ফেরত পাওয়া যাবে না।"),
                color = SrMute, fontSize = 13.sp
            )
            Spacer(Modifier.height(14.dp))
            Text(t(lang, "4–8 digit PIN", "৪–৮ সংখ্যার PIN"), color = SrMute, fontSize = 12.5.sp)
            OutlinedTextField(
                value = p1, onValueChange = { if (it.length <= 8) p1 = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(t(lang, "Enter the PIN again", "আবার PIN দিন"), color = SrMute, fontSize = 12.5.sp)
            OutlinedTextField(
                value = p2, onValueChange = { if (it.length <= 8) p2 = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
            if (err.isNotBlank()) Text(err, color = SrRed, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SrButton(t(lang, "Cancel", "বাতিল"), modifier = Modifier.weight(1f)) { onCancel() }
                if (hasPin) SrButton(t(lang, "Turn off", "বন্ধ করুন"), modifier = Modifier.weight(1f), danger = true) { onTurnOff() }
                SrButton(t(lang, "Save", "সেভ"), modifier = Modifier.weight(1f), primary = true) {
                    if (!Regex("^\\d{4,8}$").matches(p1)) {
                        err = t(lang, "Use 4 to 8 digits.", "৪ থেকে ৮টি সংখ্যা দিন।"); return@SrButton
                    }
                    if (p1 != p2) {
                        err = t(lang, "The PINs did not match.", "দুইবার মেলেনি।"); return@SrButton
                    }
                    onSavePin(p1)
                }
            }
        }
    }
}

@Composable
fun LockOverlay(
    lang: String,
    pinHash: String,
    onUnlock: () -> Unit
) {
    var pinIn by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(t(lang, "Enter StreakReport PIN", "StreakReport PIN দিন"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SrText)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = pinIn, onValueChange = { if (it.length <= 8) pinIn = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine, errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText, cursorColor = SrGreen),
                modifier = Modifier.fillMaxWidth()
            )
            if (err.isNotBlank()) Text(err, color = SrRed, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(14.dp))
            SrButton(t(lang, "Unlock", "খুলুন"), modifier = Modifier.fillMaxWidth(), primary = true) {
                if (StreakRepository.sha256Pin(pinIn) == pinHash) onUnlock()
                else { err = t(lang, "Wrong PIN", "ভুল PIN"); pinIn = "" }
            }
        }
    }
}

@Composable
fun MandatoryCheckinSheet(
    lang: String,
    onSave: (Checkin) -> Unit
) {
    var ciSleep by remember { mutableStateOf("") }
    var ciStress by remember { mutableStateOf("") }
    var ciMood by remember { mutableStateOf("") }
    var ciAlone by remember { mutableStateOf("") }
    var ciLonely by remember { mutableStateOf("") }
    var ciBored by remember { mutableStateOf("") }
    var ciPhone by remember { mutableStateOf("") }
    var ciExam by remember { mutableStateOf("") }
    var ciTime by remember { mutableStateOf("unknown") }
    var ciExercise by remember { mutableStateOf("") }
    var ciProductive by remember { mutableStateOf("") }
    var ciEnergy by remember { mutableStateOf("") }
    var ciClarity by remember { mutableStateOf("") }
    var ciInterest by remember { mutableStateOf("") }
    var ciSleepQuality by remember { mutableStateOf("") }
    var ciBedTime by remember { mutableStateOf("") }
    var ciErrors by remember { mutableStateOf<Set<String>>(emptySet()) }
    var ciStatusErr by remember { mutableStateOf("") }

    val scaleOpts = listOf("" to t(lang, "Choose", "বাছুন")) + (1..5).map { it.toString() to it.toString() }
    val ynOpts = listOf("" to t(lang, "Choose", "বাছুন"), "yes" to t(lang, "Yes", "হ্যাঁ"), "no" to t(lang, "No", "না"))
    val timeOpts = listOf(
        "unknown" to t(lang, "Not sure", "নিশ্চিত নই"),
        "0" to tv(lang, "12 AM–6 AM"),
        "1" to tv(lang, "6 AM–12 PM"),
        "2" to tv(lang, "12 PM–6 PM"),
        "3" to tv(lang, "6 PM–12 AM")
    )
    val sqOpts = listOf("" to t(lang, "Choose", "বাছুন")) + Constants.SLEEP_QUALITY_OPTS.map { it to tv(lang, it) }
    val btOpts = listOf("" to t(lang, "Choose", "বাছুন")) + Constants.BED_TIME_OPTS.map { it to tv(lang, it) }

    Box(Modifier.fillMaxSize().background(SrBg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SrPill(t(lang, "10:40 PM Required Check-in", "রাত ১০:৪০ আবশ্যক চেক-ইন"), SrAmber)
            Spacer(Modifier.height(8.dp))
            Text(t(lang, "Complete today's check-in", "আজকের চেক-ইন পূরণ করুন"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SrText)
            Text(t(lang, "It's past 10:40 PM. Fill in today's check-in to continue.", "রাত ১০:৪০ পেরিয়েছে। এগোতে হলে আজকের চেক-ইন পূরণ করতে হবে।"), color = SrMute, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(t(lang, "Sleep (hours)", "ঘুম (ঘণ্টা)"), color = SrMute, fontSize = 12.5.sp)
                    OutlinedTextField(
                        value = ciSleep,
                        onValueChange = { ciSleep = it; ciErrors = ciErrors - "sleep" },
                        singleLine = true,
                        isError = "sleep" in ciErrors,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SrGreen, unfocusedBorderColor = SrLine,
                            errorBorderColor = SrRed, focusedTextColor = SrText, unfocusedTextColor = SrText
                        )
                    )
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Stress (1–5)", "চাপ (১–৫)"), ciStress.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts, "stress" in ciErrors) {
                        ciStress = it; ciErrors = ciErrors - "stress"
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Mood (1–5)", "মন (১–৫)"), ciMood.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts, "mood" in ciErrors) {
                        ciMood = it; ciErrors = ciErrors - "mood"
                    }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Alone today?", "আজ একা ছিলেন?"), ynOpts.firstOrNull { it.first == ciAlone }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "alone" in ciErrors) {
                        ciAlone = it; ciErrors = ciErrors - "alone"
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Felt lonely?", "নিঃসঙ্গ লেগেছে?"), ynOpts.firstOrNull { it.first == ciLonely }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciLonely = it }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Felt bored?", "বোর লেগেছে?"), ynOpts.firstOrNull { it.first == ciBored }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciBored = it }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Phone at night?", "রাতে ফোন?"), ynOpts.firstOrNull { it.first == ciPhone }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "phone" in ciErrors) {
                        ciPhone = it; ciErrors = ciErrors - "phone"
                    }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Exam pressure?", "পরীক্ষার চাপ?"), ynOpts.firstOrNull { it.first == ciExam }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts, "exam" in ciErrors) {
                        ciExam = it; ciErrors = ciErrors - "exam"
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Hardest time tomorrow?", "কঠিন সময়?"), timeOpts.firstOrNull { it.first == ciTime }?.second ?: t(lang, "Not sure", "নিশ্চিত নই"), timeOpts) { ciTime = it }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Walked / exercised?", "হাঁটা বা ব্যায়াম?"), ynOpts.firstOrNull { it.first == ciExercise }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciExercise = it }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Useful activity?", "কাজের কাজ?"), ynOpts.firstOrNull { it.first == ciProductive }?.second ?: t(lang, "Choose", "বাছুন"), ynOpts) { ciProductive = it }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Energy (1–5)", "শক্তি (১–৫)"), ciEnergy.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciEnergy = it }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Mental clarity (1–5)", "মনোযোগ (১–৫)"), ciClarity.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciClarity = it }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Interest (1–5)", "আগ্রহ (১–৫)"), ciInterest.ifBlank { t(lang, "Choose", "বাছুন") }, scaleOpts) { ciInterest = it }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Sleep quality", "ঘুমের মান"), if (ciSleepQuality.isBlank()) t(lang, "Choose", "বাছুন") else tv(lang, ciSleepQuality), sqOpts) { ciSleepQuality = it }
                }
                Box(Modifier.weight(1f)) {
                    SrDropdown(t(lang, "Inactive in bed", "বিছানায় সময়"), if (ciBedTime.isBlank()) t(lang, "Choose", "বাছুন") else tv(lang, ciBedTime), btOpts) { ciBedTime = it }
                }
            }

            if (ciStatusErr.isNotBlank()) {
                Text(ciStatusErr, color = SrRed, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(14.dp))
            SrButton(t(lang, "Save check-in", "চেক-ইন সেভ"), modifier = Modifier.fillMaxWidth(), primary = true) {
                val errs = mutableSetOf<String>()
                val sl = ciSleep.toDoubleOrNull()
                if (sl == null || sl < 0 || sl > 24) errs.add("sleep")
                val st = ciStress.toIntOrNull(); if (st == null || st !in 1..5) errs.add("stress")
                val md = ciMood.toIntOrNull(); if (md == null || md !in 1..5) errs.add("mood")
                if (ciAlone.isBlank()) errs.add("alone")
                if (ciPhone.isBlank()) errs.add("phone")
                if (ciExam.isBlank()) errs.add("exam")
                ciErrors = errs
                if (errs.isNotEmpty()) {
                    ciStatusErr = t(lang, "Please fill in the highlighted fields (Sleep, Stress, Mood, Alone, Phone, Exam).", "লাল চিহ্নিত ঘরগুলো পূরণ করুন (ঘুম, চাপ, মন, একা, ফোন, পরীক্ষা)।")
                    return@SrButton
                }
                onSave(
                    Checkin(
                        sleep = sl!!, stress = st!!, mood = md!!,
                        alone = ciAlone == "yes", phone = ciPhone == "yes", exam = ciExam == "yes",
                        riskTime = ciTime,
                        lonely = if (ciLonely.isBlank()) null else ciLonely == "yes",
                        bored = if (ciBored.isBlank()) null else ciBored == "yes",
                        exercise = if (ciExercise.isBlank()) null else ciExercise == "yes",
                        productive = if (ciProductive.isBlank()) null else ciProductive == "yes",
                        energy = ciEnergy.toIntOrNull(),
                        clarity = ciClarity.toIntOrNull(),
                        interest = ciInterest.toIntOrNull(),
                        sleepQuality = ciSleepQuality,
                        bedTime = ciBedTime
                    )
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun DayDetailSheet(
    lang: String,
    dateStr: String,
    dayStatus: String?,
    checkin: Checkin?,
    logs: List<LogEntry>,
    highRisks: List<HighRiskEntry>,
    onDismiss: () -> Unit
) {
    val parsedDate = remember(dateStr) {
        try { LocalDate.parse(dateStr) } catch (_: Exception) { LocalDate.now() }
    }
    val locale = if (lang == "bn") java.util.Locale("bn", "BD") else java.util.Locale("en", "GB")
    val formattedDate = remember(parsedDate, lang) {
        parsedDate.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale))
    }
    val (statusLabel, statusColor) = when (dayStatus) {
        "c" -> t(lang, "Clean", "ক্লিন") to SrGreen
        "x" -> t(lang, "Relapse", "রিল্যাপ্স") to SrRed
        else -> t(lang, "Not marked", "চিহ্নিত নয়") to SrMute
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(SrBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formattedDate,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = SrText
                    )
                    Spacer(Modifier.height(6.dp))
                    SrPill(statusLabel, statusColor)
                }
                Spacer(Modifier.width(10.dp))
                SrButton(t(lang, "Close", "বন্ধ"), compact = true) { onDismiss() }
            }

            // 1. Daily Check-in Section
            SrCardBox {
                Text(
                    text = t(lang, "Daily Check-in", "দৈনিক চেক-ইন"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = SrText
                )
                Spacer(Modifier.height(10.dp))
                if (checkin == null) {
                    Text(
                        text = t(lang, "No check-in logged for this day.", "এই দিনের কোনো চেক-ইন সেভ করা নেই।"),
                        color = SrMute,
                        fontSize = 13.sp
                    )
                } else {
                    val yn = { b: Boolean? ->
                        when (b) {
                            true -> t(lang, "Yes", "হ্যাঁ")
                            false -> t(lang, "No", "না")
                            null -> "–"
                        }
                    }
                    val timeLabel = when (checkin.riskTime) {
                        "0" -> tv(lang, "12 AM–6 AM")
                        "1" -> tv(lang, "6 AM–12 PM")
                        "2" -> tv(lang, "12 PM–6 PM")
                        "3" -> tv(lang, "6 PM–12 AM")
                        else -> t(lang, "Not sure", "নিশ্চিত নই")
                    }
                    val metrics = buildList {
                        add(t(lang, "Sleep", "ঘুম") to "${checkin.sleep}h")
                        add(t(lang, "Stress", "চাপ") to "${checkin.stress}/5")
                        add(t(lang, "Mood", "মন") to "${checkin.mood}/5")
                        add(t(lang, "Energy", "শক্তি") to (checkin.energy?.let { "$it/5" } ?: "–"))
                        add(t(lang, "Clarity", "মনোযোগ") to (checkin.clarity?.let { "$it/5" } ?: "–"))
                        add(t(lang, "Interest", "আগ্রহ") to (checkin.interest?.let { "$it/5" } ?: "–"))
                        add(t(lang, "Alone", "একা") to yn(checkin.alone))
                        add(t(lang, "Phone at night", "রাতে ফোন") to yn(checkin.phone))
                        add(t(lang, "Exam pressure", "পরীক্ষার চাপ") to yn(checkin.exam))
                        if (checkin.lonely != null) add(t(lang, "Lonely", "নিঃসঙ্গ") to yn(checkin.lonely))
                        if (checkin.bored != null) add(t(lang, "Bored", "বোর") to yn(checkin.bored))
                        if (checkin.exercise != null) add(t(lang, "Exercise", "ব্যায়াম") to yn(checkin.exercise))
                        if (checkin.productive != null) add(t(lang, "Useful work", "কাজের কাজ") to yn(checkin.productive))
                        if (checkin.sleepQuality.isNotBlank()) add(t(lang, "Sleep quality", "ঘুমের মান") to tv(lang, checkin.sleepQuality))
                        if (checkin.bedTime.isNotBlank()) add(t(lang, "In bed", "বিছানায়") to tv(lang, checkin.bedTime))
                        add(t(lang, "Hardest time", "কঠিন সময়") to timeLabel)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        metrics.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (k, v) ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(SrTile)
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        Text(k, color = SrMute, fontSize = 11.5.sp)
                                        Text(v, color = SrText, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 2. Relapse & Resisted Urge Logs
            SrCardBox {
                Text(
                    text = t(lang, "Relapse & Resisted Logs (${logs.size})", "রিল্যাপ্স ও সামলানোর লগ (${logs.size})"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = SrText
                )
                Spacer(Modifier.height(10.dp))
                if (logs.isEmpty()) {
                    Text(
                        text = t(lang, "No relapse or urge logs recorded on this day.", "এই দিনে কোনো রিল্যাপ্স বা সামলানোর লগ নেই।"),
                        color = SrMute,
                        fontSize = 13.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        logs.forEach { entry ->
                            val isFall = entry.type == "fall"
                            val badgeColor = if (isFall) SrRed else SrGreen
                            val badgeText = if (isFall) t(lang, "Relapse", "রিল্যাপ্স") else t(lang, "Resisted", "সামলেছি")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SrTile)
                                    .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SrPill(badgeText, badgeColor)
                                    val meta = buildList {
                                        if (entry.time.isNotBlank()) add(entry.time)
                                        entry.intensity?.let { add("${t(lang, "Intensity", "তীব্রতা")} $it/5") }
                                        entry.duration?.let { add("${it}m") }
                                    }.joinToString(" • ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, color = SrMute, fontSize = 12.sp)
                                    }
                                }
                                if (entry.place.isNotEmpty()) {
                                    Text("${t(lang, "Place", "জায়গা")}: ${entry.place.joinToString(", ") { tv(lang, it) }}", fontSize = 13.sp, color = SrText)
                                }
                                if (entry.feel.isNotEmpty()) {
                                    Text("${t(lang, "Feelings", "অনুভূতি")}: ${entry.feel.joinToString(", ") { tv(lang, it) }}", fontSize = 13.sp, color = SrText)
                                }
                                if (entry.trig.isNotEmpty()) {
                                    Text("${t(lang, "Triggers", "কারণ")}: ${entry.trig.joinToString(", ") { tv(lang, it) }}", fontSize = 13.sp, color = SrText)
                                }
                                if (entry.act.isNotEmpty()) {
                                    Text("${t(lang, "Actions", "পদক্ষেপ")}: ${entry.act.joinToString(", ") { tv(lang, it) }}", fontSize = 13.sp, color = SrGreen)
                                }
                                if (entry.note.isNotBlank()) {
                                    Text("${t(lang, "Note", "নোট")}: ${entry.note}", fontSize = 13.sp, color = SrMute)
                                }
                                if (entry.plan.isNotBlank()) {
                                    Text("${t(lang, "Next plan", "পরের প্ল্যান")}: ${entry.plan}", fontSize = 13.sp, color = SrAmber)
                                }
                            }
                        }
                    }
                }
            }

            // 3. High-Risk / 10-min Reset Logs (if any)
            if (highRisks.isNotEmpty()) {
                SrCardBox {
                    Text(
                        text = t(lang, "10-Min Reset Logs (${highRisks.size})", "১০ মিনিটের রিসেট লগ (${highRisks.size})"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = SrText
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        highRisks.forEach { hr ->
                            val handled = hr.outcome == "handled"
                            val c = if (handled) SrGreen else SrRed
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SrTile)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SrPill(if (handled) t(lang, "Handled", "সামলেছি") else t(lang, "Happened", "হয়ে গেছে"), c)
                                    Text(hr.time.ifBlank { "–" }, color = SrMute, fontSize = 12.sp)
                                }
                                Text("${t(lang, "Action", "কাজ")}: ${tv(lang, hr.action)}", fontSize = 13.sp, color = SrText)
                                if (hr.state.isNotBlank()) {
                                    Text("${t(lang, "State", "অবস্থা")}: ${tv(lang, hr.state)}", fontSize = 12.5.sp, color = SrMute)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
