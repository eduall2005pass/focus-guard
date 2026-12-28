package com.focusguard.streakreport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusguard.data.security.SecurityPinManager
import com.focusguard.streakreport.logic.StringsBn.t
import com.focusguard.streakreport.ui.theme.*
import com.focusguard.study.filter.DomainBlocklistRepository
import com.focusguard.study.filter.FilterSource
import com.focusguard.ui.components.EnterSecurityPinDialog
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed class PendingAdminAction {
    data class DeleteSource(val source: FilterSource) : PendingAdminAction()
    data class DisableSource(val source: FilterSource) : PendingAdminAction()
}

@Composable
fun BlocklistFiltersCard(lang: String) {
    val ctx = LocalContext.current
    val repo = remember(ctx) { DomainBlocklistRepository.getInstance(ctx) }
    val pinManager = remember(ctx) { SecurityPinManager(ctx) }
    val state by repo.uiState.collectAsState()

    var showAddDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf("") }
    var actionNotice by remember { mutableStateOf("") }
    var pendingAdminAction by remember { mutableStateOf<PendingAdminAction?>(null) }

    LaunchedEffect(Unit) {
        repo.refreshStateAsync()
        repo.ensureBuiltInSeededAsync()
    }

    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    fun requestProtectedAction(action: PendingAdminAction) {
        if (!pinManager.isPinSet()) {
            actionNotice = t(
                lang,
                "Set an Admin PIN first in Admin Console before disabling or deleting a filter.",
                "ফিল্টার বন্ধ বা মুছতে আগে Admin Console-এ Admin PIN সেট করুন।"
            )
            return
        }
        pendingAdminAction = action
    }

    SrCardBox(modifier = Modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = t(lang, "Blocklist Filters (AdGuard Style)", "ব্লকলিস্ট ফিল্টার (AdGuard স্টাইল)"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.5.sp,
                    color = SrText
                )
                Text(
                    text = t(
                        lang,
                        "${numFmt.format(state.totalBlockedDomains)} active domains",
                        "${numFmt.format(state.totalBlockedDomains)} টি সক্রিয় ডোমেইন"
                    ),
                    color = SrGreen,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = if (state.lastUpdatedAll > 0L) {
                    dateFmt.format(Date(state.lastUpdatedAll))
                } else {
                    t(lang, "Built-in", "বিল্ট-ইন")
                },
                color = SrMute,
                fontSize = 11.sp
            )
        }

        if (state.isBusy) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = SrGreen,
                trackColor = SrTile
            )
        }

        if (state.statusMessage.isNotBlank()) {
            Text(
                text = state.statusMessage,
                color = SrMute,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (actionNotice.isNotBlank()) {
            Text(
                text = actionNotice,
                color = SrAmber,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SrButton(
                text = if (state.isBusy) t(lang, "Updating...", "আপডেট হচ্ছে...") else t(lang, "Update All Now", "সব আপডেট করুন"),
                modifier = Modifier.weight(1f),
                primary = true
            ) {
                if (!state.isBusy) {
                    actionNotice = ""
                    repo.updateAllEnabledSourcesAsync()
                }
            }
            SrButton(
                text = t(lang, "Add URL", "URL যোগ"),
                compact = true
            ) {
                newName = ""
                newUrl = ""
                addError = ""
                showAddDialog = true
            }
        }

        Spacer(Modifier.height(10.dp))
        state.sources.forEachIndexed { idx, src ->
            if (idx > 0) {
                HorizontalDivider(color = SrLine, modifier = Modifier.padding(vertical = 8.dp))
            } else {
                HorizontalDivider(color = SrLine, modifier = Modifier.padding(bottom = 8.dp))
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = src.name,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.5.sp,
                            color = SrText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(numFmt.format(src.domainCount))
                            append(t(lang, " domains", " ডোমেইন"))
                            if (src.isBuiltIn) {
                                append(" • ")
                                append(t(lang, "Protected", "সুরক্ষিত"))
                            } else if (src.lastUpdated > 0L) {
                                append(" • ")
                                append(dateFmt.format(Date(src.lastUpdated)))
                            }
                        }
                        Text(meta, color = SrMute, fontSize = 11.5.sp)
                    }
                    Switch(
                        checked = src.enabled,
                        enabled = !src.isBuiltIn,
                        onCheckedChange = { wantEnable ->
                            if (wantEnable) {
                                repo.setSourceEnabledAsync(src.id, true)
                                actionNotice = ""
                            } else {
                                requestProtectedAction(PendingAdminAction.DisableSource(src))
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = SrGreen)
                    )
                }

                if (!src.isBuiltIn && src.url.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = src.url,
                            color = SrMute,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Text(
                            text = t(lang, "Delete (PIN)", "মুছুন (PIN)"),
                            color = SrRed,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SrRed.copy(alpha = 0.12f))
                                .border(1.dp, SrRed.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                .clickable {
                                    requestProtectedAction(PendingAdminAction.DeleteSource(src))
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (src.lastError.isNotBlank()) {
                    Text(
                        text = t(lang, "Error: ", "ত্রুটি: ") + src.lastError,
                        color = SrRed,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = SrCard,
            title = {
                Text(
                    t(lang, "Add Blocklist URL", "ব্লকলিস্ট URL যোগ করুন"),
                    color = SrText,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        t(
                            lang,
                            "Supports plain domain lists, hosts files (0.0.0.0 domain), and Adblock syntax (||domain^).",
                            "Plain domain, hosts (0.0.0.0 domain) এবং Adblock (||domain^) ফরম্যাট সাপোর্ট করে।"
                        ),
                        color = SrMute,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it.take(60) },
                        label = { Text(t(lang, "List name (optional)", "লিস্টের নাম (ঐচ্ছিক)"), color = SrMute) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SrGreen,
                            unfocusedBorderColor = SrLine,
                            focusedTextColor = SrText,
                            unfocusedTextColor = SrText
                        )
                    )
                    OutlinedTextField(
                        value = newUrl,
                        onValueChange = { newUrl = it.trim(); addError = "" },
                        label = { Text(t(lang, "Filter URL (https://...)", "ফিল্টার URL (https://...)"), color = SrMute) },
                        singleLine = true,
                        isError = addError.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SrGreen,
                            unfocusedBorderColor = SrLine,
                            errorBorderColor = SrRed,
                            focusedTextColor = SrText,
                            unfocusedTextColor = SrText
                        )
                    )
                    if (addError.isNotBlank()) {
                        Text(addError, color = SrRed, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    repo.addCustomUrlAsync(newName, newUrl) { result ->
                        result.fold(
                            onSuccess = {
                                showAddDialog = false
                                actionNotice = t(
                                    lang,
                                    "Added '${it.name}'. Tap 'Update All Now' to download.",
                                    "'${it.name}' যোগ হয়েছে। ডাউনলোড করতে 'সব আপডেট করুন' চাপুন।"
                                )
                            },
                            onFailure = { err ->
                                addError = err.message ?: t(lang, "Invalid URL", "সঠিক URL দিন")
                            }
                        )
                    }
                }) {
                    Text(t(lang, "Add", "যোগ করুন"), color = SrGreen, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(t(lang, "Cancel", "বাতিল"), color = SrMute)
                }
            }
        )
    }

    pendingAdminAction?.let { action ->
        EnterSecurityPinDialog(
            pinManager = pinManager,
            onPinVerified = {
                when (action) {
                    is PendingAdminAction.DeleteSource -> {
                        repo.removeCustomSourceAsync(action.source.id) {
                            actionNotice = t(
                                lang,
                                "Deleted '${action.source.name}'.",
                                "'${action.source.name}' মুছে ফেলা হয়েছে।"
                            )
                        }
                    }
                    is PendingAdminAction.DisableSource -> {
                        repo.setSourceEnabledAsync(action.source.id, false) {
                            actionNotice = t(
                                lang,
                                "Disabled '${action.source.name}'.",
                                "'${action.source.name}' বন্ধ করা হয়েছে।"
                            )
                        }
                    }
                }
                pendingAdminAction = null
            },
            onCancel = { pendingAdminAction = null }
        )
    }
}
