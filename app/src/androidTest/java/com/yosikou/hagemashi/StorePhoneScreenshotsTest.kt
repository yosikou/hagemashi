package com.yosikou.hagemashi

import android.content.ContentValues
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.runtime.MutableState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/** Opt-in only: disposable offline emulator with fictional records, no credentials or API requests. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class StorePhoneScreenshotsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val settings = SettingsStore(context)
    private val fixtureModel = Model("guide-example", "Guide example")
    private val languages = listOf(
        AppLanguage.JA to "ja", AppLanguage.EN to "en", AppLanguage.FR to "fr",
        AppLanguage.DE to "de", AppLanguage.HI to "hi", AppLanguage.ZH to "zh-cn"
    )

    private fun shellOutput(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }

    private fun optIn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("storeScreenshots") == "true")
        assertEquals("Screenshot tests require a disposable emulator", "1", shellOutput("getprop ro.kernel.qemu"))
        assertEquals("com.yosikou.hagemashi", context.packageName)
        assertFalse(BuildConfig.BUILD_TYPE == "diagnostic")
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
    }

    // The production ViewModels intentionally expose read-only UI state. For presentation
    // fixtures only, set their Compose state from this instrumentation APK. No tokens are
    // created or stored, and no generation action is invoked.
    @Suppress("UNCHECKED_CAST")
    private fun <T> fixtureState(owner: Any, property: String, value: T) {
        val field = owner.javaClass.getDeclaredField(property + "\$delegate")
        field.isAccessible = true
        (field.get(owner) as MutableState<T>).value = value
    }

    private fun waitForText(text: String) {
        try {
            compose.waitUntil(30000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (failure: ComposeTimeoutException) {
            runCatching { compose.onRoot().printToLog("GuideCapture") }
            throw AssertionError("Expected guide screen text: $text", failure)
        }
    }

    private fun waitForSettings(scenario: ActivityScenario<MainActivity>, predicate: (AppSettings) -> Boolean) {
        compose.waitUntil(30000) {
            var ready = false
            scenario.onActivity {
                val app = ViewModelProvider(it)[AppViewModel::class.java]
                ready = !app.saving && app.settings?.let(predicate) == true
            }
            ready
        }
        assertTrue(predicate(settings.read()))
    }

    private fun click(text: String) {
        val enabledButton = hasText(text) and hasClickAction() and isEnabled()
        try {
            compose.waitUntil(30000) {
                compose.onAllNodes(enabledButton).fetchSemanticsNodes().isNotEmpty()
            }
            // Invoke the displayed control's Compose action after scrolling to it.
            // Coordinate taps can hit a different control while asynchronous content moves.
            compose.onNode(enabledButton).performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        } catch (failure: ComposeTimeoutException) {
            runCatching { compose.onRoot().printToLog("GuideCapture") }
            throw AssertionError("Expected enabled guide button: $text", failure)
        }
    }

    private fun mockConnection(activity: MainActivity) {
        val connection = ViewModelProvider(activity)[ConnectionViewModel::class.java]
        assertFalse(connection.ui.permitted)
        fixtureState(connection, "ui", connection.ui.copy(
            busy = false, connected = true, permitted = true,
            models = listOf(fixtureModel), modelsLoaded = true, status = R.string.connected
        ))
    }

    @Test fun aVerifyInitialGuideWithOfflineConnectionFixture() {
        optIn()
        val strings = languageContext(context)
        fun text(id: Int) = strings.getString(id)
        val initial = settings.read()
        assertEquals(0, initial.consentShownVersion)
        assertNull(initial.goal)
        assertNull(initial.modelId)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            waitForText(text(R.string.set_goal))
            compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
            waitForText(text(R.string.consent_later))
            // The initial explanation is saved asynchronously before either consent button
            // becomes usable. Wait for that write to finish before choosing "later".
            waitForSettings(scenario) { it.consentShownVersion == DATA_CONSENT_VERSION }
            click(text(R.string.consent_later))
            click(text(R.string.health_settings))
            waitForText(text(R.string.health_grant))
            waitForText(text(R.string.health_available))
            compose.onNodeWithText(text(R.string.health_grant)).assertIsDisplayed()
            // Grant only the weight permission on the disposable device, then verify the actual
            // Health Connect grant set and checklist. No manufacturer hardware or real records.
            val weight = healthReadPermissions.getValue(HealthKind.WEIGHT)
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, weight)
            var granted = emptySet<String>()
            compose.waitUntil(30000) {
                granted = runBlocking { HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions() }
                weight in granted
            }
            assertTrue(granted.contains(weight))
            assertFalse(granted.containsAll(healthReadPermissions.values))
            click(text(R.string.health_refresh))
            compose.waitUntil(30000) {
                var ready = false
                scenario.onActivity {
                    val health = ViewModelProvider(it)[HealthConnectViewModel::class.java]
                    ready = !health.ui.busy && health.ui.snapshot != null
                }
                ready
            }
            click(text(R.string.probe_back))
            waitForText(text(R.string.goal_settings))
            click(text(R.string.troubleshoot_title))
            waitForText(text(R.string.setup_item_health))
            val healthRow = hasAnySibling(hasText(text(R.string.setup_item_health)))
            compose.waitUntil(30000) {
                compose.onAllNodes(hasText(text(R.string.setup_status_missing)) and healthRow)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(healthAccessOf(granted, true).readGranted)
            click(text(R.string.app_back))
            click(text(R.string.chatgpt_settings))
            waitForText(text(R.string.continue_chatgpt))
            compose.waitUntil(30000) {
                compose.onAllNodes(hasText(text(R.string.continue_chatgpt)) and isEnabled())
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(text(R.string.continue_chatgpt)).assertIsDisplayed()
            scenario.onActivity { mockConnection(it) }
            click(text(R.string.app_back))
            click(text(R.string.agent_settings))
            waitForText(text(R.string.manual_model).format(fixtureModel.name, fixtureModel.slug))
            compose.onNode(isSelectable() and isEnabled()).performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
            waitForSettings(scenario) { it.modelId == fixtureModel.slug }
            click(text(R.string.app_back))
            click(text(R.string.consent_title))
            click(text(R.string.consent_accept))
            waitForSettings(scenario, ::hasDataConsent)
            click(text(R.string.goal_settings))
            click(text(R.string.goal_direction_lose))
            compose.onNode(hasSetTextAction()).performTextInput("68")
            click(text(R.string.save_settings))
            waitForSettings(scenario) { it.goal == "68" }
            click(text(R.string.app_back))
            click(text(R.string.persona_settings))
            compose.onAllNodes(isSelectable() and isEnabled())[2].performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
            waitForSettings(scenario) { it.personaId == "companion" }
            click(text(R.string.app_back))
            waitForText(text(R.string.goal_settings))
            click(text(R.string.app_back))
            compose.waitUntil(30000) {
                compose.onAllNodesWithContentDescription(text(R.string.settings_title)).fetchSemanticsNodes().isNotEmpty()
            }
            scenario.onActivity {
                val app = ViewModelProvider(it)[AppViewModel::class.java]
                val connection = ViewModelProvider(it)[ConnectionViewModel::class.java]
                val cfg = requireNotNull(app.settings)
                assertEquals("68", cfg.goal)
                assertEquals(fixtureModel.slug, cfg.modelId)
                assertTrue(hasDataConsent(cfg))
                assertTrue("Offline connection fixture was lost", aiReady(connection.ui, cfg))
                assertFalse(aiModelUnavailable(connection.ui, cfg))
            }
            waitForText(text(R.string.manual_create))
            compose.onNodeWithText(text(R.string.manual_create)).assertIsEnabled()
            assertTrue(hasDataConsent(settings.read()))
        }
    }

    @Test fun bCaptureImplementedPhoneScreensWithFictionalRecords() {
        optIn()
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val today = now.toLocalDate()
        // Keep the same sample instants in every language, even on an early-morning run.
        // None may be later than the actual capture time.
        val manualAt = minOf(today.atTime(8, 0).atZone(zone), now)
        val morningAt = minOf(today.atTime(7, 0).atZone(zone), manualAt.minusNanos(1))
        val eveningAt = today.minusDays(1).atTime(20, 0).atZone(zone)
        val values = listOf(70.0, 69.8, 69.6, 69.7, 69.4, 69.2, 69.1, 68.9)
        val weights = values.mapIndexed { index, weight ->
            val measuredAt = minOf(today.minusDays(7L - index).atTime(7, 30).atZone(zone), manualAt)
            HealthSample(weight, measuredAt.toInstant(), "com.example.sample")
        }
        for ((language, directory) in languages) {
            val strings = languageContext(context, language)
            val sample = guideMessages.getValue(language)
            val fixture = AppSettings(goal = "68", goalDate = today.plusDays(30), goalDirection = GoalDirection.LOSE,
                language = language, weightUnit = WeightUnit.KG, personas = defaultPersonas(strings),
                modelId = fixtureModel.slug, personaId = "friend", automaticGeneration = false,
                consentControlsVersion = DATA_CONSENT_VERSION, consentShownVersion = DATA_CONSENT_VERSION)
            settings.write(fixture)
            val rows = listOf(
                MeasurementRow(MeasureItem.GOAL, "68", "kg", ""),
                MeasurementRow(MeasureItem.WEIGHT, "69.1", "kg", weights[6].measuredAt.atZone(zone).toOffsetDateTime().toString(), origin = "com.example.sample"),
                MeasurementRow(MeasureItem.WEIGHT, "68.9", "kg", weights[7].measuredAt.atZone(zone).toOffsetDateTime().toString(), origin = "com.example.sample"),
                MeasurementRow(MeasureItem.BODY_FAT, "22.5", "%", weights[7].measuredAt.atZone(zone).toOffsetDateTime().toString(), origin = "com.example.sample"),
                // MeasurementTable localizes the canonical step unit via step_unit.
                MeasurementRow(MeasureItem.STEPS, "6420", "歩",
                    today.atStartOfDay(zone).toOffsetDateTime().toString() + " 〜 " + manualAt.toOffsetDateTime(),
                    origin = "com.example.sample")
            )
            val store = AnswerStore(context)
            store.deleteAll()
            val messages = listOf(sample.companion, sample.numbers, sample.friend)
            val personaIds = listOf(R.string.persona_companion, R.string.persona_numbers, R.string.persona_friend)
            val kinds = listOf(GenerationKind.EVENING, GenerationKind.MORNING, GenerationKind.MANUAL)
            val dates = listOf(eveningAt, morningAt, manualAt)
            messages.forEachIndexed { index, message ->
                assertEquals("$directory short $index", message.short, notificationShort(message.short, strings.getString(R.string.notification_fallback)))
                store.save(SavedEncouragement(UUID.randomUUID().toString(), dates[index].toInstant(),
                    message.short, message.full + "\n\n" + sample.caption, sample.caption, true,
                    strings.getString(personaIds[index]), if (index == 2) rows else emptyList(), kinds[index]))
            }

            fun text(id: Int) = strings.getString(id)
            fun capture(name: String) {
                compose.waitForIdle()
                val clock = DateTimeFormatter.ofPattern("HHmm", Locale.ROOT).format(ZonedDateTime.now(zone))
                shellOutput("am broadcast -a com.android.systemui.demo -e command clock -e hhmm $clock")
                instrumentation.waitForIdleSync()
                android.os.SystemClock.sleep(650)
                var captured = instrumentation.uiAutomation.takeScreenshot()
                repeat(4) {
                    if (captured == null) {
                        android.os.SystemClock.sleep(500)
                        captured = instrumentation.uiAutomation.takeScreenshot()
                    }
                }
                val image = requireNotNull(captured) { "Screenshot unavailable: $directory/$name" }
                assertEquals(1080, image.width)
                assertEquals(1920, image.height)
                val content = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/hagemashi-store/$directory")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, content))
                requireNotNull(context.contentResolver.openOutputStream(uri)).use {
                    assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                image.recycle()
            }

            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                waitForText(sample.friend.short)
                waitForText(text(R.string.connect_chatgpt))
                var ready = false
                compose.waitUntil(30000) {
                    scenario.onActivity {
                        val app = ViewModelProvider(it)[AppViewModel::class.java]
                        val connection = ViewModelProvider(it)[ConnectionViewModel::class.java]
                        ready = app.settings?.language == language && !app.saving && !connection.ui.busy
                    }
                    ready
                }
                // Let the startup health refresh settle before substituting the fictional samples.
                compose.waitForIdle()
                android.os.SystemClock.sleep(1200)
                scenario.onActivity {
                    mockConnection(it)
                    val app = ViewModelProvider(it)[AppViewModel::class.java]
                    fixtureState(app, "weights", weights)
                    fixtureState(app, "weight", weights.last())
                    assertFalse(hasDataConsent(settings.read()))
                }
                waitForText(text(R.string.manual_create))
                compose.onNodeWithContentDescription(text(R.string.home_graph_description)).assertExists()
                capture("01-home.png")
                click(text(R.string.read_full))
                waitForText(sample.friend.full + "\n\n" + sample.caption)
                capture("02-answer-detail.png")
                click(text(R.string.app_back))
                click(text(R.string.history_title))
                waitForText(text(R.string.generated_persona).format(text(R.string.persona_numbers)))
                capture("03-history.png")
                click(text(R.string.app_back))
                // The connection screenshot and subsequent setup screens reflect an unconnected
                // account. The home screenshot alone uses the in-memory connected presentation.
                scenario.onActivity {
                    val connection = ViewModelProvider(it)[ConnectionViewModel::class.java]
                    fixtureState(connection, "ui", ConnectionUi(busy = false, status = R.string.disconnected, savedConnection = SavedConnection.NONE))
                }
                compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
                click(text(R.string.persona_settings))
                waitForText(text(R.string.persona_friend))
                capture("04-personas.png")
                click(text(R.string.app_back))

                fun captureSetting(label: Int, visible: Int, name: String, back: Int = R.string.app_back) {
                    click(text(label))
                    waitForText(text(visible))
                    capture(name)
                    click(text(back))
                }
                captureSetting(R.string.chatgpt_settings, R.string.continue_chatgpt, "05-chatgpt.png")
                click(text(R.string.health_settings))
                waitForText(text(R.string.health_grant))
                compose.waitUntil(30000) {
                    compose.onAllNodesWithText(text(R.string.health_loading)).fetchSemanticsNodes().isEmpty()
                }
                capture("06-health-connect.png")
                click(text(R.string.probe_back))
                captureSetting(R.string.goal_settings, R.string.goal_input, "07-goal.png")
                captureSetting(R.string.notification_settings_title, R.string.product_automatic_title, "08-notifications.png")
                captureSetting(R.string.troubleshoot_title, R.string.setup_item_automatic, "09-troubleshooting.png")
            }
        }
    }
}
