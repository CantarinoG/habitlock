package com.habitlock.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.habitlock.app.data.Snapshot
import com.habitlock.core.model.*
import com.habitlock.core.schedule.*
import java.time.LocalDate
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch

@Composable
fun SignInScreen(vm: MainViewModel, onBack: (() -> Unit)? = null) {
    var create by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy) return
        message = when {
            "@" !in email -> "Enter your email address."
            password.length < 8 -> "The password needs at least 8 characters."
            else -> null
        }
        if (message != null) return
        busy = true
        scope.launch { message = vm.authenticate(create, email.trim(), password); busy = false }
    }

    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).systemBarsPadding().padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (onBack != null) Header("", onBack)
            Title("Habitlock", 44.sp, Modifier.fillMaxWidth().padding(vertical = 60.dp), TextAlign.Center)
            Column {
                Field(
                    email, { email = it }, label = "Email",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                )
                Field(
                    password, { password = it }, label = "Password", visual = PasswordVisualTransformation(),
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    actions = KeyboardActions(onDone = { submit() }),
                )
                if (create) Muted("There is no way to recover a forgotten password, so keep it somewhere safe.", Modifier.padding(top = 12.dp))
                message?.let { Text(it, Modifier.padding(top = 12.dp), color = Colors.Fail) }
                Spacer(Modifier.height(22.dp))
                Btn(
                    if (busy) "One moment" else if (create) "Create account" else "Sign in",
                    Modifier.fillMaxWidth(), Tone.Main, enabled = !busy, onClick = ::submit,
                )
                if (onBack == null) {
                    Btn(
                        if (create) "I already have an account" else "Create an account",
                        Modifier.fillMaxWidth().padding(top = 8.dp), Tone.Quiet,
                    ) { create = !create; message = null }
                }
            }
        }
    }
}
