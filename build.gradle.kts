plugins {
    java
}

group = "com.pinnaclesmp"
version = "26.4.1-1.2.1"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

// CI also overrides this pin to compile and test against the minimum supported API.
val paperApiVersion = providers.gradleProperty("paperApiVersion").orElse("26.4.1.build.90-beta")

dependencies {
    compileOnly("io.papermc.paper:paper-api:${paperApiVersion.get()}")

    testImplementation("io.papermc.paper:paper-api:${paperApiVersion.get()}")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val properties = mapOf("version" to project.version)
    inputs.properties(properties)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(properties)
    }
}

tasks.jar {
    archiveBaseName.set("PinnacleAFK")
}
