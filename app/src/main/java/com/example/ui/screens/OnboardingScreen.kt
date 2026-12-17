package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CalendarSystem
import com.example.ui.appString
import com.example.ui.components.TateBrandHeader
import com.example.ui.theme.TateCrimsonLight

private enum class OnboardingPhase {
    WELCOME,
    TUTORIAL,
    DRIVER_SETUP,
}

@Composable
fun OnboardingScreen(
    selectedLanguage: AppLanguage,
    selectedCalendar: CalendarSystem,
    selectedTheme: AppThemeMode,
    onLanguageChanged: (AppLanguage) -> Unit,
    onCalendarChanged: (CalendarSystem) -> Unit,
    onThemeChanged: (AppThemeMode) -> Unit,
    onComplete: (driverName: String, vehiclePlate: String, vehicleModel: String) -> Unit,
) {
    var phase by rememberSaveable { mutableStateOf(OnboardingPhase.WELCOME) }
    var tutorialStep by rememberSaveable { mutableIntStateOf(0) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Language Switcher always visible at top of Welcome / Onboarding
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = appString(R.string.language_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    FilterChip(
                        selected = selectedLanguage == AppLanguage.AMHARIC,
                        onClick = { onLanguageChanged(AppLanguage.AMHARIC) },
                        label = { Text(appString(R.string.language_amharic)) },
                        modifier = Modifier.testTag("onboarding_lang_am"),
                    )
                    FilterChip(
                        selected = selectedLanguage == AppLanguage.ENGLISH,
                        onClick = { onLanguageChanged(AppLanguage.ENGLISH) },
                        label = { Text(appString(R.string.language_english)) },
                        modifier = Modifier.testTag("onboarding_lang_en"),
                    )
                }

                AnimatedContent(
                    targetState = phase,
                    label = "onboarding_phase",
                ) { currentPhase ->
                    when (currentPhase) {
                        OnboardingPhase.WELCOME -> WelcomeStepContent(
                            onGetStarted = {
                                tutorialStep = 0
                                phase = OnboardingPhase.TUTORIAL
                            },
                            onSkipToSetup = { phase = OnboardingPhase.DRIVER_SETUP },
                        )

                        OnboardingPhase.TUTORIAL -> InteractiveTutorialContent(
                            step = tutorialStep,
                            onStepChanged = { tutorialStep = it },
                            onSkip = { phase = OnboardingPhase.DRIVER_SETUP },
                            onFinish = { phase = OnboardingPhase.DRIVER_SETUP },
                        )

                        OnboardingPhase.DRIVER_SETUP -> DriverSetupStepContent(
                            selectedCalendar = selectedCalendar,
                            selectedTheme = selectedTheme,
                            onCalendarChanged = onCalendarChanged,
                            onThemeChanged = onThemeChanged,
                            onBack = { phase = OnboardingPhase.WELCOME },
                            onComplete = onComplete,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun WelcomeStepContent(
    onGetStarted: () -> Unit,
    onSkipToSetup: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TateBrandHeader(
            logoSize = 92.dp,
            centered = true,
            modifier = Modifier.padding(top = 4.dp),
        )

        Image(
            painter = painterResource(id = R.drawable.img_onboarding_hero),
            contentDescription = appString(R.string.app_name),
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .clip(RoundedCornerShape(20.dp)),
            contentScale = ContentScale.Crop,
        )

        Text(
            text = appString(R.string.onboarding_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = appString(R.string.welcome_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        FeaturePreviewCard(
            icon = Icons.Rounded.Payments,
            title = appString(R.string.tutorial_step_1_title),
            body = appString(R.string.tutorial_step_1_body),
        )
        FeaturePreviewCard(
            icon = Icons.Rounded.Route,
            title = appString(R.string.tutorial_step_2_title),
            body = appString(R.string.tutorial_step_2_body),
        )
        FeaturePreviewCard(
            icon = Icons.Rounded.OfflineBolt,
            title = appString(R.string.tutorial_step_3_title),
            body = appString(R.string.tutorial_step_3_body),
        )

        Button(
            onClick = onGetStarted,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("welcome_get_started_button"),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = appString(R.string.start_driving_cta),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        TextButton(
            onClick = onSkipToSetup,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("skip_tutorial_button"),
        ) {
            Text(appString(R.string.tutorial_skip))
        }
    }
}

@Composable
fun InteractiveTutorialContent(
    step: Int,
    onStepChanged: (Int) -> Unit,
    onSkip: () -> Unit,
    onFinish: () -> Unit,
) {
    val steps = listOf(
        Triple(
            Icons.Rounded.Payments,
            appString(R.string.tutorial_step_1_title),
            appString(R.string.tutorial_step_1_body),
        ),
        Triple(
            Icons.Rounded.Route,
            appString(R.string.tutorial_step_2_title),
            appString(R.string.tutorial_step_2_body),
        ),
        Triple(
            Icons.Rounded.OfflineBolt,
            appString(R.string.tutorial_step_3_title),
            appString(R.string.tutorial_step_3_body),
        ),
    )
    val clampedStep = step.coerceIn(0, steps.lastIndex)
    val (icon, title, body) = steps[clampedStep]

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("interactive_tutorial_container"),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                onClick = onSkip,
                modifier = Modifier.testTag("tutorial_skip_button"),
            ) {
                Text(appString(R.string.tutorial_skip))
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    modifier = Modifier.size(76.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                // Step indicators with crimson active dot
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    steps.indices.forEach { idx ->
                        Box(
                            modifier = Modifier
                                .size(if (idx == clampedStep) 12.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (idx == clampedStep) {
                                        TateCrimsonLight
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    }
                                ),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (clampedStep > 0) {
                OutlinedButton(
                    onClick = { onStepChanged(clampedStep - 1) },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("tutorial_back_button"),
                ) {
                    Text(appString(R.string.tutorial_back))
                }
            }

            Button(
                onClick = {
                    if (clampedStep < steps.lastIndex) {
                        onStepChanged(clampedStep + 1)
                    } else {
                        onFinish()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("tutorial_next_button"),
            ) {
                Text(
                    if (clampedStep < steps.lastIndex) {
                        appString(R.string.tutorial_next)
                    } else {
                        appString(R.string.tutorial_finish_to_setup)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DriverSetupStepContent(
    selectedCalendar: CalendarSystem,
    selectedTheme: AppThemeMode,
    onCalendarChanged: (CalendarSystem) -> Unit,
    onThemeChanged: (AppThemeMode) -> Unit,
    onBack: () -> Unit,
    onComplete: (driverName: String, vehiclePlate: String, vehicleModel: String) -> Unit,
) {
    var driverName by rememberSaveable { mutableStateOf("") }
    var vehiclePlate by rememberSaveable { mutableStateOf("") }
    var vehicleType by rememberSaveable { mutableStateOf("") }
    var showNameError by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("driver_setup_container"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TateBrandHeader(logoSize = 56.dp, centered = false)

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = driverName,
                    onValueChange = {
                        driverName = it
                        if (showNameError && it.isNotBlank()) showNameError = false
                    },
                    label = { Text(appString(R.string.driver_name_label)) },
                    placeholder = { Text(appString(R.string.driver_name_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    isError = showNameError,
                    supportingText = if (showNameError) {
                        { Text(appString(R.string.driver_name_required_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_driver_name_input"),
                )

                Text(
                    text = appString(R.string.vehicle_info_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )

                OutlinedTextField(
                    value = vehiclePlate,
                    onValueChange = { vehiclePlate = it },
                    label = { Text(appString(R.string.vehicle_plate_label)) },
                    placeholder = { Text(appString(R.string.vehicle_plate_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.DirectionsBus, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_vehicle_plate_input"),
                )

                OutlinedTextField(
                    value = vehicleType,
                    onValueChange = { vehicleType = it },
                    label = { Text(appString(R.string.vehicle_type_label)) },
                    placeholder = { Text(appString(R.string.vehicle_type_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_vehicle_model_input"),
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.medium,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = appString(R.string.calendar_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = selectedCalendar == CalendarSystem.ETHIOPIAN,
                        onClick = { onCalendarChanged(CalendarSystem.ETHIOPIAN) },
                        label = { Text(appString(R.string.calendar_ethiopian)) },
                        modifier = Modifier.testTag("onboarding_cal_ethiopian"),
                    )
                    FilterChip(
                        selected = selectedCalendar == CalendarSystem.GREGORIAN,
                        onClick = { onCalendarChanged(CalendarSystem.GREGORIAN) },
                        label = { Text(appString(R.string.calendar_gregorian)) },
                        modifier = Modifier.testTag("onboarding_cal_gregorian"),
                    )
                }

                Text(
                    text = appString(R.string.theme_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = selectedTheme == AppThemeMode.SYSTEM,
                        onClick = { onThemeChanged(AppThemeMode.SYSTEM) },
                        label = { Text(appString(R.string.theme_system)) },
                    )
                    FilterChip(
                        selected = selectedTheme == AppThemeMode.LIGHT,
                        onClick = { onThemeChanged(AppThemeMode.LIGHT) },
                        label = { Text(appString(R.string.theme_light)) },
                    )
                    FilterChip(
                        selected = selectedTheme == AppThemeMode.DARK,
                        onClick = { onThemeChanged(AppThemeMode.DARK) },
                        label = { Text(appString(R.string.theme_dark)) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .weight(0.4f)
                    .height(54.dp),
            ) {
                Text(appString(R.string.tutorial_back))
            }

            Button(
                onClick = {
                    if (driverName.isBlank()) {
                        showNameError = true
                    } else {
                        onComplete(driverName, vehiclePlate, vehicleType)
                    }
                },
                modifier = Modifier
                    .weight(0.6f)
                    .height(54.dp)
                    .testTag("start_driving_button"),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = appString(R.string.start_driving_cta),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun FeaturePreviewCard(
    icon: ImageVector,
    title: String,
    body: String,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
