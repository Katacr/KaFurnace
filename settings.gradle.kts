pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/gradle-plugin") {
            name = "aliyun-gradle-plugin"
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "KaFurnace"
