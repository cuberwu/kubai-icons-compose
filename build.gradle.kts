import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.AbstractPublishToMaven
import org.gradle.jvm.tasks.Jar
import org.gradle.plugins.signing.Sign
import org.gradle.plugins.signing.SigningExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
}

val kubaiGroup = providers.gradleProperty("kubaiIconsGroup").get()
val kubaiVersion = providers.gradleProperty("kubaiIconsVersion").get()
val kubaiPomUrl = providers.gradleProperty("kubaiPomUrl").get()
val kubaiPomScmUrl = providers.gradleProperty("kubaiPomScmUrl").get()
val kubaiPomScmConnection = providers.gradleProperty("kubaiPomScmConnection").get()
val kubaiPomScmDevConnection = providers.gradleProperty("kubaiPomScmDevConnection").get()
val kubaiPomDeveloperId = providers.gradleProperty("kubaiPomDeveloperId").get()
val kubaiPomDeveloperName = providers.gradleProperty("kubaiPomDeveloperName").get()
val kubaiPomDeveloperUrl = providers.gradleProperty("kubaiPomDeveloperUrl").get()

val publishableModuleMetadata = mapOf(
    "kubai-icons-core" to (
        "Kubai Icons Compose Core" to
            "Compose Multiplatform runtime core for Kubai Icons (KubaiIcon component, color engine, SVG renderer, and motion engines)."
        ),
    "kubai-icons-layered" to (
        "Kubai Icons Compose Layered" to
            "Generated layered-style Kubai icon data definitions for Compose Multiplatform."
        ),
    "kubai-icons-duotone" to (
        "Kubai Icons Compose Duotone" to
            "Generated duotone-style Kubai icon data definitions for Compose Multiplatform."
        ),
    "kubai-icons-line" to (
        "Kubai Icons Compose Line" to
            "Generated line-style Kubai icon data definitions for Compose Multiplatform."
        ),
)

allprojects {
    group = kubaiGroup
    version = kubaiVersion
}

subprojects {
    val moduleMeta = publishableModuleMetadata[name] ?: return@subprojects
    val (pomName, pomDesc) = moduleMeta

    apply(plugin = "signing")

    pluginManager.withPlugin("maven-publish") {
        val javadocJar = tasks.register<Jar>("javadocJar") {
            archiveClassifier.set("javadoc")
        }

        val publishingUrl = providers.gradleProperty("kubaiPublishingUrl")
            .orElse(providers.environmentVariable("KUBAI_PUBLISHING_URL"))
            .orElse("https://ossrh-staging-api.central.sonatype.com/service/local/staging/deploy/maven2/")
        val publishingUsername = providers.gradleProperty("mavenCentralUsername")
            .orElse(providers.environmentVariable("MAVEN_CENTRAL_USERNAME"))
            .orElse(providers.environmentVariable("OSSRH_USERNAME"))
        val publishingPassword = providers.gradleProperty("mavenCentralPassword")
            .orElse(providers.environmentVariable("MAVEN_CENTRAL_PASSWORD"))
            .orElse(providers.environmentVariable("OSSRH_PASSWORD"))

        extensions.configure<PublishingExtension> {
            repositories {
                maven {
                    name = "mavenCentralStaging"
                    url = uri(publishingUrl.get())
                    if (url.scheme != "file") {
                        credentials {
                            username = publishingUsername.orNull
                            password = publishingPassword.orNull
                        }
                    }
                }
            }

            publications.withType<MavenPublication>().configureEach {
                artifact(javadocJar)
                pom {
                    name.set(pomName)
                    description.set(pomDesc)
                    url.set(kubaiPomUrl)
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/licenses/MIT")
                            distribution.set("repo")
                        }
                    }
                    developers {
                        developer {
                            id.set(kubaiPomDeveloperId)
                            name.set(kubaiPomDeveloperName)
                            url.set(kubaiPomDeveloperUrl)
                        }
                    }
                    scm {
                        url.set(kubaiPomScmUrl)
                        connection.set(kubaiPomScmConnection)
                        developerConnection.set(kubaiPomScmDevConnection)
                    }
                }
            }
        }
    }

    pluginManager.withPlugin("signing") {
        val signingKey = providers.gradleProperty("signingInMemoryKey")
            .orElse(providers.gradleProperty("signingKey"))
            .orElse(providers.environmentVariable("SIGNING_IN_MEMORY_KEY"))
            .orElse(providers.environmentVariable("SIGNING_KEY"))
            .orNull
        val signingKeyId = providers.gradleProperty("signingInMemoryKeyId")
            .orElse(providers.gradleProperty("signingKeyId"))
            .orElse(providers.environmentVariable("SIGNING_IN_MEMORY_KEY_ID"))
            .orElse(providers.environmentVariable("SIGNING_KEY_ID"))
            .orNull
        val signingPassword = providers.gradleProperty("signingInMemoryKeyPassword")
            .orElse(providers.gradleProperty("signingPassword"))
            .orElse(providers.environmentVariable("SIGNING_IN_MEMORY_KEY_PASSWORD"))
            .orElse(providers.environmentVariable("SIGNING_PASSWORD"))
            .orNull
        val hasPropertyKeyRing = !providers.gradleProperty("signing.keyId").orNull.isNullOrBlank() &&
            !providers.gradleProperty("signing.secretKeyRingFile").orNull.isNullOrBlank()
        val hasInMemoryKey = !signingKey.isNullOrBlank()
        val signingEnabled = hasInMemoryKey || hasPropertyKeyRing

        extensions.configure<SigningExtension> {
            isRequired = signingEnabled
            if (hasInMemoryKey) {
                if (!signingKeyId.isNullOrBlank()) {
                    useInMemoryPgpKeys(signingKeyId, signingKey, signingPassword ?: "")
                } else {
                    useInMemoryPgpKeys(signingKey, signingPassword ?: "")
                }
            }
            pluginManager.withPlugin("maven-publish") {
                sign(extensions.getByType<PublishingExtension>().publications)
            }
        }

        tasks.withType<Sign>().configureEach {
            onlyIf { signingEnabled }
        }
        tasks.withType<AbstractPublishToMaven>().configureEach {
            mustRunAfter(tasks.withType<Sign>())
        }
    }
}

