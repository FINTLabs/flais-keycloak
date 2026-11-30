import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date

plugins {
    base
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.gradle.versions)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kover)
}

allprojects {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }

    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "ch.qos.logback" && requested.name == "logback-core") {
                useVersion(libs.versions.logback.get())
                because("Override transitive Logback version to avoid CVEs")
            }
        }
    }
}

subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            jvmToolchain(21)
        }
    }

    plugins.withId("java") {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion.set(JavaLanguageVersion.of(21))
            }
        }
    }

    buildscript {
        configurations.classpath {
            resolutionStrategy.eachDependency {
                if (requested.group == "org.codehaus.plexus") {
                    useVersion(libs.versions.plexus.get())
                    because("Override Shadow Gradle Plugin transitive Plexus-Utils version to avoid CVEs in the bundled version")
                }
                if (requested.group == "org.apache.logging.log4j") {
                    useVersion(libs.versions.log4j.get())
                    because("Override Shadow Gradle Plugin transitive Log4j version to avoid CVEs in the bundled version")
                }
            }
        }
    }
}

group = "no.novari"

kotlin {
    jvmToolchain(21)

    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

val koverCli =
    configurations.create("koverCli") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }

dependencies {
    testImplementation(platform(libs.netty.bom)) {
        because("Override Keycloak transitive Netty version to avoid CVEs in the bundled version")
    }
    testImplementation(platform(libs.protobuf.bom)) {
        because("Override Keycloak Services Protobuf version to avoid CVEs in the bundled version")
    }
    testImplementation(platform(libs.open.telemetry.bom)) {
        because("Override Keycloak Services Open Telemetry version to avoid CVEs in the bundled version")
    }
    testImplementation(platform(libs.keycloak.spi.bom))
    testImplementation(platform(libs.resteasy.bom))
    testImplementation(platform(libs.okhttp.bom))

    testImplementation(libs.keycloak.core)
    testImplementation(libs.keycloak.services)
    testImplementation(libs.keycloak.server.spi)
    testImplementation(libs.keycloak.server.spi.priv)
    testImplementation(libs.keycloak.admin.client)
    testImplementation(libs.scim.server.sdk)
    testImplementation(libs.nimbusds.jwt)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.okhttp)

    testImplementation(platform(libs.junit.bom))
    testImplementation(platform(libs.testcontainers.bom))
    testImplementation(libs.mockk)
    testImplementation(libs.awaitility.kotlin)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.testcontainers.core)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.playwright)

    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.slf4j.simple)

    koverCli(libs.kover.cli)
}

kover {
    currentProject {
        instrumentation {
            disabledForTestTasks.add("integrationTest")
            disabledForTestTasks.add("systemTest")
        }
    }
    reports {
        filters {
            includes {
                classes("no.novari.*")
            }
        }
    }
}

@Suppress("UnstableApiUsage")
fun JvmTestSuite.commonTestSources() {
    sources {
        kotlin { srcDir("src/test/common/kotlin") }
    }
}

@Suppress("UnstableApiUsage")
fun JvmTestSuite.addSuiteSources(name: String) {
    sources {
        kotlin { srcDir("src/test/$name/kotlin") }
        resources { srcDir("src/test/$name/resources") }
    }
}

val testSeed = providers.gradleProperty("testSeed").orNull ?: SecureRandom().nextLong().toString()

fun Test.configureSeededFixtureGenerator(seed: String) {
    require(seed.toLongOrNull() != null) { "testSeed must be a signed 64-bit integer: $seed" }

    systemProperty("test.seed", seed)
    val seedFile =
        layout.buildDirectory
            .file("test-results/$name/seed.txt")
            .get()
            .asFile

    doFirst {
        seedFile.parentFile.mkdirs()
        seedFile.writeText("$seed\n")
        logger.lifecycle("Test fixture seed: $seed (replay with -PtestSeed=$seed)")
    }
}

tasks.withType<Test>().configureEach {
    systemProperty(
        "junit.jupiter.testmethod.order.default",
        "org.junit.jupiter.api.MethodOrderer\$MethodName",
    )
    systemProperty("org.slf4j.simpleLogger.defaultLogLevel", "debug")
    systemProperty("project.rootDir", rootProject.projectDir.absolutePath)

    environment("KEYCLOAK_VERSION", libs.versions.keycloak.get())
    environment("PLAYWRIGHT_VERSION", libs.versions.playwright.get())

    testLogging {
        events(
            "failed",
            "skipped",
            "standardOut",
            "standardError",
        )
        exceptionFormat = TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
        showStandardStreams = true
    }
}

