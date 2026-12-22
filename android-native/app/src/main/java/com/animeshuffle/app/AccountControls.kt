package com.animeshuffle.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
internal fun AccountControls(state: ShuffleState, vm: ShuffleViewModel) {
    val account = state.account
    val context = LocalContext.current
    var form by remember(account) { mutableStateOf("") }
    var user by remember(account) { mutableStateOf("") }
    var password by remember(account) { mutableStateOf("") }
    var confirmation by remember(account) { mutableStateOf("") }
    var selected by remember(account) { mutableStateOf(emptySet<Long>()) }
    var browserError by remember { mutableStateOf(false) }
    val enabled = state.ready && !state.syncing && !state.busy
    fun authorize() {
        browserError=false
        vm.startMal { url ->
            browserError=runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
            }.isFailure
        }
    }
    if (BuildCatalog.isFixture) {
        Text("Offline sample profile",color=MutedColor)
        return
    }
    if(state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(state.syncMessage.isNotBlank()) Text(state.syncMessage,color=AccentColor,fontSize=14.sp)
    if(browserError) Text("Open MyAnimeList with a browser installed on this device.",color=MaterialTheme.colorScheme.error)
    if(account==null) {
        if(form.isEmpty()) {
            OutlinedButton(onClick={form="Sign in"},enabled=enabled,modifier=Modifier.fillMaxWidth()) {
                Text("Sign in or create an account")
            }
        } else {
            val register=form=="Create account"
            OutlinedTextField(user,{user=it},singleLine=true,label={Text("Username")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(password,{password=it},singleLine=true,label={Text("Password")},
                visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                modifier=Modifier.fillMaxWidth())
            if(register) Text("Use 3–24 letters, numbers or underscores. Choose a password of 12–128 characters.",fontSize=13.sp,color=MutedColor)
            Button(onClick={ vm.signIn(user,password,register);password="" },
                enabled=enabled && user.trim().matches(Regex("[A-Za-z0-9_]{3,24}")) &&
                    password.length in (if(register) 12 else 1)..128,modifier=Modifier.fillMaxWidth()) { Text(form) }
            TextButton(onClick={form=if(register) "Sign in" else "Create account";password=""}) {
                Text(if(register) "Use an existing account" else "Create account")
            }
            TextButton(onClick={form="";password=""}) { Text("Cancel") }
        }
        Text("Guest choices stay separate. You can copy them after signing in.",color=MutedColor,fontSize=13.sp)
    } else {
        Text("Signed in as ${account.name}",fontWeight=FontWeight.Bold)
        Row {
            Button(onClick={vm.syncNow()},enabled=enabled) {Text("Sync now")}
            TextButton(onClick={confirmation="Sign out"},enabled=enabled) {Text("Sign out")}
        }
        Text("Reactions and saved titles sync with your Anime Shuffle account. Offline edits retry when you return.",color=MutedColor,fontSize=13.sp)
        OutlinedButton(onClick={confirmation="Copy guest choices"},enabled=enabled) {Text("Copy guest choices")}
    }
    HorizontalDivider(color=LineColor)
    Text("MyAnimeList",fontWeight=FontWeight.Bold)
    if(account?.linked!=true) {
        Button(onClick={authorize()},enabled=enabled,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(10.dp)) {
            Text(if(account==null) "Sign in with MyAnimeList" else "Connect MyAnimeList")
        }
        Text(if(account==null) "Already have an Anime Shuffle username? Sign in above first to link that account."
            else "Authorize MyAnimeList in your browser. Your Plan to Watch list will appear in Watchlist.",
            color=MutedColor,fontSize=13.sp)
        TextButton(onClick={
            runCatching {
                context.startActivity(Intent(if(android.os.Build.VERSION.SDK_INT>=31) android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
                    else android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${context.packageName}")))
            }
        }) { Text("Manage supported links") }
    } else {
        Text(if(state.mal.name.isBlank()) "Connected · Sync to load your list" else
            "${state.mal.name} · ${state.mal.statuses.size} titles · ${state.mal.plans.size} planned")
        Text("Sync now refreshes your list. Send missing saves to Plan to Watch only when you choose. Existing entries and scores stay unchanged.",
            color=MutedColor,fontSize=13.sp)
        OutlinedButton(enabled=enabled && state.unsent.isNotEmpty() && state.mal.name.isNotBlank(),onClick={
            selected=state.unsent;confirmation="Add to Plan to Watch"
        }) {Text("Send missing saves (${state.unsent.size})")}
        if(account.provider=="local") TextButton(onClick={confirmation="Disconnect MyAnimeList"},enabled=enabled) {
            Text("Disconnect MyAnimeList")
        }
    }
    if(confirmation.isNotEmpty()) AlertDialog(onDismissRequest={confirmation=""},
        title={Text(confirmation)},text={Text(when(confirmation){
            "Copy guest choices" -> "Copy guest reactions and saves into ${account?.name}? Existing account choices take priority."
            "Add to Plan to Watch" -> "Add up to ${selected.size} missing titles to ${state.mal.name} on MyAnimeList? Undo in Discover does not remove them from MyAnimeList."
            "Disconnect MyAnimeList" -> "Unlink this MyAnimeList account across devices? Your MyAnimeList entries will stay intact."
            else -> "Return to your separate guest profile? Any unsynced changes will wait for this account to sign back in."
        })},confirmButton={TextButton(enabled=enabled,onClick={
            when(confirmation) {
                "Copy guest choices" -> vm.mergeGuest()
                "Add to Plan to Watch" -> vm.sendMissing(selected)
                "Disconnect MyAnimeList" -> vm.unlink()
                else -> vm.signOut()
            }
            confirmation=""
        }) {Text("Confirm")}},dismissButton={TextButton(onClick={confirmation=""}) {Text("Cancel")}})
}
