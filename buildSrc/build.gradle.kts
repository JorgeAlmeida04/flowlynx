plugins { `java-library` }

dependencies {
    implementation(libs.ow2.asm)
    testImplementation(libs.junit)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Build tooling participates in ordinary app verification and assembly.
tasks.named("jar") { dependsOn(tasks.test) }
