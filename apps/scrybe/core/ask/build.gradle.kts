import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Ask your recordings: the tools, prompt and answer checks for Scrybe's tool-using agent, on the
// shared agent loop. Plain JVM (no Android) so the agent can be tested quickly; :feature:ask
// connects it to the database, search by meaning and the model providers.

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api("com.twobits.core:agent")
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// CI runs `testDebugUnitTest`, which a plain JVM module doesn't have; without this alias the tests
// here would never gate a pull request.
tasks.register("testDebugUnitTest") {
    group = "verification"
    description = "Runs this module's unit tests under the name the Android modules use."
    dependsOn(tasks.named("test"))
}