/**
 * Invokes Compose Desktop offscreen parity batch renderer (`DesktopParityRenderer`).
 * Passes requested data package's desktop jar via `-Dkubai.parity.iconClasspath`
 * so `kubai-icons-core` stays decoupled from all icon data packages.
 */
tasks.register<JavaExec>("renderParityBatch") {
    group = "verification"
    description = "Renders parity PNGs via Compose Desktop ImageComposeScene"

    val style = providers.gradleProperty("kubai.parity.style").orElse("duotone").get()
    val dataModule = when (style) {
        "duotone" -> ":kubai-icons-duotone"
        "line" -> ":kubai-icons-line"
        "layered" -> ":kubai-icons-layered"
        else -> error("Unknown kubai.parity.style: $style")
    }

    val coreProj = project(":kubai-icons-core")
    val dataProj = project(dataModule)

    dependsOn("${coreProj.path}:desktopTestClasses", "${dataProj.path}:desktopJar")
    mainClass.set("io.github.cuberwu.kubai.icons.parity.DesktopParityRenderer")

    doFirst {
        val kmp = coreProj.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val desktopTarget = kmp.targets.getByName("desktop") as KotlinJvmTarget
        val testCompilation = desktopTarget.compilations.getByName("test")
        classpath = testCompilation.output.allOutputs + testCompilation.runtimeDependencyFiles

        val jarTask = dataProj.tasks.named("desktopJar").get()
        val dataJar = jarTask.outputs.files.singleFile.absolutePath

        systemProperty("kubai.parity.iconClasspath", dataJar)
        providers.gradleProperty("kubai.parity.request").orNull?.let {
            systemProperty("kubai.parity.request", it)
        }
        providers.gradleProperty("kubai.parity.outDir").orNull?.let {
            systemProperty("kubai.parity.outDir", it)
        }
    }
}

/**
 * Invokes Compose Desktop offscreen duotone motion parity renderer (`DuotoneMotionParity`, A9).
 */
tasks.register<JavaExec>("renderDuotoneMotionParity") {
    group = "verification"
    description = "Renders animated duotone motion parity PNGs via Compose Desktop ImageComposeScene"

    val coreProj = project(":kubai-icons-core")
    val dataProj = project(":kubai-icons-duotone")

    dependsOn("${coreProj.path}:desktopTestClasses", "${dataProj.path}:desktopJar")
    mainClass.set("io.github.cuberwu.kubai.icons.parity.DuotoneMotionParity")

    doFirst {
        val kmp = coreProj.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val desktopTarget = kmp.targets.getByName("desktop") as KotlinJvmTarget
        val testCompilation = desktopTarget.compilations.getByName("test")
        classpath = testCompilation.output.allOutputs + testCompilation.runtimeDependencyFiles

        val jarTask = dataProj.tasks.named("desktopJar").get()
        val dataJar = jarTask.outputs.files.singleFile.absolutePath

        systemProperty("kubai.parity.iconClasspath", dataJar)
        providers.gradleProperty("kubai.parity.request").orNull?.let {
            systemProperty("kubai.parity.request", it)
        }
        providers.gradleProperty("kubai.parity.outDir").orNull?.let {
            systemProperty("kubai.parity.outDir", it)
        }
        providers.gradleProperty("kubai.parity.durationsOut").orNull?.let {
            systemProperty("kubai.parity.durationsOut", it)
        }
    }
}

