plugins {
    id("net.fabricmc.fabric-loom") version "1.18-SNAPSHOT"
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
    minecraft("com.mojang:minecraft:26.3")
    implementation("net.fabricmc:fabric-loader:0.19.5")
    implementation("net.fabricmc.fabric-api:fabric-api:0.163.0+26.3")

    // Jolt, the physics of everything that drives, rolls and falls; places in doubles, for Minecraft's far lands.
    val jolt = "8.0.0"
    implementation("com.github.stephengold:jolt-jni-Linux64:$jolt")
    include("com.github.stephengold:jolt-jni-Linux64:$jolt")
    for (system in listOf("Linux64", "Windows64")) {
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

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}

// What the converter made of the player's own Halo files. -Phalo3mcLibrary names another place for it.
val library = file(providers.gradleProperty("halo3mcLibrary").orNull ?: "run/resourcepacks/Halo3-Converted/assets/halo3mc/halo")

tasks.test {
    useJUnitPlatform()
    systemProperty("halo3mc.library", library)
}

loom.runs.named("gameTest") {
    vmArg("-Dhalo3mc.library=$library")
    vmArg("-Dhalo3mc.vehiclesAlone=true")
    vmArg("-Dhalo3mc.plainWeapons=true")
}

/** Maps and levels beside the mod, by the jar they go into: the converter says what belongs to each. */
class Pack(val maps: Set<String>, val files: Set<String>) {
    fun has(path: String) = path in files || path.startsWith("maps/") && path.substring(5).substringBefore('/').substringBefore('.') in maps
}

val packs: Map<String, Pack> = File(library, "packs.json").takeIf { it.isFile }?.let { file ->
    @Suppress("UNCHECKED_CAST")
    (groovy.json.JsonSlurper().parse(file) as Map<String, Map<String, List<String>>>).mapValues { Pack(it.value["maps"].orEmpty().toSet(), it.value["files"].orEmpty().toSet()) }
}.orEmpty()

// The mod with the player's own converted files inside, for himself alone. The plain jar has none of them.
tasks.register<Jar>("localAllInOneJar") {
    group = "build"
    description = "The mod and your own converted Halo files in one jar. For yourself: never pass it on."
    isZip64 = true
    archiveClassifier.set(providers.gradleProperty("halo3mcPersonalClassifier").orElse("all-in-one"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    dependsOn(tasks.jar)
    doFirst {
        if (!File(library, "objects.json").isFile) {
            throw GradleException("There are no converted Halo files in $library. README.md says how to make them.")
        }
    }
    from(tasks.jar.map { zipTree(it.archiveFile) })
    from(library) {
        into("assets/halo3mc/halo")
        exclude("packs.json")
        // What is said in a level goes with the level.
        val spoken = Regex("sounds/sound/dialog/\\d.*")
        exclude { e -> !e.isDirectory && (packs.values.any { it.has(e.relativePath.pathString) } || spoken.matches(e.relativePath.pathString)) }
        includeEmptyDirs = false
    }
}

for ((name, pack) in packs) {
    tasks.register<Jar>("localPack-$name") {
        group = "build"
        description = "Your own converted files of maps, to lie beside the mod. For yourself: never pass it on."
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
    description = "All maps and campaign levels the converter has made that are not in the mod itself: a jar of maps, and one for each level."
    dependsOn(packs.keys.map { "localPack-$it" })
}
