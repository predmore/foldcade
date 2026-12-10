plugins {
    alias(libs.plugins.kotlin.jvm)
    id("foldcade.jvm-api33")
}

dependencies {
    implementation(project(":api"))
    // The app supplies zstd-jni's Android AAR at run time. The jar here carries desktop natives for the tests.
    compileOnly(libs.zstd.jni)
    testImplementation(libs.zstd.jni)
    testImplementation(libs.junit)
}

tasks.test {
    useJUnit()
}
