import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/**
 * Everything Hisab knows about money, independent of Android: the ledger,
 * balances, totals, SMS reading, backups and sync. Plain Kotlin, so its tests
 * run anywhere a JVM does.
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

/** The same tests on a computer set to Bangla: a phone's language must never change a figure or a date. */
val testInBangla by tasks.registering(Test::class) {
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    systemProperty("user.language", "bn")
    systemProperty("user.country", "BD")
}

tasks.check { dependsOn(testInBangla) }

// And the same tests on a phone (app/src/androidTest, run by CI): Android's
// text patterns, dates and digits are its own, not a computer's.
val testsJar by tasks.registering(Jar::class) {
    archiveClassifier = "tests"
    from(sourceSets.test.get().output)
}
val tests: Configuration by configurations.creating { isCanBeResolved = false }
artifacts { add(tests.name, testsJar) }
