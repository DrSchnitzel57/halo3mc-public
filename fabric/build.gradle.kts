plugins {
    id("net.fabricmc.fabric-loom") version "1.20.2"
}

version = "0.1.0-alpha"
group = "dev.halo3mc"

base {
    archivesName.set("halo3mc")
}

fabricApi {
    configureTests {
        createSourceSet = true
        modId = "halo3mc-gametest"
        enableGameTests = true
        enableClientGameTests = false
        eula = true
    }
}

// Unit tests share a few helpers with the game tests.
sourceSets["test"].compileClasspath += sourceSets["gametest"].output
sourceSets["test"].runtimeClasspath += sourceSets["gametest"].output

dependencies {
    minecraft("com.mojang:minecraft:26.4.1")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.170.1+26.4.1")

    // Jolt, the physics of everything that drives, rolls and falls; places in doubles, for Minecraft's far lands.
    val jolt = "8.0.0"
    implementation("com.github.stephengold:jolt-jni-Linux64:$jolt")
    include("com.github.stephengold:jolt-jni-Linux64:$jolt")
    for (system in listOf("Linux64", "Windows64", "MacOSX_ARM64")) {
        runtimeOnly("com.github.stephengold:jolt-jni-$system:$jolt:ReleaseDp")
        include("com.github.stephengold:jolt-jni-$system:$jolt:ReleaseDp")
    }

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

loom {
    accessWidenerPath = file("src/main/resources/halo3mc.accesswidener")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
}

// From when it is, for two people whose versions do not fit together. Without git it only has a number.
val build = runCatching {
    providers.exec { commandLine("git", "log", "-1", "--format=%cs (%h)"); isIgnoreExitValue = true }.standardOutput.asText.get().trim()
}.getOrDefault("")

tasks.processResources {
    inputs.property("version", project.version)
    inputs.property("build", build)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version, "build" to build)
    }
}

// Local converted Halo 3 asset library. Override with -Phalo3mcLibrary=<path>.
val library = file(providers.gradleProperty("halo3mcLibrary").orNull ?: "run/resourcepacks/Halo3-Converted/assets/halo3mc/halo")

tasks.jar {
    archiveFileName.set("halo3mc.jar")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("halo3mc.library", library)
}

loom.runs.named("gameTest") {
    // The destruction tests permanently blast test terrain. Give each invocation fresh chunks.
    programArgs("--world", "world-" + System.currentTimeMillis())
    providers.systemProperty("fabric-api.gametest.filter").orNull?.let { property("fabric-api.gametest.filter", it) }
    property("halo3mc.library", library.absolutePath)
    property("halo3mc.vehiclesAlone", "true")
    property("halo3mc.plainWeapons", "true")
}

loom.runs.named("client") {
    property("halo3mc.library", library.absolutePath)
}

