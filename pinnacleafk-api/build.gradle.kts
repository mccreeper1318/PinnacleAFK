plugins {
    `java-library`
}

group = "com.pinnaclesmp"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

// Always build the public contract against the minimum supported Paper API.
val paper = "io.papermc.paper:paper-api:26.3.build.178-stable"
val consumer = sourceSets.create("consumer")

dependencies {
    compileOnly(paper)
    testImplementation(paper)
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // An isolated consumer must compile from the actual archive, without plugin classes.
    add(consumer.compileOnlyConfigurationName, files(tasks.jar))
    add(consumer.compileOnlyConfigurationName, paper)
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    entryCompression = ZipEntryCompression.STORED
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

val consumerJar = tasks.register<Jar>("consumerJar") {
    from(consumer.output)
    archiveFileName.set("consumer.jar")
    destinationDirectory.set(layout.buildDirectory.dir("fixture"))
}

tasks.check {
    dependsOn(consumerJar)
}
