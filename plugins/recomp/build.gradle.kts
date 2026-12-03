plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    id("foldcade.jvm-api33")
}

dependencies {
    implementation(project(":api"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

tasks.test {
    useJUnit()
}
