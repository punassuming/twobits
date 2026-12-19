/**
 * Applied by the Scrybe, PriceDrop and Shelf Snap builds and the `shared` build.
 *
 * KSP2 runs inside the Gradle daemon. When several modules run it at the same time in a fresh JVM
 * (every CI build), one of them now and then finishes with no generated files and no error. For a
 * feature module that means Hilt never sees its @HiltViewModel, and its screen crashes with
 * "NoSuchMethodException: ...ViewModel.<init>()" (the flaky ScrybeScreensTest).
 *
 * Two things here:
 * - every KSP task in this build uses one build service that allows a single user at a time, so
 *   KSP tasks run one after another;
 * - after `kspDebugKotlin` / `kspReleaseKotlin`, a module whose sources use an annotation that
 *   always makes KSP write a file must have generated at least one. If not, the task fails, so an
 *   empty result is never compiled into the app or stored in the build cache.
 */
abstract class KspSerialService : BuildService<BuildServiceParameters.None>

val kspSerial =
    gradle.sharedServices.registerIfAbsent("kspSerial", KspSerialService::class) {
        maxParallelUsages.set(1)
    }

subprojects {
    tasks.matching { it.name.startsWith("ksp") && it.name.endsWith("Kotlin") }.configureEach {
        usesService(kspSerial)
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