@Suppress("UnstableApiUsage", "unused")
testing {
    suites {
        withType<JvmTestSuite> {
            useJUnitJupiter()

            dependencies {
                implementation(project(":"))
            }

            if (name != "test") {
                configurations {
                    named("${name}Implementation").configure {
                        extendsFrom(configurations.testImplementation.get())
                    }
                    named("${name}RuntimeOnly").configure {
                        extendsFrom(configurations.testRuntimeOnly.get())
                    }
                    named("${name}CompileOnly").configure {
                        extendsFrom(configurations.testCompileOnly.get())
                    }
                }
            }
        }

        register<JvmTestSuite>("integrationTest") {
            commonTestSources()
            addSuiteSources("integration")

            dependencies {
                implementation(project(":libs:flais-provider"))
            }

            targets {
                all {
                    testTask.configure {
                        configureSeededFixtureGenerator(testSeed)

                        description = "Runs integration tests."
                        group = "verification"
                    }
                }
            }
        }

        register<JvmTestSuite>("systemTest") {
            commonTestSources()
            addSuiteSources("system")

            dependencies {
                implementation(libs.testcontainers.k6)
            }

            targets {
                all {
                    testTask.configure {
                        configureSeededFixtureGenerator(testSeed)

                        description = "Runs system tests."
                        group = "verification"

                        systemProperty(
                            "benchmark.reportDir",
                            layout.buildDirectory
                                .dir("reports/scim-search-benchmark")
                                .get()
                                .asFile.absolutePath,
                        )
                    }
                }
            }
        }
    }
}

tasks.register<Exec>("koverIntegrationXmlReport") {
    group = "verification"
    description = "Generates Kover XML report from Keycloak integration test IC data"

    dependsOn(
        subprojects.mapNotNull { p ->
            p.tasks.findByName("classes")?.let { p.path + ":classes" }
        },
    )

    val kovercliJar = koverCli.elements.map { it.single().asFile }
    doFirst {
        val args =
            mutableListOf(
                "java",
                "-jar",
                kovercliJar.get().absolutePath,
                "report",
                layout.buildDirectory
                    .file("kover/keycloak.ic")
                    .get()
                    .asFile.absolutePath,
                "--classfiles",
                "$rootDir/libs/flais-provider/build/classes/kotlin/main",
                "--classfiles",
                "$rootDir/libs/flais-scim-server/build/classes/kotlin/main",
                "--src",
                "$rootDir/libs/flais-provider/src/main/kotlin",
                "--src",
                "$rootDir/libs/flais-scim-server/src/main/kotlin",
                "--xml",
                layout.buildDirectory
                    .dir("reports/kover/report.xml")
                    .get()
                    .asFile.absolutePath,
            )

        commandLine(args)
    }
}

val composeFiles =
    listOf(
        "-f",
        "docker-compose.yaml",
        "-f",
        "docker-compose.dev.yaml",
    )

fun Exec.configureCompose(vararg args: String) {
    group = "docker"
    workingDir(projectDir)
    environment("KEYCLOAK_VERSION", libs.versions.keycloak.get())
    commandLine(
        "docker",
        "compose",
        *composeFiles.toTypedArray(),
        *args,
    )
}

tasks.register<Exec>("runDev") {
    description = "Build and start the Keycloak development environment"
    configureCompose("up", "-d", "--build", "keycloak")
}

tasks.register<Exec>("restartDev") {
    description = "Rebuild and recreate the Keycloak container"
    configureCompose(
        "up",
        "-d",
        "--build",
        "--force-recreate",
        "keycloak",
    )
}

tasks.register<Exec>("stopDev") {
    description = "Stop the development environment"
    configureCompose("stop")
}

tasks.register<Exec>("cleanupDev") {
    description = "Remove development containers"
    configureCompose("rm", "-s", "-f")
}

tasks.register<Exec>("buildImage") {
    group = "docker"
    description = "Build the flais Keycloak image locally with timestamp"

    doFirst {
        val timestamp = SimpleDateFormat("yyyy.MM.dd-HH.mm").format(Date())
        println("Building image with tag: $timestamp")
        commandLine("docker", "build", "-t", "flais-keycloak:$timestamp", ".")
    }
}

tasks.register<Exec>("checkDeps") {
    group = "tools"
    description = "Check dependencies for new versions"
    doFirst {
        commandLine("./gradlew", "dependencyUpdates")
    }
}
