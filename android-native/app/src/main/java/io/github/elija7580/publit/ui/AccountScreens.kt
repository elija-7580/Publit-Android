// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.data.AccountStore
import io.github.elija7580.publit.data.AccountTicket
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.OrderHolder
import io.github.elija7580.publit.data.OrderRequest
import io.github.elija7580.publit.data.PublitAccount
import io.github.elija7580.publit.data.TicketOffer
import io.github.elija7580.publit.data.TicketPrice
import io.github.elija7580.publit.data.TicketProduct
import io.github.elija7580.publit.tickets.TicketPass
import io.github.elija7580.publit.tickets.TicketRecognizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// The Publit account in the app (AccountViews.swift on iOS): optional sign-in, tickets bought in Publit with a live code,
// buying from a route, and the opt-in sync of saved places and routes.

private fun openWeb(ctx: android.content.Context, url: String = PublitAccount.WEB_ACCOUNT) =
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

object TicketMoney {
    fun text(amount: Int, currency: String): String = runCatching {
        java.text.NumberFormat.getCurrencyInstance(L10n.locale).apply { this.currency = java.util.Currency.getInstance(currency) }.format(amount / 100.0)
    }.getOrDefault("%.2f %s".format(amount / 100.0, currency))
    fun text(p: TicketPrice) = text(p.amount, p.currency)
}

private fun validity(t: AccountTicket): String {
    val zone = ZoneId.systemDefault()
    val full = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(L10n.locale)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(L10n.locale)
    val from = t.validFrom.atZone(zone)
    val until = t.validUntil.atZone(zone)
    return "${from.format(full)} – ${(if (from.toLocalDate() == until.toLocalDate()) time else full).let(until::format)}"
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = RoundedCornerShape(14.dp), color = LocalInk.current.surface) {
        Column(content = content)
    }
}

@Composable
private fun Caption(text: String, color: Color = LocalInk.current.muted) =
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 6.dp))

@Composable
private fun Header(text: String) =
    Text(text, color = LocalInk.current.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 28.dp, top = 8.dp, bottom = 6.dp))

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, color: Color = LocalInk.current.ink, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(title, color = color, fontSize = 16.sp)
    }
}

/** A list entry made of several parts stacked (a lazy item alone would lay them over each other). */
private fun androidx.compose.foundation.lazy.LazyListScope.block(content: @Composable ColumnScope.() -> Unit) = item { Column(content = content) }

@Composable
private fun Hairline() = HorizontalDivider(color = LocalInk.current.hairline, modifier = Modifier.padding(horizontal = 16.dp))

/** The account is still being finished (Dec 2026: signing in does not work for everyone yet), so it says so. */
@Composable
fun BetaBadge() {
    val ink = LocalInk.current
    Text(L10n.t("Beta"), color = ink.onInk, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(ink.ink).padding(horizontal = 6.dp, vertical = 1.dp))
}

/** First entry of the account screen: what "beta" means here, and that Publit works without it. */
@Composable
fun AccountBetaNotice() {
    Card {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            BetaBadge()
            Spacer(Modifier.width(10.dp))
            Text(L10n.t("The Publit account is still in beta: signing in may not work yet. Everything else in Publit works without an account."),
                color = LocalInk.current.muted, fontSize = 13.sp)
        }
    }
}

/** The first entry on the Settings start page. */
@Composable
fun AccountSettingsRow(onClick: () -> Unit) {
    val ink = LocalInk.current
    val s by AccountStore.state.collectAsStateWithLifecycle()
    Card {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AccountCircle, null, Modifier.size(34.dp), tint = if (s.signedIn) Signature else ink.muted)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.user?.shownName?.ifEmpty { null } ?: L10n.t("Publit account"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(6.dp))
                    BetaBadge()
                }
                Text(if (s.signedIn) L10n.t("Signed in · tickets, saved routes") else L10n.t("Sign in (optional)"), color = ink.muted, fontSize = 13.sp)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = ink.muted)
        }
    }
}

