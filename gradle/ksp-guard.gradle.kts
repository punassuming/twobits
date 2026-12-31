/**
 * Applied by the Scrybe, PriceDrop and Shelf Snap builds and the `shared` build.
 *
 * KSP2 runs inside the Gradle daemon. When several modules run it at the same time in a fresh JVM
 * (every CI build), one of them now and then finishes with no generated files and no error. For a
 * feature module that means Hilt never sees its @HiltViewModel, and its screen crashes with
 * "NoSuchMethodException: ...ViewModel.<init>()" (the flaky ScrybeScreensTest).
 *
 * Two things here:
 * - every KSP task takes one turn shared by the whole run, including the shared build an app
 *   includes, so KSP tasks run one after another;
 * - after `kspDebugKotlin` / `kspReleaseKotlin`, a module whose sources use an annotation that
 *   always makes KSP write a file must have generated at least one. If not, the task fails, so an
 *   empty result is never compiled into the app or stored in the build cache.
 */
abstract class KspSerialService : BuildService<BuildServiceParameters.None>

val kspSerial =
    gradle.sharedServices.registerIfAbsent("kspSerial", KspSerialService::class) {
        maxParallelUsages.set(1)
    }

/**
 * One turn for every KSP task in the whole run, app and shared build alike. An app includes the
 * shared build, and each build's own service only makes its own KSP tasks take turns, so PriceDrop's
 * KSP still ran alongside shared's; on Dec 31 that emptied :app:kspReleaseKotlin on two main builds
 * in a row. This service is registered once on the outermost build and handed out as a plain
 * Supplier, since each build compiles this script into its own class.
 */
abstract class KspTurnService :
    BuildService<BuildServiceParameters.None>,
    java.util.function.Supplier<java.util.concurrent.Semaphore> {
    private val turn = java.util.concurrent.Semaphore(1)

    override fun get(): java.util.concurrent.Semaphore = turn
}

val outermostBuild = generateSequence(gradle) { it.parent }.last()
val kspTurns = outermostBuild.sharedServices.registerIfAbsent("kspTurns", KspTurnService::class) {}

subprojects {
    tasks.matching { it.name.startsWith("ksp") && it.name.endsWith("Kotlin") }.configureEach {
        usesService(kspSerial)
        usesService(kspTurns)
        val turns = kspTurns
        val holding = java.util.concurrent.atomic.AtomicBoolean(false)
        val waitMinutes = 5L
        doFirst {
            // A task that failed while holding the turn would otherwise stall the rest; after the
            // wait, a task goes ahead without it.
            @Suppress("UNCHECKED_CAST")
            val turn = (turns.get() as java.util.function.Supplier<java.util.concurrent.Semaphore>).get()
            holding.set(turn.tryAcquire(waitMinutes, java.util.concurrent.TimeUnit.MINUTES))
        }
        doLast {
            @Suppress("UNCHECKED_CAST")
            if (holding.getAndSet(false)) (turns.get() as java.util.function.Supplier<java.util.concurrent.Semaphore>).get().release()
        }
    }

    tasks.matching { it.name == "kspDebugKotlin" || it.name == "kspReleaseKotlin" }.configureEach {
        val variant = name.removePrefix("ksp").removeSuffix("Kotlin").lowercase()
        val sourceDirs = listOf("src/main/kotlin", "src/main/java").map { project.file(it) }
        val generatedDir = project.layout.buildDirectory.dir("generated/ksp/$variant").get().asFile
        val taskPath = path
        doLast {
            // Annotations whose processors always write at least one file.
            val markers = listOf("@HiltViewModel", "@AndroidEntryPoint", "@InstallIn", "@HiltWorker", "@Database")
            val expectsOutput =
                sourceDirs.filter { it.isDirectory }.flatMap { dir -> dir.walkTopDown().filter { it.isFile } }.any { file ->
                    val text = file.readText()
                    markers.any { it in text }
                }
            val generated = generatedDir.walkTopDown().any { it.isFile }
            if (expectsOutput && !generated) {
                throw GradleException(
                    "$taskPath generated no files although this module uses Hilt or Room annotations. " +
                        "KSP sometimes does this when it runs alongside other KSP tasks; run the build again.",
                )
            }
        }
    }
}
