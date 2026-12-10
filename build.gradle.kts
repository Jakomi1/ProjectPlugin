plugins {
    id("java-library")
    id("maven-publish")
    id("com.gradleup.shadow") version "9.5.1"
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.21"
}

group = findProperty("group") ?: "de.jakomi1"
version = findProperty("version") ?: "1.0.0"

repositories {
    mavenCentral()
    maven {
        name = "henkelmax"
        url = uri("https://maven.maxhenkel.de/repository/public/")
    }
}

// JavaFX powers the in-game web browser (map browser). The platform specific
// jars already contain the classes and the native libraries, so they are added
// without transitive dependencies and for the current operating system only.
val javafxVersion = "25.0.5"
val javafxPlatform = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    when {
        os.contains("win") -> "win"
        os.contains("mac") -> if (arch.contains("aarch64")) "mac-aarch64" else "mac"
        arch.contains("aarch64") -> "linux-aarch64"
        else -> "linux"
    }
}

dependencies {
    paperweight.paperDevBundle("26.2.build.+")

    // Simple Voice Chat API - only needed at compile time, provided by the voicechat plugin at runtime.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.27")

    // JavaFX modules required by the off-screen WebView renderer.
    listOf("base", "graphics", "controls", "media", "web").forEach { module ->
        implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxPlatform") {
            isTransitive = false
        }
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    jar {
        enabled = false
    }

    shadowJar {
        archiveBaseName.set("ProjectPlugin")
        archiveVersion.set("")
        archiveClassifier.set("")
    }

    build {
        dependsOn(shadowJar)
    }

    clean {
        delete(layout.buildDirectory.dir("libs"))
    }
}

tasks.processResources {
    val reloadPluginJar = project(":reload-plugin").tasks.named("shadowJar")
    dependsOn(reloadPluginJar)
    from(reloadPluginJar) {
        into("embedded")
        rename { "CrystalReload.jar" }
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifact(tasks.shadowJar)
        }
    }
}