package com.htv.techforge.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.net.toUri
import com.htv.techforge.api.ApiError
import com.htv.techforge.api.EnrollmentResponse
import com.htv.techforge.auth.LoginOutcome
import com.htv.techforge.i18n.t
import com.htv.techforge.ui.theme.Space
import com.htv.techforge.ui.theme.TouchTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Các hành động đăng nhập mà màn hình cần (do [AuthViewModel] cung cấp). */
interface LoginActions {
    suspend fun login(username: String, password: String): LoginOutcome
    suspend fun verifyMfa(challengeId: String, code: String?, recoveryCode: String?)
    suspend fun beginEnrollment(challengeId: String): EnrollmentResponse
    suspend fun confirmEnrollment(challengeId: String, code: String)
}

private sealed interface Step {
    data object Password : Step
    data class Verify(val challengeId: String) : Step
    data class Enroll(val challengeId: String, val enrollment: EnrollmentResponse?) : Step
}

/** Bước MFA không còn dùng được (hết hạn, sai quá nhiều lần): đăng nhập lại từ đầu. */
private val CHALLENGE_GONE = setOf("IDENTITY-4014", "IDENTITY-4045")

/** Mã 6 số: bỏ mọi thứ không phải chữ số. */
internal fun cleanCode(input: String): String = input.filter(Char::isDigit).take(6)

@Composable
fun LoginScreen(actions: LoginActions) {
    var step by remember { mutableStateOf<Step>(Step.Password) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var useRecovery by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiError?>(null) }
    val scope = rememberCoroutineScope()

    fun run(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                error = e
                code = ""
                if (e.code in CHALLENGE_GONE) step = Step.Password
            } finally {
                busy = false
            }
        }
    }

    fun submitPassword() {
        if (username.isBlank() || password.isEmpty()) return
        run {
            val outcome = actions.login(username.trim(), password)
            password = "" // không giữ mật khẩu trong bộ nhớ lâu hơn cần thiết
            if (outcome is LoginOutcome.Mfa) {
                code = ""
                recoveryCode = ""
                useRecovery = false
                step = if (outcome.enroll) Step.Enroll(outcome.challengeId, null) else Step.Verify(outcome.challengeId)
                if (outcome.enroll) step = Step.Enroll(outcome.challengeId, actions.beginEnrollment(outcome.challengeId))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.s5),
        verticalArrangement = Arrangement.spacedBy(Space.s4, alignment = Alignment.CenterVertically),
    ) {
        when (val current = step) {
            Step.Password -> {
                Text(t("login.title"), style = MaterialTheme.typography.headlineMedium)
                error?.let { ErrorNotice(it) }
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(100) },
                    label = { Text(t("login.username")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(128) },
                    label = { Text(t("login.password")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitPassword() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                )
                PrimaryButton(
                    text = if (busy) t("login.submitting") else t("login.submit"),
                    enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                    onClick = ::submitPassword,
                )
            }

            is Step.Verify -> {
                Text(t("mfa.verify.title"), style = MaterialTheme.typography.headlineMedium)
                error?.let { ErrorNotice(it) }
                if (useRecovery) {
                    OutlinedTextField(
                        value = recoveryCode,
                        onValueChange = { recoveryCode = it.take(20) },
                        label = { Text(t("mfa.recoveryCode")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(t("mfa.verify.hint"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CodeField(code, onChange = { code = cleanCode(it) })
                }
                PrimaryButton(
                    text = if (busy) t("mfa.verify.submitting") else t("mfa.verify.submit"),
                    enabled = !busy && (if (useRecovery) recoveryCode.isNotBlank() else code.length == 6),
                    onClick = {
                        run {
                            if (useRecovery) actions.verifyMfa(current.challengeId, null, recoveryCode.trim())
                            else actions.verifyMfa(current.challengeId, code, null)
                        }
                    },
                )
                TextButton(onClick = { useRecovery = !useRecovery }) {
                    Text(if (useRecovery) t("mfa.useCode") else t("mfa.useRecovery"))
                }
                TextButton(onClick = { step = Step.Password; error = null }) { Text(t("common.back")) }
            }

            is Step.Enroll -> {
                Text(t("mfa.enroll.title"), style = MaterialTheme.typography.headlineMedium)
                Text(t("mfa.enroll.required"))
                error?.let { ErrorNotice(it) }
                val enrollment = current.enrollment
                if (enrollment == null) {
                    Text(t("common.loading"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    EnrollmentHelp(enrollment)
                    CodeField(code, onChange = { code = cleanCode(it) })
                    PrimaryButton(
                        text = if (busy) t("mfa.verify.submitting") else t("mfa.enroll.submit"),
                        enabled = !busy && code.length == 6,
                        onClick = { run { actions.confirmEnrollment(current.challengeId, code) } },
                    )
                }
                TextButton(onClick = { step = Step.Password; error = null }) { Text(t("common.back")) }
            }
        }
    }
}

/**
 * Trên điện thoại không quét được QR hiện trên chính nó: mở thẳng ứng dụng xác thực bằng liên kết otpauth://, hoặc
 * chép khóa để gõ tay.
 */
@Composable
private fun EnrollmentHelp(enrollment: EnrollmentResponse) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var noApp by remember { mutableStateOf(false) }
    Button(
        onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, enrollment.otpauthUri.toUri()))
            } catch (_: ActivityNotFoundException) {
                noApp = true
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
    ) { Text(t("mfa.enroll.openApp")) }
    if (noApp) Text(t("mfa.enroll.scan"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(t("mfa.enroll.manual"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    SelectionContainer { Text(enrollment.secret, fontFamily = FontFamily.Monospace) }
    OutlinedButton(onClick = { copySensitive(context, enrollment.secret); copied = true }) {
        Text(if (copied) t("mfa.enroll.copied") else t("mfa.enroll.copy"))
    }
}

/** Danh sách mã khôi phục, chỉ hiện một lần. Người dùng bấm xác nhận đã cất mới đi tiếp. */
@Composable
fun RecoveryCodesScreen(codes: List<String>, onDone: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.s5),
        verticalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        Text(t("mfa.recovery.title"), style = MaterialTheme.typography.headlineMedium)
        Text(t("mfa.recovery.hint"))
        SelectionContainer {
            Column { codes.forEach { Text(it, fontFamily = FontFamily.Monospace) } }
        }
        OutlinedButton(onClick = { copySensitive(context, codes.joinToString("\n")); copied = true }) {
            Text(if (copied) t("mfa.enroll.copied") else t("mfa.enroll.copy"))
        }
        PrimaryButton(text = t("mfa.recovery.done"), enabled = true, onClick = onDone)
    }
}

@Composable
private fun CodeField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(t("mfa.code")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
    )
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
        Text(text)
    }
}

/** Chép vào bộ nhớ tạm và đánh dấu là nhạy cảm (Android 13+ không hiện nội dung trong thông báo đã chép). */
private fun copySensitive(context: Context, text: String) {
    val clip = ClipData.newPlainText("tech-forge", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}
