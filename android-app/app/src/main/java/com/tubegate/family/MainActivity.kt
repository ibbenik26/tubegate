package com.tubegate.family

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val TEACHER_PORTAL_URL = "https://tubegate-livid.vercel.app/teacher"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TubeGateSchoolRoot()
                }
            }
        }
    }
}

@Composable
fun TubeGateSchoolRoot() {
    val context = LocalContext.current
    val store = remember { GateStateStore(context) }
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(store.getDeviceMode()) }
    var classCode by remember { mutableStateOf("") }
    var studentName by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
    }

    when (mode) {
        "teacher" -> {
            TeacherPortalWebView(
                url = TEACHER_PORTAL_URL,
                onSwitchRole = {
                    store.setDeviceMode("unset")
                    mode = "unset"
                }
            )
        }

        "child" -> {
            StudentDashboardScreen(
                store = store,
                onActivateVpn = {
                    val prep = VpnService.prepare(context)
                    if (prep != null) vpnLauncher.launch(prep)
                    else context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
                },
                onOpenAccessibility = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onEnableDeviceAdmin = {
                    val comp = ComponentName(context, AdminReceiver::class.java)
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                        putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Prevents students from uninstalling TubeGate during school hours."
                        )
                    }
                    context.startActivity(intent)
                }
            )
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "TubeGate School",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Earn YouTube & Social Media time by completing classroom quizzes",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(28.dp))

                Button(
                    onClick = {
                        store.setDeviceMode("teacher")
                        mode = "teacher"
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("I'm a Teacher / School Admin")
                }

                Spacer(Modifier.height(24.dp))
                HorizontalDivider()
                Spacer(Modifier.height(24.dp))

                OutlinedTextField(
                    value = studentName,
                    onValueChange = { studentName = it },
                    label = { Text("Student Full Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = classCode,
                    onValueChange = { if (it.length <= 6) classCode = it.uppercase() },
                    label = { Text("6-Digit Classroom Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        scope.launch {
                            statusMsg = "Joining classroom..."
                            val ok = store.joinClassroom(classCode, studentName)
                            if (ok) {
                                store.setDeviceMode("child")
                                mode = "child"
                                val prep = VpnService.prepare(context)
                                if (prep != null) vpnLauncher.launch(prep)
                                else context.startForegroundService(Intent(context, TubeGateVpnService::class.java))
                            } else {
                                statusMsg = "Class code not found. Ask your teacher for the 6-digit code."
                            }
                        }
                    },
                    enabled = classCode.length == 6 && studentName.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Join Classroom")
                }

                if (statusMsg.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(statusMsg, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TeacherPortalWebView(
    url: String,
    onSwitchRole: () -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("TubeGate Teacher Control", fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onSwitchRole) { Text("Switch Role") }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = false

                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                        ) {
                            canGoBack = view?.canGoBack() == true
                        }
                    }
                    loadUrl(url)
                    webViewRef = this
                }
            },
            onRelease = { view ->
                webViewRef = null
                view.destroy()
            }
        )
    }
}

@Composable
fun StudentDashboardScreen(
    store: GateStateStore,
    onActivateVpn: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onEnableDeviceAdmin: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var earnedSeconds by remember { mutableIntStateOf(store.getEarnedSeconds()) }
    var classLocked by remember { mutableStateOf(store.isClassLocked()) }
    var quizzes by remember { mutableStateOf(store.getCachedQuizzes()) }
    var activeQuiz by remember { mutableStateOf<SchoolQuiz?>(null) }
    var feedbackBanner by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            store.syncNow()
            earnedSeconds = store.getEarnedSeconds()
            classLocked = store.isClassLocked()
            quizzes = store.getCachedQuizzes()
            delay(15_000L)
        }
    }

    if (activeQuiz != null) {
        QuizRunnerScreen(
            quiz = activeQuiz!!,
            onCancel = { activeQuiz = null },
            onSubmit = { answers ->
                scope.launch {
                    val res = store.submitQuiz(activeQuiz!!.id, answers)
                    earnedSeconds = res.earnedSeconds
                    feedbackBanner = if (res.passed) {
                        "Passed (${res.scorePct}%)! +${res.minutesAwarded} min added to your Time Bank."
                    } else {
                        "Scored ${res.scorePct}% (need ${activeQuiz!!.passingScorePct}%). Try again!"
                    }
                    activeQuiz = null
                }
            }
        )
        return
    }

    val mins = earnedSeconds / 60
    val secs = earnedSeconds % 60

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "${store.getStudentName()} • ${store.getClassroomName()}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Earned Social & YouTube Time", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = "${mins}m ${secs.toString().padStart(2, '0')}s",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            classLocked -> "Status: Locked by Teacher (Class Hours)"
                            earnedSeconds > 0 -> "Status: Unlocked — social apps active"
                            else -> "Status: Blurred & Locked — finish a quiz below to unlock"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (feedbackBanner.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = feedbackBanner,
                        modifier = Modifier.padding(14.dp),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        item {
            Text("Device Guard Setup", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onActivateVpn, modifier = Modifier.weight(1f)) {
                    Text("1. DNS VPN")
                }
                OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.weight(1f)) {
                    Text("2. Blur Shield")
                }
                OutlinedButton(onClick = onEnableDeviceAdmin, modifier = Modifier.weight(1f)) {
                    Text("3. Lock App")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Classroom Quizzes (Earn Time)", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = {
                    scope.launch {
                        store.syncNow()
                        earnedSeconds = store.getEarnedSeconds()
                        classLocked = store.isClassLocked()
                        quizzes = store.getCachedQuizzes()
                    }
                }) {
                    Text("Refresh")
                }
            }
        }

        if (quizzes.isEmpty()) {
            item {
                Text(
                    "No quizzes published yet. Ask your teacher to publish a quiz in the Control Center.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(quizzes) { quiz ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(quiz.title, fontWeight = FontWeight.Bold)
                            Text(
                                "${quiz.questions.size} questions • Pass ${quiz.passingScorePct}% -> +${quiz.rewardMinutes} min",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(onClick = { activeQuiz = quiz }) {
                            Text("Start")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuizRunnerScreen(
    quiz: SchoolQuiz,
    onCancel: () -> Unit,
    onSubmit: (List<Int>) -> Unit
) {
    val selected = remember { mutableStateMapOf<Int, Int>() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(quiz.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            Text("Earn +${quiz.rewardMinutes} min by scoring at least ${quiz.passingScorePct}%")
        }

        items(quiz.questions.size) { qIdx ->
            val question = quiz.questions[qIdx]
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("${qIdx + 1}. ${question.prompt}", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    question.options.forEachIndexed { optIdx, optionText ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected[qIdx] == optIdx,
                                    onClick = { selected[qIdx] = optIdx }
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected[qIdx] == optIdx,
                                onClick = { selected[qIdx] = optIdx }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(optionText)
                        }
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    val answers = (0 until quiz.questions.size).map { selected[it] ?: -1 }
                    onSubmit(answers)
                },
                enabled = selected.size == quiz.questions.size,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Submit Quiz & Claim +${quiz.rewardMinutes}m")
            }
        }
    }
}
