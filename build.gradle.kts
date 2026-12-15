plugins {
    java
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.postgresql:postgresql:42.7.7")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.mockito:mockito-core:5.18.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.18.0")
}

javafx {
    version = "21.0.5"
    modules = listOf("javafx.controls", "javafx.fxml")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(27)
    }
}

sourceSets {
    named("main") {
        java.setSrcDirs(listOf("src"))
        resources.setSrcDirs(listOf("src/main/resources"))
    }

    named("test") {
        java.setSrcDirs(listOf("test"))
    }
}

application {
    mainModule = "socialnetwork"
    mainClass = "app.Main"
}

tasks.test {
    val includeGuiSmoke = providers.gradleProperty("lab7GuiSmoke").isPresent
    useJUnitPlatform {
        if (!includeGuiSmoke) {
            excludeTags("javafx-smoke")
        }
    }
}

tasks.processResources {
    exclude("config.properties")
}

tasks.javadoc {
    (options as StandardJavadocDocletOptions).addStringOption("-show-packages", "all")
}

tasks.register<JavaExec>("runConsole") {
    group = "application"
    description = "Runs the legacy console UI (use --args=--demo for the Lab 4 demo)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "app.ConsoleMain"
    standardInput = System.`in`
}