/**
 * Invokes Compose Desktop high-throughput line parity renderer (`LineParityRenderer`)
 * covering A10 static matrix and A11 timed motion / looping cycle verification.
 */
tasks.register<JavaExec>("renderLineParityBatch") {
    group = "verification"
    description = "Renders line static + motion parity PNG pack via Compose Desktop ImageComposeScene"

    val coreProj = project(":kubai-icons-core")
    val lineProj = project(":kubai-icons-line")

    dependsOn("${coreProj.path}:desktopTestClasses", "${lineProj.path}:desktopJar")
    mainClass.set("io.github.cuberwu.kubai.icons.parity.LineParityRenderer")

    doFirst {
        val kmp = coreProj.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val desktopTarget = kmp.targets.getByName("desktop") as KotlinJvmTarget
        val testCompilation = desktopTarget.compilations.getByName("test")
        classpath = testCompilation.output.allOutputs + testCompilation.runtimeDependencyFiles

        val jarTask = lineProj.tasks.named("desktopJar").get()
        val dataJar = jarTask.outputs.files.singleFile.absolutePath

        systemProperty("kubai.parity.iconClasspath", dataJar)
        providers.gradleProperty("kubai.parity.request").orNull?.let {
            systemProperty("kubai.parity.request", it)
        }
        providers.gradleProperty("kubai.parity.outPack").orNull?.let {
            systemProperty("kubai.parity.outPack", it)
        }
    }
}

/**
 * Invokes Compose Desktop offscreen layered parity renderer (`LayeredParity`, A12, A14, A15).
 */
tasks.register<JavaExec>("renderLayeredParity") {
    group = "verification"
    description = "Renders static, 129-moment motion, and interruption layered parity RGBA streams via Compose Desktop"

    val coreProj = project(":kubai-icons-core")
    val dataProj = project(":kubai-icons-layered")

    dependsOn("${coreProj.path}:desktopTestClasses", "${dataProj.path}:desktopJar")
    mainClass.set("io.github.cuberwu.kubai.icons.parity.LayeredParity")

    doFirst {
        val kmp = coreProj.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val desktopTarget = kmp.targets.getByName("desktop") as KotlinJvmTarget
        val testCompilation = desktopTarget.compilations.getByName("test")
        classpath = testCompilation.output.allOutputs + testCompilation.runtimeDependencyFiles

        val jarTask = dataProj.tasks.named("desktopJar").get()
        val dataJar = jarTask.outputs.files.singleFile.absolutePath

        systemProperty("kubai.parity.iconClasspath", dataJar)
        providers.gradleProperty("kubai.parity.mode").orNull?.let {
            systemProperty("kubai.parity.mode", it)
        }
        providers.gradleProperty("kubai.parity.request").orNull?.let {
            systemProperty("kubai.parity.request", it)
        }
        providers.gradleProperty("kubai.parity.port").orNull?.let {
            systemProperty("kubai.parity.port", it)
        }
    }
}

/**
 * Invokes Compose Desktop offscreen component parity renderer (`ComponentParity`, A18 & A26),
 * passing all three data package desktop jars so `bookmark` 4-state transitions and
 * `badgeColor` across layered / duotone / line can be verified against upstream.
 */
tasks.register<JavaExec>("renderComponentParity") {
    group = "verification"
    description = "Renders component parity PNGs (A18 bookmark 4-state + A26 badgeColor) via Compose Desktop"

    val coreProj = project(":kubai-icons-core")
    val layeredProj = project(":kubai-icons-layered")
    val duotoneProj = project(":kubai-icons-duotone")
    val lineProj = project(":kubai-icons-line")

    dependsOn(
        "${coreProj.path}:desktopTestClasses",
        "${layeredProj.path}:desktopJar",
        "${duotoneProj.path}:desktopJar",
        "${lineProj.path}:desktopJar",
    )
    mainClass.set("io.github.cuberwu.kubai.icons.parity.ComponentParity")

    doFirst {
        val kmp = coreProj.extensions.getByType(KotlinMultiplatformExtension::class.java)
        val desktopTarget = kmp.targets.getByName("desktop") as KotlinJvmTarget
        val testCompilation = desktopTarget.compilations.getByName("test")
        classpath = testCompilation.output.allOutputs + testCompilation.runtimeDependencyFiles

        val jars = listOf(layeredProj, duotoneProj, lineProj).map { proj ->
            proj.tasks.named("desktopJar").get().outputs.files.singleFile.absolutePath
        }
        systemProperty("kubai.parity.iconClasspath", jars.joinToString(File.pathSeparator))
        providers.gradleProperty("kubai.parity.request").orNull?.let {
            systemProperty("kubai.parity.request", it)
        }
        providers.gradleProperty("kubai.parity.outDir").orNull?.let {
            systemProperty("kubai.parity.outDir", it)
        }
    }
}
