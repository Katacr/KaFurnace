import org.gradle.api.attributes.java.TargetJvmVersion

plugins {
    java
    id("com.gradleup.shadow") version "8.3.0"
}

group = "org.katacr"
version = "1.0.0"

repositories {
    maven("https://maven.aliyun.com/repository/central") {
        name = "aliyun-central"
    }
    mavenCentral()
    maven("https://repo.alessiodp.com/releases/") {
        name = "libby"
    }
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
    maven("https://repo.extendedclip.com/releases/") {
        name = "placeholderapi"
    }
}

val folia by sourceSets.creating {
    java.srcDir("src/folia/java")
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

configurations.named(folia.compileClasspathConfigurationName) {
    attributes.attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
}

dependencies {
    val localSpigotApi = providers.gradleProperty("spigotApiLocal")
    if (localSpigotApi.isPresent) {
        compileOnly(files(localSpigotApi.get()))
        testImplementation(files(localSpigotApi.get()))
    } else {
        compileOnly("org.spigotmc:spigot-api:1.16.5-R0.1-SNAPSHOT")
        testImplementation("org.spigotmc:spigot-api:1.16.5-R0.1-SNAPSHOT")
    }

    implementation("net.byteflux:libby-bukkit:1.3.0")
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly("org.xerial:sqlite-jdbc:3.42.0.0")
    compileOnly("com.mysql:mysql-connector-j:8.4.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.42.0.0")
    testRuntimeOnly("commons-lang:commons-lang:2.6")
    testRuntimeOnly("com.google.guava:guava:21.0")
    testRuntimeOnly("com.google.code.gson:gson:2.8.0")
    testRuntimeOnly("net.md-5:bungeecord-chat:1.16-R0.4")
    testRuntimeOnly("org.yaml:snakeyaml:1.27")

    add(folia.compileOnlyConfigurationName, "io.papermc.paper:paper-api:1.20.1-R0.1-SNAPSHOT")
}

java {
    sourceCompatibility = JavaVersion.VERSION_16
    targetCompatibility = JavaVersion.VERSION_16
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(16)
}

tasks.processResources {
    val properties = mapOf("version" to version)
    inputs.properties(properties)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(properties)
    }
}

tasks.test {
    useJUnitPlatform()
}

tasks.shadowJar {
    dependsOn(folia.classesTaskName)
    from(folia.output)
    includeEmptyDirs = false
    archiveClassifier.set("")
    archiveFileName.set("KaFurnace-${project.version}.jar")
    mergeServiceFiles()
    relocate("net.byteflux", "org.katacr.kafurnace.libs.libby")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}
