package com.her.scenario

import android.app.Application
import com.her.data.remote.LlmClient
import com.her.data.secure.LlmSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ScenarioEngineTest {
    @Test
    fun runScenarioPool() {
        val mode = ScenarioMode.parse(stringProp("scenario.mode"))
        val settings = if (mode == ScenarioMode.REPLAY) {
            LlmSettings(baseUrl = "replay", apiKey = "replay", model = "replay")
        } else {
            ScenarioEnv.load()
        }
        val live = if (mode == ScenarioMode.REPLAY) null else LlmClient()
        val requestedAttempts = intProp("scenario.attempts")
        val parallel = (intProp("scenario.parallel") ?: 4).coerceAtLeast(1)
        val only = stringProp("scenario.only")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        val filter = stringProp("scenario.filter")
        val pool = ScenarioLoader.loadPool().filter { spec ->
            when {
                only != null -> spec.id in only
                filter != null -> {
                    val needle = filter.lowercase()
                    spec.id.contains(needle) ||
                        spec.title.lowercase().contains(needle) ||
                        spec.tags.any { it.lowercase().contains(needle) }
                }
                else -> true
            }
        }
        val unknown = only.orEmpty() - pool.map { it.id }.toSet()
        if (unknown.isNotEmpty()) {
            error("No scenario with id ${unknown.joinToString()}")
        }
        if (pool.isEmpty()) {
            error("No scenarios matched the filter")
        }

        val results = runBlocking {
            val gate = Semaphore(parallel)
            coroutineScope {
                pool.map { spec ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            runScenario(spec, settings, live, mode, requestedAttempts).also { result ->
                                ScenarioReport.write(listOf(result),
                                    java.io.File(ScenarioPaths.reportsDir(), "completed/${spec.id}"),
                                    judgeSameAsAgent = Judge.isSelfJudge(settings.model))
                                println("Finished ${spec.id}: ${result.passCount}/${result.attempts.size}")
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        val report = ScenarioReport.write(results, judgeSameAsAgent = Judge.isSelfJudge(settings.model))
        val summary = results.joinToString("\n") { result ->
            "${ScenarioReport.mark(result)} ${result.spec.id} ${result.passCount}/${result.attempts.size}" +
                (result.skipped?.let { " ($it)" } ?: "")
        }
        println("Scenario mode: ${mode.name.lowercase()}")
        println(summary)
        println("Scenario report: ${report.absolutePath}")
        val requireCassettes = stringProp("scenario.requireCassettes") == "true"
        val missing = if (requireCassettes) results.filter { it.skipped != null } else emptyList()
        val failures = results.filter { !it.passed && !it.spec.pending && it.skipped == null }
        assertTrue(
            "Failed scenarios:\n${(failures + missing).joinToString("\n") { it.spec.id }}\nSee ${report.absolutePath}",
            failures.isEmpty() && missing.isEmpty(),
        )
    }

    private suspend fun runScenario(
        spec: ScenarioSpec,
        settings: LlmSettings,
        live: LlmClient?,
        mode: ScenarioMode,
        attemptsOverride: Int?,
    ): ScenarioRunResult {
        val replay = if (mode == ScenarioMode.REPLAY) Cassette.load(spec.id) else null
        if (mode == ScenarioMode.REPLAY && (replay == null || replay.attempts.isEmpty())) {
            return ScenarioRunResult(spec, emptyList(), skipped = "no cassette")
        }
        val attempts = replay?.attempts?.size ?: (attemptsOverride ?: spec.attempts).coerceAtLeast(1)
        val kept = mutableListOf<CassetteAttempt>()
        // One pass is enough to pass, so the scheduled run doesn't pay for the attempts after it.
        val untilPass = stringProp("scenario.untilPass") == "true"
        var passedOnce = false
        val outcomes = (0 until attempts).mapNotNull { index ->
            if (untilPass && passedOnce) return@mapNotNull null
            val started = System.currentTimeMillis()
            val startAt = stringProp("scenario.start")?.let { java.time.Instant.parse(it).toEpochMilli() } ?: started
            val tape = replay?.attempts?.get(index) ?: CassetteAttempt(startMillis = startAt)
            val client = ScenarioLlmClient(mode, live, tape, spec.faults)
            val harness = ScenarioHarness(spec, settings, client, index, tape.startMillis)
            try {
                val outcome = harness.run()
                val checks = if (outcome.error == null) {
                    Checks.evaluate(spec, harness.repo, outcome, harness.extraTables())
                } else {
                    emptyList()
                }
                val checksPass = outcome.error == null && checks.all { it.passed }
                val judge = when {
                    spec.expect.reply?.judge == null -> null
                    mode == ScenarioMode.REPLAY -> tape.judgePassed?.let { JudgeResult(it, tape.judgeReason ?: "replayed") }
                    checksPass -> Judge.grade(spec.expect.reply.judge, outcome, client, settings).also {
                        tape.judgePassed = it.passed
                        tape.judgeReason = it.reason
                    }
                    else -> null
                }
                val passed = checksPass && (judge == null || judge.passed)
                if (passed) kept += tape
                passedOnce = passedOnce || passed
                AttemptResult(
                    index = index,
                    passed = passed,
                    checks = checks,
                    judge = judge,
                    outcome = outcome,
                    elapsedMs = System.currentTimeMillis() - started,
                )
            } finally {
                harness.close()
            }
        }
        // Only passing attempts become cassettes, so replay in CI checks known-good behavior.
        if (mode == ScenarioMode.RECORD && kept.isNotEmpty()) {
            Cassette(spec.id, settings.model, kept).save()
        }
        return ScenarioRunResult(spec, outcomes)
    }

    private fun stringProp(name: String): String? =
        System.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

    private fun intProp(name: String): Int? = stringProp(name)?.toIntOrNull()
}