@Composable
fun AccountScreen(onBack: () -> Unit) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AccountStore.state.collectAsStateWithLifecycle()
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(s.signedIn) { if (s.signedIn) AccountStore.refresh() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
            Text(L10n.t("Publit account"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        }
        LazyColumn(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { AccountBetaNotice() }
            if (!s.signedIn) {
                item { Card { SignInForm(Modifier.padding(16.dp)) } }
                item { Caption(L10n.t("With a Publit account your tickets are kept safe and also show on publit.eu and on another phone. If you like, your saved places and routes too. Publit works the same without an account.")) }
            } else {
                item {
                    Card {
                        Column(Modifier.padding(16.dp)) {
                            Text(s.user?.shownName.orEmpty(), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                            s.user?.email?.takeIf { it != s.user?.shownName }?.let { Text(it, color = ink.muted, fontSize = 14.sp) }
                        }
                    }
                }
                item { AccountSyncSection() }
                block {
                    Card {
                        ActionRow(Icons.Filled.OpenInBrowser, L10n.t("Manage on publit.eu")) { openWeb(ctx) }
                        Hairline()
                        ActionRow(Icons.AutoMirrored.Filled.Logout, L10n.t("Sign out")) { confirmSignOut = true }
                        Hairline()
                        ActionRow(Icons.Filled.Delete, L10n.t("Delete account"), ink.danger) { confirmDelete = true }
                    }
                    problem?.let { Caption(it, ink.danger) }
                }
            }
        }
    }
    if (confirmSignOut) AlertDialog(onDismissRequest = { confirmSignOut = false },
        title = { Text(L10n.t("Sign out on this phone?")) },
        text = { Text(L10n.t("Your tickets stay in your account and come back when you sign in again.")) },
        confirmButton = { TextButton({ confirmSignOut = false; scope.launch { AccountStore.signOut() } }) { Text(L10n.t("Sign out"), color = ink.danger) } },
        dismissButton = { TextButton({ confirmSignOut = false }) { Text(L10n.t("Cancel")) } })
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false; deletePassword = "" },
        title = { Text(L10n.t("Delete account?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(L10n.t("Your account, its saved places and routes are deleted for good. Tickets you bought stay valid on the phone that shows them."))
                if (s.security?.password != false) OutlinedTextField(deletePassword, { deletePassword = it }, label = { Text(L10n.t("Password")) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton({
                val pw = deletePassword
                confirmDelete = false; deletePassword = ""
                scope.launch { problem = runCatching { AccountStore.deleteAccount(pw) }.exceptionOrNull()?.message }
            }) { Text(L10n.t("Delete"), color = ink.danger) }
        },
        dismissButton = { TextButton({ confirmDelete = false; deletePassword = "" }) { Text(L10n.t("Cancel")) } })
}

/** E-mail and password, Google or Apple; also creating an account and a forgotten password. */
@Composable
fun SignInForm(modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AccountStore.state.collectAsStateWithLifecycle()
    val inBrowser by AccountStore.browserOpen.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var twoFactor by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { AccountStore.loadOptions() }

    fun attempt(block: suspend () -> String?) {
        busy = true; problem = null; notice = null
        scope.launch {
            try { twoFactor = block() } catch (e: Exception) { problem = e.message } finally { busy = false }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        s.providers.forEach { p ->
            OutlinedButton({ attempt { AccountStore.signIn(ctx, p.id) } }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy, shape = RoundedCornerShape(12.dp)) {
                Text(when (p.id) { "apple" -> L10n.t("Continue with Apple"); "google" -> L10n.t("Continue with Google"); else -> L10n.f("Continue with %@", p.name ?: p.id) }, color = ink.ink)
            }
        }
        if (inBrowser) TextButton({ AccountStore.cancelBrowser() }) { Text(L10n.t("Cancel")) }
        if (s.providers.isNotEmpty()) HorizontalDivider(color = ink.hairline)
        if (creating) OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(L10n.t("Name (optional)")) }, singleLine = true)
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text(L10n.t("E-mail address")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(L10n.t("Password")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = if (creating) ({ Text(L10n.t("At least 10 characters.")) }) else null)
        Button({ attempt { if (creating) AccountStore.register(email, password, name) else AccountStore.signIn(email, password) } },
            Modifier.fillMaxWidth().height(48.dp), enabled = !busy && email.contains('@') && password.length >= (if (creating) 10 else 1),
            shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
            if (busy && !inBrowser) CircularProgressIndicator(Modifier.size(18.dp), color = ink.onInk, strokeWidth = 2.dp)
            else Text(if (creating) L10n.t("Create account") else L10n.t("Sign in"), fontWeight = FontWeight.SemiBold)
        }
        Row {
            TextButton({ creating = !creating; problem = null }) { Text(if (creating) L10n.t("I already have an account") else L10n.t("Create a new account")) }
            if (!creating) TextButton({
                if (!email.contains('@')) { problem = L10n.t("Please check your entry."); return@TextButton }
                busy = true; problem = null
                scope.launch {
                    try { AccountStore.forgotPassword(email); notice = L10n.t("If there is an account with this address, a mail with a link is on its way.") }
                    catch (e: Exception) { problem = e.message } finally { busy = false }
                }
            }) { Text(L10n.t("Forgot password?")) }
        }
        notice?.let { Text(it, color = ink.muted, fontSize = 13.sp) }
        problem?.let { Text(it, color = ink.danger, fontSize = 13.sp) }
    }
    twoFactor?.let { ticket ->
        AlertDialog(onDismissRequest = { twoFactor = null; code = "" },
            title = { Text(L10n.t("Code from your authenticator app")) },
            text = { OutlinedTextField(code, { code = it }, label = { Text(L10n.t("Code")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = {
                TextButton({
                    val c = code; twoFactor = null; code = ""
                    attempt { AccountStore.finishTwoFactor(ticket, c); null }
                }) { Text(L10n.t("Sign in")) }
            },
            dismissButton = { TextButton({ twoFactor = null; code = "" }) { Text(L10n.t("Cancel")) } })
    }
}

/** Opt-in: saved places, connections and trips are kept in the account and shown on publit.eu. */
@Composable
fun AccountSyncSection() {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AccountStore.state.collectAsStateWithLifecycle()
    Column {
        Header(L10n.t("Saved places and routes"))
        Card {
            Row(Modifier.fillMaxWidth().clickable { scope.launch { AccountStore.setSync(!s.syncOn) } }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sync, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                Text(L10n.t("Keep saved places and routes in my account"), fontSize = 16.sp, modifier = Modifier.weight(1f))
                Switch(s.syncOn, { on -> scope.launch { AccountStore.setSync(on) } })
            }
            if (s.syncOn) {
                Hairline()
                ActionRow(Icons.Filled.OpenInBrowser, L10n.t("See them on publit.eu")) { openWeb(ctx) }
            }
        }
        when {
            s.syncProblem != null -> Caption(s.syncProblem!!, ink.danger)
            s.syncOn && s.lastSync != null -> Caption(L10n.f("Last synced %@",
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(L10n.locale).format(s.lastSync!!.atZone(ZoneId.systemDefault()))))
            else -> Caption(L10n.t("Off by default. When on, Home, Work, saved stops, places, connections and trips with all their details are kept in your account and shown on publit.eu. Turning it off deletes them there.") +
                " " + L10n.t("Your other phones with the same account get them too."))
        }
    }
}

@Composable
fun AccountTicketRow(t: AccountTicket, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.ConfirmationNumber, null, tint = if (t.isCurrent()) Signature else ink.muted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.name.text, fontSize = 16.sp)
            Text("${t.operator} · ${validity(t)}", color = ink.muted, fontSize = 13.sp)
            if (t.isRevoked) Text(L10n.t("Refunded, no longer valid"), color = ink.danger, fontSize = 13.sp)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = ink.muted)
    }
}

/** On the Tickets tab: the tickets bought in Publit, current first, past ones folded away. */
@Composable
fun AccountTicketsCard(onOpen: (String) -> Unit) {
    val ink = LocalInk.current
    val s by AccountStore.state.collectAsStateWithLifecycle()
    if (!s.signedIn) return
    LaunchedEffect(Unit) { AccountStore.refreshTickets() }
    var showPast by remember { mutableStateOf(false) }
    val now = Instant.now()
    val current = s.current(now)
    val past = s.past(now)
    Column {
        Text(L10n.t("My Publit tickets"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Card {
            if (current.isEmpty()) Text(L10n.t("No valid ticket right now. You buy tickets at a connection in the route planner."), color = ink.muted,
                fontSize = 14.sp, modifier = Modifier.padding(16.dp))
            current.forEachIndexed { i, e -> if (i > 0) Hairline(); AccountTicketRow(e.ticket) { onOpen(e.ticket.id) } }
            if (past.isNotEmpty()) {
                Hairline()
                Row(Modifier.fillMaxWidth().clickable { showPast = !showPast }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(L10n.t("Past tickets"), modifier = Modifier.weight(1f)); Text("${past.size}", color = ink.muted)
                }
                if (showPast) past.forEach { e -> Hairline(); AccountTicketRow(e.ticket) { onOpen(e.ticket.id) } }
            }
        }
    }
}

/** One ticket: the code to show (live from this phone, renewed every 10 seconds) and its details. */
@Composable
fun AccountTicketScreen(id: String, onBack: () -> Unit) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AccountStore.state.collectAsStateWithLifecycle()
    val t = s.tickets.firstOrNull { it.ticket.id == id }?.ticket
    var moving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = Instant.now() } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back")) }
            Text(L10n.t("Ticket"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        }
        if (t == null) return@Column
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (t.isCurrent(now)) {
                            if (t.live == true && !AccountStore.isOnThisPhone(t)) {
                                Icon(Icons.Filled.PhoneAndroid, null, Modifier.size(40.dp), tint = ink.muted)
                                Text(L10n.t("This ticket is shown on another phone or in the browser. Bring it here to show it on this phone; the other copy then stops counting."),
                                    color = ink.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                                Button({
                                    moving = true; problem = null
                                    scope.launch { try { AccountStore.moveHere(t) } catch (e: Exception) { problem = e.message } finally { moving = false } }
                                }, enabled = !moving, colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                                    Text(L10n.t("Show on this phone"))
                                    if (moving) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(16.dp), color = ink.onInk, strokeWidth = 2.dp) }
                                }
                            } else {
                                val text = remember(t, now) { AccountStore.code(t, now) }
                                val bitmap = remember(text) {
                                    text?.let { TicketRecognizer.renderCode(TicketPass.Barcode(format(t.symbology), message = it), 900, 900) }
                                }
                                bitmap?.let {
                                    Image(it.asImageBitmap(), null, filterQuality = FilterQuality.None,
                                        modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).padding(12.dp)
                                            .semantics { contentDescription = L10n.t("Ticket code") })
                                }
                                if (t.live == true) Text(L10n.t("Live code, renewed every 10 seconds"), color = ink.muted, fontSize = 12.sp)
                            }
                        }
                        Text(t.name.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, textAlign = TextAlign.Center)
                        Text(t.operator, color = ink.muted)
                        Text(validity(t), fontSize = 14.sp)
                        if (t.isRevoked) Text(L10n.t("Refunded, no longer valid"), color = ink.danger, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
            t.description?.text?.takeIf { it.isNotBlank() }?.let { d ->
                block { Header(L10n.t("Valid for")); Card { Text(d, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) } }
            }
            block {
                Card {
                    Row(Modifier.padding(16.dp)) { Text(L10n.t("Ticket number"), Modifier.weight(1f)); Text(t.id, color = ink.muted) }
                    if (t.amount != null && t.currency != null) {
                        Hairline()
                        Row(Modifier.padding(16.dp)) { Text(L10n.t("Price"), Modifier.weight(1f)); Text(TicketMoney.text(t.amount, t.currency), color = ink.muted) }
                    }
                    Hairline()
                    ActionRow(Icons.Filled.OpenInBrowser, L10n.t("Print, Wallet or pass on: on publit.eu")) { openWeb(ctx) }
                }
                problem?.let { Caption(it, ink.danger) }
            }
        }
    }
}

private fun format(symbology: String?) = when (symbology?.lowercase()) {
    "aztec" -> TicketPass.Barcode.Format.AZTEC
    "pdf417" -> TicketPass.Barcode.Format.PDF417
    "code128" -> TicketPass.Barcode.Format.CODE128
    "datamatrix", "data_matrix" -> TicketPass.Barcode.Format.DATA_MATRIX
    else -> TicketPass.Barcode.Format.QR
}

/** In a connection's details: the tickets Publit sells for it, bought here in a sheet. Nothing when there are none. */
@Composable
fun PublitTicketBuyCard(it: Itinerary, onOpenTicket: (String) -> Unit = {}) {
    val ink = LocalInk.current
    var found by remember(it) { mutableStateOf<Pair<List<TicketOffer>, TicketPrice?>?>(null) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(it) { if (it.legs.any { l -> l.isTransit }) found = AccountStore.offers(it) }
    val offers = found?.first.orEmpty()
    if (offers.isEmpty()) return
    val total = found?.second
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(L10n.t("Tickets from Publit"), fontWeight = FontWeight.SemiBold)
            Text(offers.joinToString(", ") { o -> "${o.name.text} (${o.operator})" }, color = ink.muted, fontSize = 14.sp)
            Button({ open = true }, Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                Icon(Icons.Filled.ConfirmationNumber, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(total?.let { p -> L10n.f("Buy ticket · %@", TicketMoney.text(p)) } ?: L10n.t("Buy ticket"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (open) BuyTicketSheet(offers, it, onOpenTicket) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuyTicketSheet(offers: List<TicketOffer>, itinerary: Itinerary, onOpenTicket: (String) -> Unit, onDismiss: () -> Unit) {
    val ink = LocalInk.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by AccountStore.state.collectAsStateWithLifecycle()
    val inBrowser by AccountStore.browserOpen.collectAsStateWithLifecycle()
    val products = remember { mutableStateMapOf<String, TicketProduct>() }
    var travellers by remember { mutableIntStateOf(1) }
    var holderName by remember { mutableStateOf("") }
    var holderBorn by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val bought = remember { mutableStateListOf<AccountTicket>() }
    LaunchedEffect(offers) {
        for (o in offers) if (products[o.productId] == null) {
            try { products[o.productId] = AccountStore.product(o.productId) } catch (e: Exception) { problem = e.message }
        }
    }
    val needsHolder = products.values.any { it.needsHolder }
    val anyGroup = products.values.any { it.isGroup }
    val sum = offers.sumOf { o -> o.price.amount * (if (products[o.productId]?.isGroup == true) 1 else travellers) }
    val holderOK = !needsHolder || (holderName.trim().length >= 3 && (holderBorn.toIntOrNull() ?: 0) >= 1900)

    fun buy() {
        busy = true; problem = null
        scope.launch {
            val departure = itinerary.legs.firstOrNull { it.isTransit }?.startTime ?: itinerary.startTime
            val zone = ZoneId.systemDefault()
            try {
                for (o in offers) {
                    val p = products[o.productId] ?: continue
                    var start: String? = null
                    if (p.start == "chosen" && departure.isAfter(Instant.now().plusSeconds(300))) {
                        val day = departure.atZone(zone).toLocalDate()
                        start = when {
                            p.wholeDays && day == LocalDate.now(zone) -> null
                            p.wholeDays -> day.atStartOfDay(zone).toInstant().toString()
                            else -> departure.toString()
                        }
                    }
                    val request = OrderRequest(
                        productId = o.productId, travellers = if (p.isGroup) 1 else travellers, start = start,
                        od = if (p.needsRoute) o.od else null,
                        holder = if (p.needsHolder) OrderHolder(holderName.trim(), holderBorn.toIntOrNull() ?: 0) else null,
                        deviceKey = AccountStore.deviceKey, locale = AccountStore.language)
                    bought.add(AccountStore.buy(ctx, request))
                }
            } catch (e: Exception) {
                problem = e.message
            } finally { busy = false }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = ink.ground) {
        LazyColumn(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Text(L10n.t("Buy ticket"), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            if (bought.isNotEmpty()) {
                item {
                    Card {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, null, tint = Signature); Spacer(Modifier.width(10.dp))
                            Text(L10n.t("Bought. The ticket is in your account and on the Tickets tab."))
                        }
                        bought.forEach { t -> Hairline(); AccountTicketRow(t) { onDismiss(); onOpenTicket(t.id) } }
                    }
                }
                item { TextButton(onDismiss, Modifier.padding(horizontal = 12.dp)) { Text(L10n.t("Done")) } }
                return@LazyColumn
            }
            block {
                Header(if (offers.size == 1) L10n.t("Ticket") else L10n.t("Tickets"))
                Card {
                    offers.forEachIndexed { i, o ->
                        if (i > 0) Hairline()
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row { Text(o.name.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text(TicketMoney.text(o.price)) }
                            Text(o.operator, color = ink.muted, fontSize = 14.sp)
                            val from = o.od?.from?.name; val to = o.od?.to?.name
                            if (from != null && to != null) Text("$from → $to", color = ink.muted, fontSize = 13.sp)
                            products[o.productId]?.description?.text?.takeIf { it.isNotBlank() }?.let { Text(it, color = ink.muted, fontSize = 13.sp) }
                        }
                    }
                }
            }
            if (!s.signedIn) {
                item { Caption(L10n.t("Tickets you buy are kept in your Publit account, so they are safe and also on publit.eu.")) }
                item { AccountBetaNotice() }
                item { Card { SignInForm(Modifier.padding(16.dp)) } }
                return@LazyColumn
            }
            if (!anyGroup || offers.size > 1) item {
                Card {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(L10n.f("Travellers: %d", travellers), modifier = Modifier.weight(1f))
                        TextButton({ if (travellers > 1) travellers-- }, enabled = travellers > 1) { Text("−", fontSize = 20.sp) }
                        TextButton({ if (travellers < 9) travellers++ }, enabled = travellers < 9) { Text("+", fontSize = 20.sp) }
                    }
                }
            }
            if (needsHolder) block {
                Header(L10n.t("Personal ticket"))
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(holderName, { holderName = it }, Modifier.fillMaxWidth(), label = { Text(L10n.t("Full name")) }, singleLine = true)
                        OutlinedTextField(holderBorn, { holderBorn = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(), label = { Text(L10n.t("Year of birth")) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                }
                Caption(L10n.t("The name is printed on the ticket and checked against an ID."))
            }
            block {
                Button({ buy() }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(50.dp),
                    enabled = !busy && holderOK && products.size >= offers.map { it.productId }.toSet().size,
                    shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = ink.ink, contentColor = ink.onInk)) {
                    Text(L10n.f("Pay %@", TicketMoney.text(sum, offers.firstOrNull()?.price?.currency ?: "EUR")), fontWeight = FontWeight.SemiBold)
                    if (busy) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(16.dp), color = ink.onInk, strokeWidth = 2.dp) }
                }
                if (inBrowser) TextButton({ AccountStore.cancelBrowser() }, Modifier.padding(horizontal = 12.dp)) { Text(L10n.t("Cancel")) }
                Caption(L10n.t("You pay on Stripe's secure page (card, Google Pay). The ticket is bound to this phone and shows a live code."))
                problem?.let { Caption(it, ink.danger) }
            }
        }
    }
}

/** The ticket cards of a connection: Publit's own tickets first, then the operators' links. */
@Composable
fun ConnectionTickets(it: Itinerary) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PublitTicketBuyCard(it)
        TicketLinksCard(it)
    }
}