// Only the separate driver run sees the rig mod and its mixins.
val rig = sourceSets.create("rig") {
    if (!project.hasProperty("rigMaps") && file("../tools/rig/driver/src/rig/RigDriver.java").isFile) {
        java.srcDir("../tools/rig/driver/src")
        resources.srcDir("../tools/rig/driver/res")
    } else {
        java.srcDir("src/benchmark/java")
        resources.srcDir("src/benchmark/resources")
    }
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

loom.runs.create("rigClient") {
    client()
    source(rig)
    runDir("run/rig")
    vmArg("-Xmx4G")
    property("halo3mc.library", library.absolutePath)
    providers.systemProperty("rig.shots").orNull?.let { property("rig.shots", it) }
    providers.systemProperty("rig.pilot").orNull?.let { property("rig.pilot", it) }
    providers.systemProperty("rig.walk").orNull?.let { property("rig.walk", it) }
    providers.systemProperty("rig.cutscene").orNull?.let { property("rig.cutscene", it) }
    providers.systemProperty("rig.bots").orNull?.let { property("rig.bots", it) }
    providers.systemProperty("rig.places").orNull?.let { property("rig.places", it) }
    providers.systemProperty("rig.maps").orNull?.let { property("rig.maps", it) }
    providers.systemProperty("rig.land").orNull?.let { property("rig.land", it) }
    // full: the whole screen, in as many points as it has
    val size = providers.systemProperty("rig.size").orNull ?: "1280x720"
    if (size == "full") programArgs("--fullscreen") else programArgs("--width", size.substringBefore('x'), "--height", size.substringAfter('x'))
}

// A server of its own and two games that play on it, for tools/online/play.sh. None of it goes into any jar.
val online = sourceSets.create("online") {
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

loom.runs.create("onlineServer") {
    server()
    source(online)
    runDir("run/online/server")
    vmArg("-Xmx3G")
    programArgs("nogui")
}

for (who in listOf("One", "Two")) {
    loom.runs.create("online$who") {
        client()
        source(online)
        runDir("run/online/$who")
        vmArg("-Xmx3G")
        programArgs("--username", who, "--width", "640", "--height", "360")
    }
}

tasks.register("rigClient") {
    group = "fabric"
    dependsOn("runRigClient")
}

/** Asset pack grouping declared by the converter in packs.json. */
class Pack(val maps: Set<String>, val files: Set<String>) {
    fun has(path: String) = path in files || path.startsWith("maps/") && path.substring(5).substringBefore('/').substringBefore('.') in maps
}

val packs: Map<String, Pack> = File(library, "packs.json").takeIf { it.isFile }?.let { file ->
    @Suppress("UNCHECKED_CAST")
    (groovy.json.JsonSlurper().parse(file) as Map<String, Map<String, List<String>>>).mapValues { Pack(it.value["maps"].orEmpty().toSet(), it.value["files"].orEmpty().toSet()) }
}.orEmpty()

// Bundle the mod with the local converted Halo library into one jar (excluded from the default jar task).
tasks.register<Jar>("localAllInOneJar") {
    group = "build"
    description = "Builds the mod bundled with your local converted Halo 3 assets."
    isZip64 = true
    archiveClassifier.set(
        providers.gradleProperty("halo3mcClassifier")
            .orElse(providers.gradleProperty("halo3mcPersonalClassifier"))
            .orElse("all-in-one")
    )
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    dependsOn(tasks.jar)
    doFirst {
        if (!File(library, "objects.json").isFile) {
            throw GradleException("No converted Halo assets found in $library. See README.md for conversion steps.")
        }
    }
    from(tasks.jar.map { zipTree(it.archiveFile) })
    coreAssets()
}

fun Jar.coreAssets() {
    from(library) {
        into("assets/halo3mc/halo")
        exclude("packs.json")
        // Campaign level dialogue ships with its level jar.
        val spoken = Regex("sounds/sound/dialog/\\d.*")
        exclude { e -> !e.isDirectory && (packs.values.any { it.has(e.relativePath.pathString) } || spoken.matches(e.relativePath.pathString)) }
        includeEmptyDirs = false
    }
}

tasks.register<Jar>("localCoreAssetsJar") {
    group = "build"
    description = "Builds the standalone core library for the code-only mod."
    archiveFileName.set("halo3mc-core-assets.jar")
    isZip64 = true
    val about = File(temporaryDir, "fabric.mod.json")
    doFirst {
        require(File(library, "objects.json").isFile) { "Missing converted assets in $library" }
        about.writeText("""{"schemaVersion": 1, "id": "halo3mc_core_assets", "version": "${project.version}", "name": "Halo 3: Core Assets", "depends": {"halo3mc": "*"}}""")
    }
    from(about)
    coreAssets()
}

for ((name, pack) in packs) {
    tasks.register<Jar>("localPack-$name") {
        group = "build"
        description = "Builds a local asset pack jar for '$name'."
        archiveBaseName.set("halo3mc-${name.replace('_', '-')}")
        isZip64 = true
        val about = File(temporaryDir, "fabric.mod.json")
        doFirst {
            about.writeText("""{"schemaVersion": 1, "id": "halo3mc_$name", "version": "${project.version}", "name": "Halo 3: ${name.replace('_', ' ')}", "depends": {"halo3mc": "*"}}""")
        }
        from(about)
        from(library) {
            into("assets/halo3mc/halo")
            include { e -> e.isDirectory || pack.has(e.relativePath.pathString) }
            exclude("maps/*/pictures.json")
            includeEmptyDirs = false
        }
    }
}

tasks.register("localPacks") {
    group = "build"
    description = "Builds all local map and campaign level pack jars."
    dependsOn(packs.keys.map { "localPack-$it" })
}
