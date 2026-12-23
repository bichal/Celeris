import net.bichal.gradle.BichalModExtension
import net.bichal.gradle.gameRuns
import net.neoforged.moddevgradle.dsl.NeoForgeExtension

// bichal.mod: bichal.neoforge-mod on the NeoForge nodes ("1.21.1"),
// bichal.fabric-mod on the Fabric ones ("1.21.1-fabric").
plugins {
    id("bichal.mod")
    `maven-publish`
}

val modProps = extensions.getByType(BichalModExtension::class.java).props

pluginManager.withPlugin("net.neoforged.moddev") {
    configure<NeoForgeExtension> { gameRuns(project) }
}

// Natives (zstd, celeris_physics) and their JNI symbol check, Mod Menu's API, metadata
// expansion, legal files and buildAndCollect come from bichal.mod ([natives.*],
// [mod] mod_menu, [legal]).

// The JVM flags the FFM and vector code needs. A mod with Celeris on its class path gets them in its own
// NeoForge runs: bichal.neoforge-mod reads this file from every dependency.
val generateRuntimeRequirements = tasks.register<WriteProperties>("generateRuntimeRequirements") {
    group = "build"
    description = "Writes META-INF/celeris-runtime-requirements.properties: the JVM flags of the FFM and vector code."
    destinationFile = layout.buildDirectory.file("generated/runtimeRequirements/celeris-runtime-requirements.properties")
    property("jvm.args", modProps.jvmModules.values.filter { it.addToRuntime }.flatMap { it.jvmRunArgs() }.distinct().joinToString(" "))
}

tasks.processResources {
    from(generateRuntimeRequirements) { into("META-INF") }
}

// Throughput comparisons (@Tag("benchmark")) are not unit tests: they take
// seconds, assert nothing and depend on the machine. `./gradlew benchmarkTest`
// runs them on its own, every time.
tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("benchmark")
    }
}

tasks.register<Test>("benchmarkTest") {
    group = "verification"
    description = "Runs the @Tag(\"benchmark\") throughput comparisons (not part of check/build)."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("benchmark")
    }
    // A measurement, not a result to reuse.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            // C header of the physics kernel, for native code linking against
            // the same ABI (classifier: native-headers).
            artifact(rootProject.tasks.named("nativeHeadersCelerisPhysics"))
            groupId = modProps.modGroup
            artifactId = "celeris-${modProps.currentVersion}"
            version = modProps.modVersion
        }
    }
    repositories {
        mavenLocal()
        // Static Maven tree that CI pushes to gh-pages/maven on v* tags, served at
        // https://bichal.github.io/Celeris/maven. Root build dir, so every
        // Stonecutter version publishes into the same tree.
        maven {
            name = "GitHubPages"
            url = uri(rootProject.layout.buildDirectory.dir("publish-repo"))
        }
    }
}
