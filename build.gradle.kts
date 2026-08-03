plugins {
    java
    id("com.gradleup.shadow") version "8.3.0"
}

group = "org.katacr"
version = "0.1.0-demo"

repositories {
    maven("https://maven.aliyun.com/repository/central") {
        name = "aliyun-central"
    }
    mavenCentral()
    maven("https://repo.alessiodp.com/releases/") {
        name = "libby"
    }
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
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
    compileOnly("org.xerial:sqlite-jdbc:3.42.0.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.42.0.0")
    testRuntimeOnly("commons-lang:commons-lang:2.6")
    testRuntimeOnly("com.google.guava:guava:21.0")
    testRuntimeOnly("com.google.code.gson:gson:2.8.0")
    testRuntimeOnly("net.md-5:bungeecord-chat:1.16-R0.4")
    testRuntimeOnly("org.yaml:snakeyaml:1.27")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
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
    archiveClassifier.set("")
    archiveFileName.set("KaFurnace-${project.version}.jar")
    mergeServiceFiles()
    relocate("net.byteflux", "org.katacr.kafurnace.libs.libby")
}

tasks.build {
    dependsOn(tasks.shadowJar)
}
