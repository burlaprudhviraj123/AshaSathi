package org.arogyasathi.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.arogyasathi.app.agent.AppScreen
import org.arogyasathi.app.agent.AshaTool
import org.arogyasathi.app.agent.CommandRouter
import org.arogyasathi.app.agent.DistilledIntentClassifier
import org.arogyasathi.app.agent.LlamaVulkanSlmRunner
import org.arogyasathi.app.agent.NluOutput
import org.arogyasathi.app.agent.NluSchema
import org.arogyasathi.app.agent.NluSlotType
import org.arogyasathi.app.agent.RefusalReason
import org.arogyasathi.app.agent.RouteResult
import org.arogyasathi.app.agent.SlmNluEngine
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import java.util.Locale
import org.arogyasathi.app.data.LocalTask
import org.arogyasathi.app.data.LocalTaskStore
import org.arogyasathi.app.data.PregnancyDraft
import org.arogyasathi.app.data.PregnancyRegistrationFlow
import org.arogyasathi.app.data.ReminderScheduler
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.arogyasathi.app.voice.OfflineVoiceEngine
import org.arogyasathi.app.voice.VoicePackManager
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import org.arogyasathi.app.R
import org.arogyasathi.app.core.AshaProfile
import org.arogyasathi.app.core.Priority
import org.arogyasathi.app.data.ArogyasathiRepository
import org.arogyasathi.app.sync.NeonDirectClient

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val repository = remember { ArogyasathiRepository(context) }
    var currentLanguage by remember { mutableStateOf(repository.getAppLanguage()) }
    val strings = getAppStrings(currentLanguage)

    var selectedTab by remember { mutableIntStateOf(0) }
    var assistantQuery by remember { mutableStateOf<String?>(null) }
    var assistantPatient by remember { mutableStateOf<org.arogyasathi.app.core.Member?>(null) }
    var showPatientChat by remember { mutableStateOf(false) }
    var showProfileScreen by remember { mutableStateOf(false) }
    var showEmergencyDialog by remember { mutableStateOf(false) }
    var activeProfile by remember { mutableStateOf(repository.getActiveProfile()) }
    var isLoggedIn by remember { mutableStateOf(repository.isLoggedIn()) }
    var fontScale by remember { mutableFloatStateOf(repository.getFontSizeScale()) }
    var showMetricsScreen by remember { mutableStateOf(false) }
    val taskStore = remember { LocalTaskStore(context.applicationContext) }
    var localTasks by remember { mutableStateOf(taskStore.getAll()) }
    var showPlanner by remember { mutableStateOf(false) }
    var plannerTab by remember { mutableStateOf(PlannerTab.Tasks) }

    // --- AshaSathi Voice Agent (Gemma 3 270M Vulkan + KV-prefix cache + Sherpa-ONNX ASR + Tools) ---
    val scope = rememberCoroutineScope()
    val voicePackManager = remember { VoicePackManager(context.applicationContext) }
    val voiceEngine = remember { OfflineVoiceEngine(context.applicationContext, voicePackManager) }
    val activeLangTag = "${currentLanguage.code}-IN"
    val nluSchema = remember {
        context.assets.open(NluSchema.ASSET_PATH).use { NluSchema.fromStream(it) }
    }
    val slmEngine = remember {
        SlmNluEngine(
            context = context.applicationContext,
            schema = nluSchema,
            runner = LlamaVulkanSlmRunner(
                systemPrefix = SlmNluEngine.buildSystemPrefix(nluSchema),
                threads = 4,
                gpuLayers = 99,
            ),
        )
    }
    LaunchedEffect(slmEngine) {
        withContext(Dispatchers.IO) { slmEngine.preload() }
    }
    LaunchedEffect(activeProfile.ashaId) {
        val savedJwt = NeonDirectClient.getSavedJwt(context)
        if (!savedJwt.isNullOrBlank()) {
            val res = NeonDirectClient.syncIntoLocalDb(context, savedJwt, activeProfile.ashaId)
            if (res.success) {
                activeProfile = repository.getActiveProfile()
            }
        }
    }
    DisposableEffect(slmEngine) {
        onDispose { slmEngine.close() }
    }

    var showAgent by remember { mutableStateOf(false) }
    var agentState by remember { mutableStateOf(AgentState.Idle) }
    var agentMessage by remember { mutableStateOf("") }
    var agentTranscript by remember { mutableStateOf("") }
    var agentTyped by remember { mutableStateOf("") }
    var agentConfirm by remember { mutableStateOf<RouteResult.Confirm?>(null) }
    var pendingSlot by remember { mutableStateOf<RouteResult.NeedsSlot?>(null) }
    var pregnancyDraft by remember { mutableStateOf<PregnancyDraft?>(null) }
    var agentSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var agentOrbOffset by remember { mutableStateOf(IntOffset.Zero) }

    // Offline Text-To-Speech for voice agent replies
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            if (agentState == AgentState.Speaking) agentState = AgentState.Idle
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            if (agentState == AgentState.Speaking) agentState = AgentState.Idle
                        }
                    }
                })
                ttsReady = true
            }
        }
        instance
    }
    DisposableEffect(tts) {
        onDispose { tts.shutdown() }
    }
    fun speakReply(text: String) {
        if (!ttsReady || text.isBlank()) return
        val langCode = activeLangTag.substringBefore("-")
        val locale = Locale.Builder().setLanguage(langCode).setRegion("IN").build()
        tts.language = if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
            locale
        } else {
            Locale.Builder().setLanguage("en").setRegion("IN").build()
        }
        agentState = AgentState.Speaking
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "arogyasathi-agent-reply")
    }

    fun dialPhone(number: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${number.replace(" ", "")}")).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        }
    }

    fun executeAgentTool(tool: AshaTool) {
        agentConfirm = null
        pendingSlot = null
        agentState = AgentState.Idle
        when (tool) {
            is AshaTool.Navigate -> {
                showAgent = false
                showPatientChat = false
                when (tool.screen) {
                    AppScreen.Home -> {
                        showPlanner = false
                        selectedTab = 0
                    }
                    AppScreen.Tasks -> {
                        plannerTab = PlannerTab.Tasks
                        showPlanner = true
                    }
                    AppScreen.Calendar -> {
                        plannerTab = PlannerTab.Calendar
                        showPlanner = true
                    }
                    AppScreen.Patients -> {
                        showPlanner = false
                        selectedTab = 1
                    }
                    AppScreen.Profile -> {
                        showPlanner = false
                        showProfileScreen = true
                    }
                }
            }
            AshaTool.OpenBeneficiaries -> {
                showAgent = false
                showPatientChat = false
                selectedTab = 1
            }
            AshaTool.OpenDailyReport -> {
                showAgent = false
                showPatientChat = false
                selectedTab = 3
            }
            AshaTool.OpenLanguageSetup -> {
                showAgent = false
                showPatientChat = false
                selectedTab = 4
            }
            AshaTool.OpenProfile -> {
                showAgent = false
                showProfileScreen = true
            }
            AshaTool.CallAnm -> {
                showAgent = false
                dialPhone(activeProfile.anmPhone)
            }
            AshaTool.OpenCamps -> {
                showAgent = false
                showPatientChat = false
                selectedTab = 3
            }
            AshaTool.OpenReferralSlip -> {
                showAgent = false
                Toast.makeText(context, "Open a patient to generate a referral slip.", Toast.LENGTH_SHORT).show()
            }
            is AshaTool.OpenPrecautionChecklist -> {
                showAgent = false
                assistantQuery = "${tool.category.label} checklist"
                showPatientChat = true
            }
            is AshaTool.AddTask -> {
                val created = LocalTask(
                    title = tool.title,
                    dueDate = tool.dueDate.toString(),
                    precautionCategory = tool.precautionCategory,
                )
                localTasks = taskStore.upsert(created)
                showAgent = false
                plannerTab = PlannerTab.Tasks
                showPlanner = true
                val msg = if (activeLangTag.startsWith("te")) "పని జోడించబడింది: ${tool.title}"
                else "Added task: ${tool.title}"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                speakReply(msg)
            }
            is AshaTool.SetReminder -> {
                val targetDate = LocalDate.now()
                val targetTime = LocalTime.of(tool.hour24.coerceIn(0, 23), tool.minute.coerceIn(0, 59))
                val candidate = LocalDateTime.of(targetDate, targetTime)
                val triggerAt = if (candidate.isAfter(LocalDateTime.now())) candidate else candidate.plusDays(1)
                val triggerMs = triggerAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val matchedIdx = CommandRouter.findBestTaskMatch(tool.query, localTasks.map { it.title to it.completed })
                val existing = matchedIdx?.let { localTasks.getOrNull(it) }?.takeIf { !it.completed }
                val updated = (existing ?: LocalTask(title = tool.query.ifBlank { "Visit reminder" }, dueDate = triggerAt.toLocalDate().toString()))
                    .copy(reminderEpochMs = triggerMs, updatedAtMs = System.currentTimeMillis())
                localTasks = taskStore.upsert(updated)
                ReminderScheduler.schedule(context, updated.id, updated.title, triggerMs)
                showAgent = false
                plannerTab = PlannerTab.Tasks
                showPlanner = true
                val timeText = "${tool.hour24}:${tool.minute.toString().padStart(2, '0')}"
                val msg = if (activeLangTag.startsWith("te")) "రిమైండర్ సెట్ అయింది: ${updated.title} ($timeText)"
                else "Reminder set: ${updated.title} at $timeText"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                speakReply(msg)
            }
            is AshaTool.CompleteTask -> {
                val bestIdx = CommandRouter.findBestTaskMatch(tool.query, localTasks.map { it.title to it.completed })
                val existing = bestIdx?.let { localTasks.getOrNull(it) }?.takeIf { !it.completed }
                showAgent = false
                if (existing != null) {
                    ReminderScheduler.cancel(context, existing.id)
                    localTasks = taskStore.upsert(existing.copy(completed = true, updatedAtMs = System.currentTimeMillis()))
                    Toast.makeText(context, "Completed: ${existing.title}", Toast.LENGTH_SHORT).show()
                } else {
                    plannerTab = PlannerTab.Tasks
                    showPlanner = true
                    Toast.makeText(context, "No matching open task for \"${tool.query}\".", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun runAgentCommand(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        agentTranscript = clean
        agentTyped = ""
        agentSuggestions = emptyList()
        agentConfirm = null
        val isTe = activeLangTag.startsWith("te")
        val lower = clean.lowercase()
        val activeSlot = pendingSlot
        pendingSlot = null

        // Multi-turn English + Telugu pregnancy registration workflow
        val activePregnancy = pregnancyDraft
        if (activePregnancy != null) {
            val outcome = PregnancyRegistrationFlow.advance(
                context = context,
                draft = activePregnancy,
                input = clean,
                ashaId = activeProfile.ashaId,
                village = activeProfile.villages.firstOrNull().orEmpty(),
                isTelugu = isTe,
            )
            pregnancyDraft = outcome.nextDraft
            agentMessage = outcome.prompt
            agentState = AgentState.Idle
            speakReply(outcome.prompt)
            if (outcome.completedMemberId != null) {
                Toast.makeText(context, outcome.prompt, Toast.LENGTH_LONG).show()
                selectedTab = 1 // Show Families tab so the newly registered mother is visible
            }
            return
        }
        if (activeSlot == null && PregnancyRegistrationFlow.isTrigger(clean)) {
            val started = PregnancyRegistrationFlow.start(isTe)
            pregnancyDraft = started.nextDraft
            agentMessage = started.prompt
            agentState = AgentState.Idle
            speakReply(started.prompt)
            return
        }

        fun handleRouteResult(routed: RouteResult) {
            when (routed) {
                is RouteResult.Matched -> {
                    executeAgentTool(routed.tool)
                }
                is RouteResult.Confirm -> {
                    agentConfirm = routed
                    agentMessage = routed.prompt
                    agentState = AgentState.Idle
                    speakReply(routed.prompt)
                }
                is RouteResult.NeedsSlot -> {
                    pendingSlot = routed
                    agentMessage = routed.prompt
                    agentState = AgentState.Idle
                    speakReply(routed.prompt)
                }
                is RouteResult.Refused -> {
                    agentMessage = routed.message
                    agentState = AgentState.Idle
                    speakReply(routed.message)
                }
                is RouteResult.NoMatch -> {
                    agentSuggestions = routed.suggestions
                    val msg = if (isTe) "అర్థం కాలేదు. మళ్ళీ చెప్పండి." else "Didn't catch that. Try again."
                    agentMessage = msg
                    agentState = AgentState.Idle
                    speakReply(msg)
                }
            }
        }

        // Exact multi-turn slot-filling flow from AshaSathi (e.g. "set a reminder" -> "thommidhi gantalaki" / "9 am")
        if (activeSlot != null) {
            val slotResult = if (lower in setOf("cancel", "stop", "nevermind", "రద్దు", "ఆపు")) {
                RouteResult.Refused(
                    RefusalReason.UNRELATED,
                    if (isTe) "సరే, రద్దు చేశాను." else "Okay, cancelled.",
                )
            } else {
                val slotType = NluSlotType.fromKey(activeSlot.slotName)
                val mergedSlots = if (slotType != null) {
                    activeSlot.knownSlots + (slotType to clean)
                } else {
                    activeSlot.knownSlots
                }
                CommandRouter.dispatch(
                    NluOutput(
                        intent = activeSlot.intent,
                        confidence = 1f,
                        slots = mergedSlots,
                        source = "slot-followup",
                    ),
                    activeLangTag,
                )
            }
            handleRouteResult(slotResult)
            return
        }

        agentState = AgentState.Thinking
        agentMessage = if (isTe) "ఆలోచిస్తున్నాను…" else "Thinking offline…"
        scope.launch {
            val nlu = withContext(Dispatchers.IO) {
                withTimeoutOrNull(20_000L) {
                    if (slmEngine.isReady) slmEngine.analyze(clean) else null
                }
            }
            val routed = if (nlu != null) {
                CommandRouter.dispatch(nlu, activeLangTag, thresholds = nluSchema.thresholds)
            } else {
                CommandRouter.route(clean, activeLangTag)
            }
            handleRouteResult(routed)
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            agentState = AgentState.Listening
            voiceEngine.startRecording(
                languageTag = activeLangTag,
                onError = { err ->
                    agentMessage = err
                    agentState = AgentState.Idle
                },
            )
        } else {
            agentMessage = "Microphone permission is required for voice commands."
            agentState = AgentState.Idle
        }
    }

    fun toggleAgentMic() {
        if (agentState == AgentState.Listening) {
            agentState = AgentState.Thinking
            voiceEngine.stopRecording(
                languageTag = activeLangTag,
                onResult = { text ->
                    if (text.isBlank()) {
                        agentMessage = if (activeLangTag.startsWith("te")) "మాట వినిపించలేదు. మళ్ళీ ప్రయత్నించండి." else "Didn't catch that. Please try again."
                        agentState = AgentState.Idle
                    } else {
                        runAgentCommand(text)
                    }
                },
                onError = { err ->
                    agentMessage = err
                    agentState = AgentState.Idle
                },
            )
        } else {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                agentState = AgentState.Listening
                voiceEngine.startRecording(
                    languageTag = activeLangTag,
                    onError = { err ->
                        agentMessage = err
                        agentState = AgentState.Idle
                    },
                )
            } else {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val currentDensity = LocalDensity.current
    val customDensity = remember(currentDensity, fontScale) {
        Density(
            density = currentDensity.density,
            fontScale = currentDensity.fontScale * fontScale
        )
    }

    CompositionLocalProvider(
        LocalCurrentLanguage provides currentLanguage,
        LocalAppStrings provides strings,
        LocalDensity provides customDensity
    ) {
        if (!isLoggedIn) {
            LoginScreen(
                repository = repository,
                onLoginSuccess = { profile ->
                    activeProfile = profile
                    isLoggedIn = true
                }
            )
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = WindowInsets.statusBars,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = strings.appName,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    color = PrimaryTeal
                                )
                                Text(
                                    text = strings.appSubtitle,
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    plannerTab = PlannerTab.Calendar
                                    showPlanner = true
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CalendarMonth,
                                    contentDescription = "To-Do & Calendar",
                                    tint = PrimaryTeal,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(2.dp))
                            // System Metrics Button (opens live benchmark screen)
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xFFF0FDF4),
                                border = BorderStroke(1.dp, PrimaryTeal.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { showMetricsScreen = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_analytics),
                                        contentDescription = "System Metrics",
                                        tint = PrimaryTeal,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Metrics",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = PrimaryTeal
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            // Global Emergency SOS Action Button (Shows "SOS", no "108")
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xFFFEF2F2),
                                border = BorderStroke(1.dp, EmergencyRed.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { showEmergencyDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = EmergencyRed,
                                        modifier = Modifier.size(16.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_emergency),
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(10.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "SOS",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = EmergencyRed
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            // Minimalist Circular Avatar Button (Standard Material 3 UX - Opens Full-Screen Slide Profile)
                            IconButton(
                                onClick = { showProfileScreen = true },
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .size(38.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.size(34.dp),
                                    shape = CircleShape,
                                    color = Color(0xFFE6F4F1),
                                    border = BorderStroke(1.5.dp, PrimaryTeal.copy(alpha = 0.35f))
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = activeProfile.name.firstOrNull()?.uppercase() ?: "A",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = PrimaryTeal
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.White,
                            titleContentColor = TextPrimary
                        )
                    )
                },
                bottomBar = {
                    FloatingGlassBottomBar(
                        selectedIndex = selectedTab,
                        onTabSelected = { selectedTab = it },
                        todayBadgeCount = remember(selectedTab) {
                            repository.getTodayVisits().count { it.priority == Priority.HIGH }
                        },
                        modifier = Modifier.navigationBarsPadding()
                    )
                }
            ) { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CanvasBackground)
                        .padding(paddingValues)
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val direction = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(
                                initialOffsetX = { fullWidth -> direction * (fullWidth / 6) },
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ) + fadeIn(
                                animationSpec = tween(220, easing = FastOutSlowInEasing)
                            )).togetherWith(
                                slideOutHorizontally(
                                    targetOffsetX = { fullWidth -> -direction * (fullWidth / 8) },
                                    animationSpec = tween(180, easing = FastOutSlowInEasing)
                                ) + fadeOut(
                                    animationSpec = tween(150, easing = FastOutSlowInEasing)
                                )
                            )
                        },
                        label = "tabContentMotion",
                        modifier = Modifier.fillMaxSize()
                    ) { tabIndex ->
                        when (tabIndex) {
                            0 -> TodayScreen(
                                repository = repository,
                                activeProfile = activeProfile,
                                onNavigateToAssistant = { prompt, memberId ->
                                    assistantPatient = memberId?.let { repository.getMemberById(it) }
                                    assistantQuery = prompt
                                    showPatientChat = true
                                }
                            )
                            1 -> FamiliesScreen(
                                repository = repository,
                                onConsultMember = { member ->
                                    val prompt = when {
                                        member.isPregnant -> "High risk pregnancy follow-up for ${member.name} EDD ${member.edd ?: "unknown"}"
                                        member.ncdCondition != null -> "NCD management protocol for ${member.ncdCondition}"
                                        else -> "Clinical protocol guidance for ${member.name}"
                                    }
                                    assistantPatient = member
                                    assistantQuery = prompt
                                    showPatientChat = true
                                }
                            )
                            3 -> RecordsScreen(
                                repository = repository
                            )
                            4 -> SettingsScreen(
                                repository = repository,
                                activeProfile = activeProfile,
                                currentLanguage = currentLanguage,
                                onLanguageChanged = { newLang ->
                                    repository.setAppLanguage(newLang)
                                    currentLanguage = newLang
                                },
                                onSwitchProfile = { showProfileScreen = true },
                                onLogout = {
                                    repository.logout()
                                    isLoggedIn = false
                                },
                                fontScale = fontScale,
                                onFontScaleChanged = { newScale ->
                                    fontScale = newScale
                                }
                            )
                        }
                    }
                }
            }

            // Patient Chatbot Overlay (opened only when tapping a patient name/card)
            BackHandler(enabled = showPatientChat) {
                showPatientChat = false
                assistantQuery = null
                assistantPatient = null
            }
            AnimatedVisibility(
                visible = showPatientChat,
                enter = slideInHorizontally(
                    initialOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(durationMillis = 200)),
                exit = slideOutHorizontally(
                    targetOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(durationMillis = 160)),
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(90f)
            ) {
                Scaffold(
                    contentWindowInsets = WindowInsets.statusBars,
                    topBar = {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(onClick = {
                                    showPatientChat = false
                                    assistantQuery = null
                                    assistantPatient = null
                                }) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_arrow_back),
                                        contentDescription = "Back",
                                        tint = TextPrimary
                                    )
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = assistantPatient?.name ?: strings.tabAssistant,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = assistantPatient?.let {
                                            "${it.village} · ${it.relation}"
                                        } ?: strings.appSubtitle,
                                        fontSize = 11.sp,
                                        color = TextSecondary
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
                        )
                    }
                ) { chatPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CanvasBackground)
                            .padding(chatPadding)
                            .navigationBarsPadding()
                    ) {
                        AssistantScreen(
                            repository = repository,
                            initialQuery = assistantQuery,
                            initialPatient = assistantPatient,
                            bottomBarPadding = 0.dp,
                            onClearInitialContext = {
                                assistantQuery = null
                                assistantPatient = null
                            }
                        )
                    }
                }
            }

            // Floating Voice Agent Orb (draggable, sits above the 4-tab bottom bar)
            if (!showPatientChat && !showProfileScreen && !showMetricsScreen && !showPlanner) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 92.dp)
                        .offset { agentOrbOffset }
                        .zIndex(85f)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                agentOrbOffset = IntOffset(
                                    agentOrbOffset.x + dragAmount.x.roundToInt(),
                                    agentOrbOffset.y + dragAmount.y.roundToInt(),
                                )
                            }
                        }
                ) {
                    AgentOrb(
                        state = agentState,
                        level = if (agentState == AgentState.Listening) 0.7f else 0f,
                        onClick = {
                            showAgent = true
                            agentMessage = ""
                            agentTranscript = ""
                        },
                    )
                }
            }

            if (showAgent) {
                AgentSheet(
                    languageTag = activeLangTag,
                    agentState = agentState,
                    listeningLevel = if (agentState == AgentState.Listening) 0.7f else 0f,
                    agentMessage = agentMessage,
                    transcript = agentTranscript,
                    suggestions = agentSuggestions,
                    pendingConfirm = agentConfirm,
                    typedCommand = agentTyped,
                    activePatientName = assistantPatient?.name,
                    onTypedCommandChange = { agentTyped = it },
                    onToggleListening = { toggleAgentMic() },
                    onSubmitText = { runAgentCommand(it) },
                    onConfirmAction = { agentConfirm?.tool?.let { executeAgentTool(it) } },
                    onCancelConfirm = {
                        agentConfirm = null
                        agentState = AgentState.Idle
                    },
                    onDismiss = {
                        showAgent = false
                        agentConfirm = null
                        pendingSlot = null
                        pregnancyDraft = null
                        agentSuggestions = emptyList()
                        agentState = AgentState.Idle
                    },
                )
            }

            // To-Do List & Calendar Overlay (from AshaSathi)
            BackHandler(enabled = showPlanner) { showPlanner = false }
            AnimatedVisibility(
                visible = showPlanner,
                enter = slideInHorizontally(
                    initialOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(durationMillis = 200)),
                exit = slideOutHorizontally(
                    targetOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(durationMillis = 160)),
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(95f)
            ) {
                TasksCalendarScreen(
                    tasks = localTasks,
                    initialTab = plannerTab,
                    isTelugu = activeLangTag.startsWith("te"),
                    onAddTask = { title, date ->
                        localTasks = taskStore.upsert(LocalTask(title = title, dueDate = date.toString()))
                    },
                    onToggleTask = { task ->
                        if (!task.completed) ReminderScheduler.cancel(context, task.id)
                        localTasks = taskStore.upsert(
                            task.copy(completed = !task.completed, updatedAtMs = System.currentTimeMillis())
                        )
                    },
                    onDeleteTask = { task ->
                        ReminderScheduler.cancel(context, task.id)
                        localTasks = taskStore.delete(task.id)
                    },
                    onDismiss = { showPlanner = false },
                )
            }

            // Global Emergency SOS Contacts Dialog
            if (showEmergencyDialog) {
                fun dialNumber(number: String) {
                    try {
                        val intent = Intent(Intent.ACTION_DIAL).apply {
                            data = Uri.parse("tel:${number.replace(" ", "")}")
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                EmergencyContactsDialog(
                    activeProfile = activeProfile,
                    onCallMo = { dialNumber(activeProfile.medicalOfficerPhone) },
                    onCallAnm = { dialNumber(activeProfile.anmPhone) },
                    onCall108 = { dialNumber("108") },
                    onCall102 = { dialNumber("102") },
                    onDismiss = { showEmergencyDialog = false }
                )
            }

            // Full-Screen Profile Animated from the Slide
            AnimatedVisibility(
                visible = showProfileScreen,
                enter = slideInHorizontally(
                    initialOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(durationMillis = 250)),
                exit = slideOutHorizontally(
                    targetOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(durationMillis = 200)),
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f)
            ) {
                AshaProfileScreen(
                    activeProfile = activeProfile,
                    allProfiles = repository.getAllAshaProfiles(),
                    onSelectProfile = { profile ->
                        repository.setActiveWorker(profile.ashaId)
                        activeProfile = repository.getActiveProfile()
                    },
                    onDismiss = { showProfileScreen = false },
                    onLogout = {
                        repository.logout()
                        showProfileScreen = false
                        isLoggedIn = false
                    }
                )
            }

            // System Metrics screen (slide in from right)
            AnimatedVisibility(
                visible = showMetricsScreen,
                enter = slideInHorizontally(
                    initialOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(durationMillis = 250)),
                exit = slideOutHorizontally(
                    targetOffsetX = { fullWidth -> fullWidth },
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(durationMillis = 200)),
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f)
            ) {
                SystemMetricsScreen(
                    repository = repository,
                    onDismiss = { showMetricsScreen = false }
                )
            }
        }
        }
    }
}

@Deprecated("Replaced with AshaProfileScreen for full-screen slide animation presentation")
@Composable
fun AshaProfileDialog(
    activeProfile: AshaProfile,
    allProfiles: List<AshaProfile>,
    onSelectProfile: (AshaProfile) -> Unit,
    onDismiss: () -> Unit
) {
    AshaProfileScreen(
        activeProfile = activeProfile,
        allProfiles = allProfiles,
        onSelectProfile = onSelectProfile,
        onDismiss = onDismiss
    )
}

